//! Tauri 桌面壳的自动更新（与 Electron 版 desktop/updater.js 行为对齐）：
//! 每天检测一次 GitHub Release（也可手动检测）→ 有新版本提示下载 → 多地址/镜像 + 断点续传下载
//! 并校验 SHA256 → 等没有任务执行（空闲）时询问并安装（macOS 解 dmg 替换 .app，Windows 静默运行 NSIS）。
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::fs::{self, File, OpenOptions};
use std::io::{Read, Write};
use std::path::{Path, PathBuf};
use std::process::{Command, Stdio};
use std::sync::{Arc, Mutex};
use std::thread;
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};
use tauri::{AppHandle, Emitter};

const DEFAULT_FEED: &str = "https://api.github.com/repos/lei-q/callfans-lite/releases/latest";
const DEFAULT_MIRRORS: [&str; 2] = ["https://ghfast.top/", "https://gh-proxy.com/"];
const DAY_MS: i64 = 24 * 3600 * 1000;
const IDLE_POLL_SECS: u64 = 60;
const MAX_INSTALLER_BYTES: u64 = 1024 * 1024 * 1024;
const FEED_TIMEOUT_SECS: u64 = 15;

#[derive(Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct UpdateState {
    pub status: String,
    pub current: String,
    pub latest: String,
    pub notes: String,
    pub release_url: String,
    pub progress: u32,
    pub error: String,
    pub last_check: i64,
    pub waiting_for_idle: bool,
    pub supported: bool,
}

#[derive(Serialize)]
pub struct InstallResult {
    pub ok: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub reason: Option<String>,
}

#[derive(Serialize, Deserialize, Default, Clone)]
struct Persisted {
    #[serde(default)]
    last_check: i64,
    #[serde(default)]
    skipped_version: String,
}

#[derive(Deserialize, Default)]
struct UpdateConfig {
    #[serde(rename = "feedUrl")]
    feed_url: Option<String>,
    #[serde(rename = "downloadMirrors")]
    download_mirrors: Option<Vec<String>>,
}

#[derive(Deserialize, Clone)]
struct Release {
    #[serde(default)]
    tag_name: Option<String>,
    #[serde(default)]
    draft: Option<bool>,
    #[serde(default)]
    prerelease: Option<bool>,
    #[serde(default)]
    body: Option<String>,
    #[serde(default)]
    html_url: Option<String>,
    #[serde(default)]
    assets: Option<Vec<Asset>>,
}

#[derive(Deserialize, Clone)]
struct Asset {
    #[serde(default)]
    name: Option<String>,
    #[serde(default)]
    browser_download_url: Option<String>,
}

impl Asset {
    fn name(&self) -> &str { self.name.as_deref().unwrap_or("") }
    fn url(&self) -> &str { self.browser_download_url.as_deref().unwrap_or("") }
}

#[derive(Clone)]
struct ReleaseInfo {
    installer: Asset,
    sums: Option<Asset>,
}

#[derive(Clone)]
pub struct Updater {
    app: AppHandle,
    home: PathBuf,
    current_version: String,
    state: Arc<Mutex<UpdateState>>,
    persisted: Arc<Mutex<Persisted>>,
    release: Arc<Mutex<Option<ReleaseInfo>>>,
    installer_path: Arc<Mutex<Option<PathBuf>>>,
    get_port: Arc<dyn Fn() -> u16 + Send + Sync>,
}

fn now_ms() -> i64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as i64)
        .unwrap_or(0)
}

fn os_name() -> &'static str {
    if cfg!(target_os = "macos") { "mac" } else if cfg!(target_os = "windows") { "win" } else { "" }
}

fn arch_name() -> &'static str {
    if cfg!(target_arch = "aarch64") { "arm64" } else { "x64" }
}

fn supported_platform() -> bool {
    !os_name().is_empty() && (cfg!(target_arch = "aarch64") || cfg!(target_arch = "x86_64"))
}

fn parse_version(v: &str) -> Option<(u64, u64, u64)> {
    let s = v.trim().trim_start_matches('v');
    let mut it = s.split('.');
    let major = it.next()?.chars().take_while(|c| c.is_ascii_digit()).collect::<String>();
    let minor = it.next()?.chars().take_while(|c| c.is_ascii_digit()).collect::<String>();
    let patch = it.next()?.chars().take_while(|c| c.is_ascii_digit()).collect::<String>();
    if major.is_empty() || minor.is_empty() || patch.is_empty() { return None; }
    Some((major.parse().ok()?, minor.parse().ok()?, patch.parse().ok()?))
}

fn compare_versions(a: &str, b: &str) -> i32 {
    match (parse_version(a), parse_version(b)) {
        (Some(x), Some(y)) => {
            if x > y { 1 } else if x < y { -1 } else { 0 }
        }
        _ => 0,
    }
}

fn is_trusted_url(u: &str) -> bool {
    if u.starts_with("https://") { return true; }
    if let Some(rest) = u.strip_prefix("http://") {
        let host = rest.split('/').next().unwrap_or("").split(':').next().unwrap_or("");
        return host == "127.0.0.1" || host == "localhost";
    }
    false
}

fn host_of(u: &str) -> String {
    let rest = u.split_once("://").map(|(_, r)| r).unwrap_or(u);
    rest.split('/').next().unwrap_or("").split(':').next().unwrap_or("").to_ascii_lowercase()
}

fn pick_assets(assets: &[Asset], os: &str, arch: &str) -> Option<ReleaseInfo> {
    if os.is_empty() { return None; }
    let ext = if os == "mac" { "dmg" } else { "exe" };
    let suffix = format!("-{os}-{arch}.{ext}");
    let installer = assets.iter().find(|a| a.name().ends_with(&suffix)).cloned()?;
    let sums = assets.iter().find(|a| a.name() == "SHA256SUMS.txt").cloned();
    Some(ReleaseInfo { installer, sums })
}

fn parse_sums(text: &str) -> Vec<(String, String)> {
    let mut out = Vec::new();
    for line in text.lines() {
        let line = line.trim_end_matches('\r');
        if line.len() < 66 { continue; }
        let hash = &line[..64];
        if !hash.chars().all(|c| c.is_ascii_hexdigit()) { continue; }
        let rest = &line[64..];
        if !rest.starts_with(char::is_whitespace) && !rest.starts_with('*') { continue; }
        let name = rest.trim_start().trim_start_matches('*').trim();
        if !name.is_empty() { out.push((name.to_string(), hash.to_ascii_lowercase())); }
    }
    out
}

fn should_auto_check(last_check: i64, now: i64) -> bool {
    if last_check == 0 { return true; }
    let d = now - last_check;
    d >= DAY_MS || d < 0
}

fn truncate_chars(s: &str, max: usize) -> String {
    s.chars().take(max).collect()
}

/// 本机系统代理（macOS 读取 scutil --proxy；Windows 读取 IE/系统代理注册表；同时兼容环境变量）。
/// reqwest 只认 HTTP_PROXY 等环境变量，不会自动使用 macOS/Windows 的系统代理设置。
fn system_proxy_url() -> Option<String> {
    for key in ["HTTPS_PROXY", "https_proxy", "ALL_PROXY", "all_proxy", "HTTP_PROXY", "http_proxy"] {
        if let Ok(v) = std::env::var(key) {
            let v = v.trim();
            if !v.is_empty() { return Some(normalize_proxy(v)); }
        }
    }
    #[cfg(target_os = "macos")]
    {
        if let Ok(out) = Command::new("scutil").arg("--proxy").output() {
            if let Some(u) = parse_macos_proxy(&String::from_utf8_lossy(&out.stdout)) {
                return Some(u);
            }
        }
    }
    #[cfg(target_os = "windows")]
    {
        if let Some(u) = windows_proxy_url() { return Some(u); }
    }
    None
}

fn normalize_proxy(v: &str) -> String {
    if v.contains("://") { v.to_string() } else { format!("http://{v}") }
}

/// 解析 `scutil --proxy` 输出：优先 HTTPS 代理，其次 HTTP 代理。
#[cfg_attr(not(target_os = "macos"), allow(dead_code))]
fn parse_macos_proxy(text: &str) -> Option<String> {
    let mut map = std::collections::HashMap::new();
    for line in text.lines() {
        if let Some((k, v)) = line.split_once(':') {
            map.insert(k.trim().to_string(), v.trim().to_string());
        }
    }
    let pick = |enable: &str, host_key: &str, port_key: &str| -> Option<String> {
        if map.get(enable).map(|s| s.as_str()) != Some("1") { return None; }
        let host = map.get(host_key)?.trim();
        if host.is_empty() { return None; }
        let port = map.get(port_key).map(|s| s.trim()).filter(|s| !s.is_empty())?;
        Some(format!("http://{host}:{port}"))
    };
    pick("HTTPSEnable", "HTTPSProxy", "HTTPSPort")
        .or_else(|| pick("HTTPEnable", "HTTPProxy", "HTTPPort"))
}

#[cfg(target_os = "windows")]
fn windows_proxy_url() -> Option<String> {
    let out = Command::new("reg")
        .args(["query", r"HKCU\Software\Microsoft\Windows\CurrentVersion\Internet Settings"])
        .output().ok()?;
    let text = String::from_utf8_lossy(&out.stdout);
    let mut enabled = false;
    let mut server = String::new();
    for line in text.lines() {
        if line.contains("ProxyEnable") && line.contains("0x1") { enabled = true; }
        if line.contains("ProxyServer") {
            if let Some(v) = line.split("REG_SZ").nth(1) { server = v.trim().to_string(); }
        }
    }
    if !enabled || server.is_empty() { return None; }
    // 可能是 host:port，也可能是按协议分号分隔的 http=...;https=...
    for part in server.split(';') {
        let v = part.trim();
        let target = if let Some(rest) = v.strip_prefix("https=") { rest }
            else if let Some(rest) = v.strip_prefix("http=") { rest }
            else if v.contains('=') { continue } else { v };
        if !target.is_empty() { return Some(normalize_proxy(target)); }
    }
    None
}

fn apply_proxy(builder: reqwest::blocking::ClientBuilder) -> reqwest::blocking::ClientBuilder {
    match system_proxy_url().and_then(|u| reqwest::Proxy::all(&u).ok()) {
        Some(p) => builder.proxy(p),
        None => builder,
    }
}

fn http_client(timeout_secs: u64) -> Result<reqwest::blocking::Client, String> {
    apply_proxy(
        reqwest::blocking::Client::builder()
            .connect_timeout(Duration::from_secs(15))
            .timeout(Duration::from_secs(timeout_secs))
            .user_agent("CallFans-Lite-Updater"),
    )
    .build()
    .map_err(|e| e.to_string())
}

fn download_client() -> Result<reqwest::blocking::Client, String> {
    apply_proxy(
        reqwest::blocking::Client::builder()
            .connect_timeout(Duration::from_secs(30))
            .timeout(Duration::from_secs(60 * 30))
            .user_agent("CallFans-Lite-Updater"),
    )
    .build()
    .map_err(|e| e.to_string())
}

fn get_text(url: &str, timeout_secs: u64, api: bool) -> Result<String, String> {
    if !is_trusted_url(url) { return Err("untrusted url".into()); }
    let c = http_client(timeout_secs)?;
    let mut req = c.get(url);
    if api { req = req.header("Accept", "application/vnd.github+json"); }
    let resp = req.send().map_err(|e| e.to_string())?;
    let code = resp.status().as_u16();
    if code != 200 && code != 206 { return Err(format!("HTTP {code}")); }
    let text = resp.text().map_err(|e| e.to_string())?;
    if text.len() > 1024 * 1024 { return Err("response too large".into()); }
    Ok(text)
}

/// 从 GitHub Releases API 地址解析 owner/repo，用于 API 被限流时回退到 releases/latest 页面。
fn github_repo_from_api(url: &str) -> Option<String> {
    let rest = url.strip_prefix("https://api.github.com/repos/")?;
    let mut parts = rest.split('/');
    let owner = parts.next()?.trim();
    let repo = parts.next()?.trim();
    if owner.is_empty() || repo.is_empty() { None } else { Some(format!("{owner}/{repo}")) }
}

/// GitHub API 未登录容易 403 限流：回退到 releases/latest 地址（跟随 302 取 tag），
/// 按 CI 固定命名拼出当前平台安装包与 SHA256SUMS.txt 的下载地址。
fn latest_release_via_html(feed_url: &str) -> Result<Release, String> {
    let repo = github_repo_from_api(feed_url).ok_or_else(|| "更新源不是 GitHub Releases API".to_string())?;
    let os = os_name();
    if os.is_empty() { return Err("当前系统不支持自动更新".into()); }
    let url = format!("https://github.com/{repo}/releases/latest");
    let client = http_client(FEED_TIMEOUT_SECS)?;
    let resp = client.get(&url).send().map_err(|e| e.to_string())?;
    let code = resp.status().as_u16();
    let final_url = resp.url().as_str().to_string();
    if code != 200 && code != 206 { return Err(format!("HTTP {code}")); }
    let tag = final_url.split("/releases/tag/").nth(1)
        .and_then(|s| s.split(['?', '#']).next())
        .map(|s| s.trim().to_string())
        .filter(|s| !s.is_empty() && s.len() <= 64)
        .ok_or_else(|| "无法解析最新版本号".to_string())?;
    let version = tag.trim_start_matches('v');
    let ext = if os == "mac" { "dmg" } else { "exe" };
    let file = format!("CallFans-Lite-{version}-{os}-{}.{ext}", arch_name());
    let base = format!("https://github.com/{repo}/releases/download/{tag}");
    let assets = vec![
        Asset { name: Some(file.clone()), browser_download_url: Some(format!("{base}/{file}")) },
        Asset { name: Some("SHA256SUMS.txt".into()), browser_download_url: Some(format!("{base}/SHA256SUMS.txt")) },
    ];
    Ok(Release {
        tag_name: Some(tag.clone()),
        draft: Some(false),
        prerelease: Some(version.contains('-')),
        body: Some(String::new()),
        html_url: Some(format!("https://github.com/{repo}/releases/tag/{tag}")),
        assets: Some(assets),
    })
}

fn size_of(path: &Path) -> u64 {
    fs::metadata(path).map(|m| m.len()).unwrap_or(0)
}

fn sha256_file(path: &Path) -> Result<String, String> {
    let mut f = File::open(path).map_err(|e| e.to_string())?;
    let mut h = Sha256::new();
    let mut buf = [0u8; 64 * 1024];
    loop {
        let n = f.read(&mut buf).map_err(|e| e.to_string())?;
        if n == 0 { break; }
        h.update(&buf[..n]);
    }
    Ok(hex::encode(h.finalize()))
}

impl UpdateState {
    pub fn empty(status: &str) -> Self {
        Self {
            status: status.into(),
            current: String::new(),
            latest: String::new(),
            notes: String::new(),
            release_url: String::new(),
            progress: 0,
            error: String::new(),
            last_check: 0,
            waiting_for_idle: false,
            supported: false,
        }
    }
}

impl Updater {
    pub fn new(
        app: AppHandle,
        home: PathBuf,
        current_version: String,
        get_port: Arc<dyn Fn() -> u16 + Send + Sync>,
    ) -> Self {
        let state_file = home.join("config").join("update-state.json");
        let mut persisted = Persisted::default();
        if let Ok(s) = fs::read_to_string(&state_file) {
            if let Ok(p) = serde_json::from_str::<Persisted>(&s) {
                persisted = p;
            }
        }
        let state = UpdateState {
            status: "idle".into(),
            current: current_version.clone(),
            latest: String::new(),
            notes: String::new(),
            release_url: String::new(),
            progress: 0,
            error: String::new(),
            last_check: persisted.last_check,
            waiting_for_idle: false,
            supported: supported_platform(),
        };
        Self {
            app,
            home,
            current_version,
            state: Arc::new(Mutex::new(state)),
            persisted: Arc::new(Mutex::new(persisted)),
            release: Arc::new(Mutex::new(None)),
            installer_path: Arc::new(Mutex::new(None)),
            get_port,
        }
    }

    pub fn start(&self) {
        // 清理旧的下载残留 .part
        let upd_dir = self.home.join("updates");
        if let Ok(rd) = fs::read_dir(&upd_dir) {
            for e in rd.flatten() {
                let p = e.path();
                if p.extension().and_then(|s| s.to_str()) == Some("part") {
                    let _ = fs::remove_file(p);
                }
            }
        }
        let u = self.clone();
        thread::spawn(move || {
            // 启动后 45 秒检测一次；之后每小时看一眼是否满一天
            thread::sleep(Duration::from_secs(45));
            loop {
                let last = u.persisted.lock().unwrap().last_check;
                if should_auto_check(last, now_ms()) {
                    let _ = u.check(false);
                }
                thread::sleep(Duration::from_secs(3600));
            }
        });
    }

    pub fn get_state(&self) -> UpdateState {
        self.state.lock().unwrap().clone()
    }

    fn patch(&self, f: impl FnOnce(&mut UpdateState)) -> UpdateState {
        let st = {
            let mut s = self.state.lock().unwrap();
            f(&mut s);
            s.clone()
        };
        let _ = self.app.emit("update-state", &st);
        st
    }

    fn save_persisted(&self) {
        let p = self.persisted.lock().unwrap().clone();
        let file = self.home.join("config").join("update-state.json");
        if let Some(dir) = file.parent() { let _ = fs::create_dir_all(dir); }
        if let Ok(s) = serde_json::to_string(&p) { let _ = fs::write(file, s); }
    }

    fn read_config(&self) -> UpdateConfig {
        let file = self.home.join("config").join("update.json");
        fs::read_to_string(file).ok()
            .and_then(|s| serde_json::from_str::<UpdateConfig>(&s).ok())
            .unwrap_or_default()
    }

    fn feed_url(&self) -> String {
        let cfg = self.read_config();
        if let Some(u) = cfg.feed_url {
            if is_trusted_url(&u) { return u; }
        }
        DEFAULT_FEED.to_string()
    }

    pub fn check(&self, manual: bool) -> UpdateState {
        {
            let s = self.state.lock().unwrap();
            if ["checking", "downloading", "installing", "downloaded"].contains(&s.status.as_str()) {
                return s.clone();
            }
        }
        self.patch(|s| { s.status = "checking".into(); s.error.clear(); });
        let url = self.feed_url();
        let fetched = get_text(&url, FEED_TIMEOUT_SECS, true)
            .and_then(|t| serde_json::from_str::<Release>(&t).map_err(|e| e.to_string()))
            .or_else(|api_err| {
                if github_repo_from_api(&url).is_some() {
                    latest_release_via_html(&url).map_err(|e| format!("API 失败（{api_err}），页面回退也失败（{e}）"))
                } else {
                    Err(api_err)
                }
            });
        match fetched {
            Ok(rel) => {
                let now = now_ms();
                {
                    let mut p = self.persisted.lock().unwrap();
                    p.last_check = now;
                }
                self.save_persisted();
                let latest = rel.tag_name.clone().unwrap_or_default().trim_start_matches('v').to_string();
                let dev = rel.draft.unwrap_or(false) || rel.prerelease.unwrap_or(false);
                if dev || compare_versions(&latest, &self.current_version) <= 0 {
                    *self.release.lock().unwrap() = None;
                    return self.patch(|s| {
                        s.status = "idle".into();
                        s.latest = latest.clone();
                        s.notes.clear();
                        s.release_url.clear();
                        s.last_check = now;
                    });
                }
                let assets = rel.assets.clone().unwrap_or_default();
                let picked = pick_assets(&assets, os_name(), arch_name());
                let Some(picked) = picked else {
                    *self.release.lock().unwrap() = None;
                    return self.patch(|s| {
                        s.status = "error".into();
                        s.latest = latest.clone();
                        s.error = "新版本没有适合当前系统的安装包".into();
                        s.last_check = now;
                    });
                };
                if picked.sums.is_none() {
                    *self.release.lock().unwrap() = None;
                    return self.patch(|s| {
                        s.status = "error".into();
                        s.latest = latest.clone();
                        s.error = "新版本缺少 SHA256SUMS.txt，无法校验，已忽略".into();
                        s.last_check = now;
                    });
                }
                let notes = truncate_chars(rel.body.as_deref().unwrap_or(""), 2000);
                let release_url = rel.html_url.clone().unwrap_or_default();
                *self.release.lock().unwrap() = Some(picked);
                let skipped = !manual && self.persisted.lock().unwrap().skipped_version == latest;
                self.patch(|s| {
                    s.status = if skipped { "idle".into() } else { "available".into() };
                    s.latest = latest.clone();
                    s.notes = notes;
                    s.release_url = release_url;
                    s.last_check = now;
                    s.progress = 0;
                })
            }
            Err(e) => {
                let msg = format!("检测更新失败：{e}");
                self.patch(|s| {
                    if manual {
                        s.status = "error".into();
                        s.error = msg;
                    } else {
                        s.status = "idle".into();
                        s.error.clear();
                    }
                })
            }
        }
    }

    fn download_urls(&self, primary: &str) -> Vec<String> {
        let mut urls = vec![primary.to_string()];
        let host = host_of(primary);
        let github = host == "github.com" || host.ends_with(".github.com")
            || host == "githubusercontent.com" || host.ends_with(".githubusercontent.com");
        if !github { return urls; }
        let cfg = self.read_config();
        let prefixes: Vec<String> = match cfg.download_mirrors {
            Some(v) if !v.is_empty() => v,
            _ => DEFAULT_MIRRORS.iter().map(|s| s.to_string()).collect(),
        };
        for p in prefixes {
            if !p.starts_with("https://") { continue; }
            let u = if p.ends_with('/') { format!("{p}{primary}") } else { format!("{p}/{primary}") };
            if is_trusted_url(&u) && !urls.contains(&u) { urls.push(u); }
        }
        urls
    }

    fn fetch_once(
        &self,
        url: &str,
        part: &Path,
        sha_expected: &str,
    ) -> Result<bool, String> {
        if !is_trusted_url(url) { return Err("untrusted url".into()); }
        let have = size_of(part);
        let client = download_client()?;
        let mut req = client.get(url);
        if have > 0 { req = req.header("Range", format!("bytes={have}-")); }
        let mut resp = req.send().map_err(|e| e.to_string())?;
        let code = resp.status().as_u16();
        if code != 200 && code != 206 { return Err(format!("HTTP {code}")); }
        let partial = code == 206;
        let start = if partial { have } else { 0 };
        let total: u64 = if partial {
            resp.headers().get("content-range").and_then(|v| v.to_str().ok())
                .and_then(|v| v.rsplit('/').next())
                .and_then(|v| v.trim().parse::<u64>().ok())
                .unwrap_or(0)
        } else {
            resp.content_length().unwrap_or(0)
        };
        if total > MAX_INSTALLER_BYTES { return Err("安装包异常大".into()); }
        let mut out = OpenOptions::new().create(true).write(true)
            .append(partial).truncate(!partial).open(part).map_err(|e| e.to_string())?;
        let mut got = start;
        let mut buf = [0u8; 64 * 1024];
        let mut last_emit = Instant::now();
        loop {
            let n = resp.read(&mut buf).map_err(|e| e.to_string())?;
            if n == 0 { break; }
            got += n as u64;
            if got > MAX_INSTALLER_BYTES { return Err("安装包异常大".into()); }
            out.write_all(&buf[..n]).map_err(|e| e.to_string())?;
            if total > 0 && last_emit.elapsed() >= Duration::from_millis(500) {
                last_emit = Instant::now();
                let pct = ((got * 100) / total).min(99) as u32;
                self.patch(|s| { s.progress = pct; });
            }
        }
        out.flush().ok();
        drop(out);
        let complete = total == 0 || got >= total;
        if complete && !sha_expected.is_empty() {
            let got_hash = sha256_file(part)?;
            if got_hash != sha_expected.to_ascii_lowercase() {
                let _ = fs::remove_file(part);
                return Err("安装包校验失败（哈希不一致），已丢弃".into());
            }
        }
        Ok(complete)
    }

    pub fn download(&self) -> UpdateState {
        let rel = self.release.lock().unwrap().clone();
        let Some(rel) = rel else { return self.get_state(); };
        let status = self.state.lock().unwrap().status.clone();
        if !["available", "error"].contains(&status.as_str()) || self.state.lock().unwrap().latest.is_empty() {
            return self.get_state();
        }
        let upd_dir = self.home.join("updates");
        let _ = fs::create_dir_all(&upd_dir);
        let name = Path::new(rel.installer.name()).file_name()
            .and_then(|s| s.to_str()).unwrap_or("").to_string();
        if name.is_empty() { return self.get_state(); }
        let target = upd_dir.join(&name);
        let part = upd_dir.join(format!("{name}.part"));
        self.patch(|s| { s.status = "downloading".into(); s.progress = 0; s.error.clear(); });
        let result: Result<(), String> = (|| {
            let sums_url = rel.sums.as_ref().map(|a| a.url().to_string()).unwrap_or_default();
            let sums_text = get_text(&sums_url, 30, false)?;
            let want = parse_sums(&sums_text).into_iter()
                .find(|(n, _)| n == &name).map(|(_, h)| h)
                .ok_or_else(|| "校验和文件里没有这个安装包".to_string())?;
            let urls = self.download_urls(rel.installer.url());
            let mut errors: Vec<String> = Vec::new();
            for url in &urls {
                for _ in 0..2 {
                    match self.fetch_once(url, &part, &want) {
                        Ok(true) => {
                            if target.exists() { let _ = fs::remove_file(&target); }
                            fs::rename(&part, &target).map_err(|e| e.to_string())?;
                            return Ok(());
                        }
                        Ok(false) => { errors.push(format!("{} 连接中断", host_of(url))); }
                        Err(e) => {
                            if e.contains("校验失败") { return Err(e); }
                            errors.push(format!("{}: {e}", host_of(url)));
                        }
                    }
                }
            }
            let brief = errors.iter().take(4).cloned().collect::<Vec<_>>().join("；");
            Err(format!("所有下载地址都失败了（{brief}）"))
        })();
        match result {
            Ok(()) => {
                *self.installer_path.lock().unwrap() = Some(target);
                let st = self.patch(|s| {
                    s.status = "downloaded".into();
                    s.progress = 100;
                    s.waiting_for_idle = true;
                });
                self.watch_idle();
                st
            }
            Err(e) => self.patch(|s| {
                s.status = "error".into();
                s.error = format!("下载失败：{e}");
                s.progress = 0;
            }),
        }
    }

    fn is_idle(&self) -> bool {
        let port = (self.get_port)();
        let url = format!("http://127.0.0.1:{port}/lite/update/idle");
        let Ok(c) = reqwest::blocking::Client::builder().timeout(Duration::from_secs(3)).build() else {
            return false;
        };
        let Ok(resp) = c.get(&url).send() else { return false; };
        if resp.status().as_u16() != 200 { return false; }
        let Ok(v) = resp.json::<serde_json::Value>() else { return false; };
        v.get("idle").and_then(|x| x.as_bool()).unwrap_or(false)
    }

    fn watch_idle(&self) {
        let u = self.clone();
        thread::spawn(move || {
            let mut streak = 0;
            loop {
                thread::sleep(Duration::from_secs(IDLE_POLL_SECS));
                if u.state.lock().unwrap().status != "downloaded" { break; }
                if u.is_idle() { streak += 1; } else { streak = 0; continue; }
                if streak < 2 { continue; }
                let version = u.state.lock().unwrap().latest.clone();
                if u.ask_install(&version) {
                    let _ = u.do_install();
                    break;
                }
                // 用户选「稍后」：1 小时后再问
                streak = 0;
                for _ in 0..60 {
                    thread::sleep(Duration::from_secs(IDLE_POLL_SECS));
                    if u.state.lock().unwrap().status != "downloaded" { return; }
                }
            }
        });
    }

    fn ask_install(&self, version: &str) -> bool {
        #[cfg(target_os = "macos")]
        {
            let script = format!(
                "display dialog \"当前没有任务在执行，可以安装新版本 {version} 了。\" buttons {{\"稍后\", \"现在安装并重启\"}} default button \"现在安装并重启\" with title \"CallFans Lite\""
            );
            return Command::new("osascript").args(["-e", &script]).output()
                .map(|o| String::from_utf8_lossy(&o.stdout).contains("现在安装并重启"))
                .unwrap_or(false);
        }
        #[cfg(target_os = "windows")]
        {
            let script = "$ErrorActionPreference='Stop'; Add-Type -AssemblyName PresentationFramework; $v=$env:CALLFANS_UPDATE_VERSION; $r=[System.Windows.MessageBox]::Show(\"当前没有任务在执行，可以安装新版本 $v 了。\", 'CallFans Lite', 'YesNo', 'Question'); if ($r -eq 'Yes') { exit 0 } else { exit 1 }";
            return Command::new("powershell")
                .args(["-NoProfile", "-STA", "-Command", script])
                .env("CALLFANS_UPDATE_VERSION", version)
                .stdin(Stdio::null())
                .output()
                .map(|o| o.status.success())
                .unwrap_or(false);
        }
        #[allow(unreachable_code)]
        { let _ = version; false }
    }

    pub fn install_now(&self) -> InstallResult {
        if self.state.lock().unwrap().status != "downloaded" {
            return InstallResult { ok: false, reason: Some("not-downloaded".into()) };
        }
        if !self.is_idle() {
            return InstallResult { ok: false, reason: Some("busy".into()) };
        }
        match self.do_install() {
            Ok(()) => InstallResult { ok: true, reason: None },
            Err(e) => {
                self.patch(|s| { s.status = "error".into(); s.error = format!("安装失败：{e}"); });
                InstallResult { ok: false, reason: Some("install-failed".into()) }
            }
        }
    }

    fn do_install(&self) -> Result<(), String> {
        let installer = self.installer_path.lock().unwrap().clone()
            .ok_or_else(|| "没有已下载的安装包".to_string())?;
        self.patch(|s| { s.status = "installing".into(); s.waiting_for_idle = false; });
        #[cfg(target_os = "macos")]
        {
            let exe = std::env::current_exe().map_err(|e| e.to_string())?;
            let app_bundle = exe.parent().and_then(|p| p.parent()).and_then(|p| p.parent())
                .ok_or_else(|| "当前不是安装版，无法自动安装".to_string())?;
            if !app_bundle.to_string_lossy().ends_with(".app") {
                return Err("当前不是安装版，无法自动安装".into());
            }
            let script_path = std::env::temp_dir().join(format!("callfans-update-{}.sh", std::process::id()));
            let script = r#"#!/bin/bash
PID="$1"; DMG="$2"; APP="$3"
while kill -0 "$PID" 2>/dev/null; do sleep 1; done
MNT="$(mktemp -d /tmp/callfans-upd.XXXXXX)"
hdiutil attach -nobrowse -readonly -mountpoint "$MNT" "$DMG" >/dev/null || { open "$APP"; exit 1; }
SRC="$(ls -d "$MNT"/*.app | head -1)"
BAK="$APP.update-backup"
rm -rf "$BAK"
if mv "$APP" "$BAK" && ditto "$SRC" "$APP" && codesign --verify --deep --strict "$APP"; then rm -rf "$BAK"; else rm -rf "$APP"; mv "$BAK" "$APP"; fi
hdiutil detach "$MNT" -quiet; rm -rf "$MNT" "$0"
open "$APP"
"#;
            fs::write(&script_path, script).map_err(|e| e.to_string())?;
            #[cfg(unix)]
            {
                use std::os::unix::fs::PermissionsExt;
                let _ = fs::set_permissions(&script_path, fs::Permissions::from_mode(0o700));
            }
            Command::new("/bin/bash")
                .arg(&script_path)
                .arg(std::process::id().to_string())
                .arg(&installer)
                .arg(app_bundle)
                .stdin(Stdio::null()).stdout(Stdio::null()).stderr(Stdio::null())
                .spawn().map_err(|e| e.to_string())?;
            let app = self.app.clone();
            thread::spawn(move || { thread::sleep(Duration::from_millis(300)); app.exit(0); });
            Ok(())
        }
        #[cfg(target_os = "windows")]
        {
            use std::os::windows::process::CommandExt;
            const CREATE_NO_WINDOW: u32 = 0x0800_0000;
            let cmd = format!("ping 127.0.0.1 -n 5 >nul & \"{}\" /S --force-run", installer.display());
            Command::new("cmd.exe").args(["/c", &cmd])
                .creation_flags(CREATE_NO_WINDOW)
                .stdin(Stdio::null()).stdout(Stdio::null()).stderr(Stdio::null())
                .spawn().map_err(|e| e.to_string())?;
            let app = self.app.clone();
            thread::spawn(move || { thread::sleep(Duration::from_millis(300)); app.exit(0); });
            Ok(())
        }
        #[cfg(not(any(target_os = "macos", target_os = "windows")))]
        {
            let _ = installer;
            Err("当前系统不支持自动安装".into())
        }
    }

    pub fn skip(&self) -> UpdateState {
        let latest = self.state.lock().unwrap().latest.clone();
        if !latest.is_empty() {
            self.persisted.lock().unwrap().skipped_version = latest;
            self.save_persisted();
        }
        let status = self.state.lock().unwrap().status.clone();
        if status == "available" {
            return self.patch(|s| { s.status = "idle".into(); });
        }
        self.get_state()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn compares_versions() {
        assert_eq!(compare_versions("v1.0.10", "1.0.9"), 1);
        assert_eq!(compare_versions("1.0.72", "1.0.72"), 0);
        assert_eq!(compare_versions("1.0.2-ci.1", "1.0.2"), 0);
        assert_eq!(compare_versions("bad", "1.0.2"), 0);
    }

    #[test]
    fn picks_installer_and_sums() {
        let assets = vec![
            Asset { name: Some("CallFans-Lite-1.0.73-mac-arm64.dmg".into()), browser_download_url: Some("https://x/a".into()) },
            Asset { name: Some("CallFans-Lite-1.0.73-win-x64.exe".into()), browser_download_url: Some("https://x/b".into()) },
            Asset { name: Some("SHA256SUMS.txt".into()), browser_download_url: Some("https://x/s".into()) },
        ];
        let mac = pick_assets(&assets, "mac", "arm64").unwrap();
        assert_eq!(mac.installer.name(), "CallFans-Lite-1.0.73-mac-arm64.dmg");
        assert!(mac.sums.is_some());
        let win = pick_assets(&assets, "win", "x64").unwrap();
        assert_eq!(win.installer.name(), "CallFans-Lite-1.0.73-win-x64.exe");
        assert!(pick_assets(&assets, "linux", "x64").is_none());
    }

    #[test]
    fn parses_sums() {
        let h = "a".repeat(64);
        let text = format!("{h} *CallFans-Lite-1.0.73-mac-arm64.dmg\r\n{}  SHA256SUMS.txt\n", "B".repeat(64));
        let sums = parse_sums(&text);
        assert_eq!(sums.len(), 2);
        assert_eq!(sums[0].1, h);
        assert_eq!(sums[1].1, "b".repeat(64));
    }

    #[test]
    fn parses_github_repo_from_api_url() {
        assert_eq!(github_repo_from_api("https://api.github.com/repos/lei-q/callfans-lite/releases/latest").as_deref(), Some("lei-q/callfans-lite"));
        assert_eq!(github_repo_from_api("https://example.com/feed"), None);
    }

    #[test]
    fn parses_macos_system_proxy() {
        let out = "<dictionary> {\n  HTTPEnable : 1\n  HTTPPort : 8080\n  HTTPProxy : 127.0.0.1\n  HTTPSEnable : 1\n  HTTPSPort : 27890\n  HTTPSProxy : 127.0.0.1\n}\n";
        assert_eq!(parse_macos_proxy(out).as_deref(), Some("http://127.0.0.1:27890"));
        assert_eq!(parse_macos_proxy("HTTPSEnable : 0\nHTTPEnable : 1\nHTTPProxy : 10.0.0.2\nHTTPPort : 3128\n").as_deref(), Some("http://10.0.0.2:3128"));
        assert_eq!(parse_macos_proxy("HTTPSEnable : 0\nHTTPEnable : 0\n"), None);
    }

    #[test]
    fn trusted_urls() {
        assert!(is_trusted_url("https://api.github.com/x"));
        assert!(is_trusted_url("http://127.0.0.1:13200/lite/update/idle"));
        assert!(!is_trusted_url("http://example.com/x"));
        assert!(!is_trusted_url("file:///tmp/x"));
    }

    #[test]
    fn auto_check_daily() {
        let now = 10 * DAY_MS;
        assert!(should_auto_check(0, now));
        assert!(!should_auto_check(now - DAY_MS + 1, now));
        assert!(should_auto_check(now - DAY_MS, now));
        assert!(should_auto_check(now + 10, now));
    }
}

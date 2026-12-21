// CallFans Lite 桌面外壳（Tauri 版）：启动内置后端（JRE + Spring Boot jar + Redis 兼容进程），
// 在窗口里显示 http://127.0.0.1:<端口> 的界面；关窗口只是隐藏（定时任务继续跑），退出时才停后端。
//
// 与 Electron 版（desktop/main.js）对齐：端口挑选、后端启动参数、数据目录 ~/.callfans（旧目录
// ~/CallFans 首次启动改名迁移）、单实例、托盘、菜单、启动闪屏、关闭即隐藏、退出先停后端。
#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

mod updater;

use std::{
    env,
    fs::{self, OpenOptions},
    net::TcpListener,
    path::{Path, PathBuf},
    process::{Child, Command, Stdio},
    sync::{Arc, Mutex},
    thread,
    time::{Duration, Instant},
};

use tauri::{
    menu::{AboutMetadata, IsMenuItem, Menu, MenuItem, PredefinedMenuItem, Submenu},
    tray::{MouseButton, MouseButtonState, TrayIconBuilder, TrayIconEvent},
    Manager, RunEvent, WebviewWindow, WebviewWindowBuilder, WindowEvent,
};

const PREFERRED_PORT: u16 = 13200;
const IS_MAC: bool = cfg!(target_os = "macos");
const IS_WIN: bool = cfg!(target_os = "windows");

/// 与 desktop/home-dir.js 对齐：CALLFANS_HOME 优先；~/.callfans 不存在而 ~/CallFans 在就把旧目录改名过来
/// （macOS/Linux 在原位置留符号链接，旧脚本里写死的路径还能用；Windows 不建）。
fn resolve_home() -> PathBuf {
    if let Some(h) = env::var_os("CALLFANS_HOME") {
        if !h.is_empty() {
            return PathBuf::from(h);
        }
    }
    let base = env::var_os("HOME")
        .or_else(|| env::var_os("USERPROFILE"))
        .map(PathBuf::from)
        .unwrap_or_else(|| PathBuf::from("."));
    let next = base.join(".callfans");
    let legacy = base.join("CallFans");
    if next.exists() {
        return next;
    }
    if !legacy.is_dir() {
        return next;
    }
    if fs::rename(&legacy, &next).is_err() {
        return legacy; // 迁移失败就继续用旧目录，不让数据「消失」
    }
    if !IS_WIN {
        let _ = std::os::unix::fs::symlink(&next, &legacy);
    }
    next
}

struct Shell {
    home: PathBuf,
    /// 内置后端资源目录：打包后是 <app>/Contents/Resources/backend；开发时可用 CALLFANS_BACKEND_DIR 指定
    backend_dir: Mutex<PathBuf>,
    port: Mutex<u16>,
    origin: Mutex<String>,
    child: Mutex<Option<Child>>,
}

/// 端口：首选 13200（登录态/书签都按它），被占就重试，仍不行让系统分配
fn pick_port(prefer: u16, retries: u32) -> u16 {
    for i in 0..=retries {
        if TcpListener::bind(("127.0.0.1", prefer)).is_ok() {
            return prefer;
        }
        if i < retries {
            thread::sleep(Duration::from_millis(500));
        }
    }
    TcpListener::bind(("127.0.0.1", 0))
        .ok()
        .and_then(|l| l.local_addr().ok())
        .map(|a| a.port())
        .unwrap_or(prefer)
}

fn java_bin(backend: &Path) -> PathBuf {
    backend.join("runtime").join("bin").join(if IS_WIN { "java.exe" } else { "java" })
}

fn start_backend(shell: &Shell, port: u16) -> std::io::Result<()> {
    let home = &shell.home;
    let backend = shell.backend_dir.lock().unwrap().clone();
    let backend = &backend;
    let logs = home.join("logs");
    fs::create_dir_all(&logs)?;
    let out = OpenOptions::new().create(true).append(true).open(logs.join("backend-console.log"))?;
    let err = out.try_clone()?;

    let redis = backend.join(if IS_WIN { "redis-server.exe" } else { "redis-server" });
    // 直播流服务需要一个 Node 运行时：Electron 版直接用 Electron 自带的，Tauri 版随包带 node/
    let node = backend.join("node").join("bin").join(if IS_WIN { "node.exe" } else { "node" });
    // 运行环境下载完成后由后端写入 runtime/env.json（PATH 追加目录与 ANDROID_HOME/APPIUM_HOME 等），重启应用后加载
    let mut runtime_dirs: Vec<PathBuf> = Vec::new();
    let mut runtime_vars: Vec<(String, String)> = Vec::new();
    if let Ok(raw) = fs::read_to_string(home.join("runtime").join("env.json")) {
        if let Ok(cfg) = serde_json::from_str::<serde_json::Value>(&raw) {
            if let Some(arr) = cfg.get("path").and_then(|v| v.as_array()) {
                for item in arr {
                    if let Some(s) = item.as_str() {
                        if !s.is_empty() { runtime_dirs.push(PathBuf::from(s)); }
                    }
                }
            }
            if let Some(obj) = cfg.get("vars").and_then(|v| v.as_object()) {
                for (k, v) in obj {
                    if let Some(s) = v.as_str() { runtime_vars.push((k.clone(), s.to_string())); }
                }
            }
        }
    }
    let mut extra_path: Vec<PathBuf> = runtime_dirs;
    extra_path.push(home.join("runtime").join("bin"));
    if !IS_WIN {
        extra_path.push(PathBuf::from("/opt/homebrew/bin"));
        extra_path.push(PathBuf::from("/usr/local/bin"));
    }
    if let Some(path) = env::var_os("PATH") {
        extra_path.extend(env::split_paths(&path));
    }
    let path = env::join_paths(extra_path).unwrap_or_default();

    let mut cmd = Command::new(java_bin(backend));
    cmd.arg("-Dspring.profiles.active=lite")
        .arg(format!("-Dserver.port={port}"))
        .arg(format!("-Dcallfans.home={}", home.display()))
        .arg(format!("-Dcallfans.cache.local.binary={}", redis.display()))
        .arg(format!("-Dcallfans.lite.live.node={}", node.display()))
        .arg(format!("-Dcallfans.lite.live.script={}", backend.join("streaming-server").join("app.mjs").display()))
        .arg("-Dcallfans.lite.open-browser=false")
        .arg("-Dcallfans.desktop.shell=true")
        .arg("-Djava.awt.headless=true")
        .arg("-Dfile.encoding=UTF-8")
        .arg("-Xmx1g")
        .arg("-jar")
        .arg(backend.join("callfans-lite.jar"))
        .current_dir(home)
        .env("CALLFANS_HOME", home)
        .env("PATH", path)
        .stdin(Stdio::null())
        .stdout(Stdio::from(out))
        .stderr(Stdio::from(err));
    for (k, v) in runtime_vars {
        cmd.env(k, v);
    }
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        const CREATE_NO_WINDOW: u32 = 0x0800_0000; // 别弹黑色命令行窗口
        cmd.creation_flags(CREATE_NO_WINDOW);
    }
    let child = cmd.spawn()?;
    *shell.child.lock().unwrap() = Some(child);
    Ok(())
}

fn probe(port: u16) -> bool {
    let url = format!("http://127.0.0.1:{port}/auth/cloud/identity");
    reqwest::blocking::Client::builder()
        .timeout(Duration::from_secs(2))
        .build()
        .ok()
        .and_then(|c| c.get(url).send().ok())
        .map(|r| r.status().as_u16() == 200)
        .unwrap_or(false)
}

fn wait_ready(port: u16, timeout: Duration) -> bool {
    let t0 = Instant::now();
    while t0.elapsed() < timeout {
        if probe(port) {
            return true;
        }
        thread::sleep(Duration::from_millis(500));
    }
    false
}

fn stop_backend(shell: &Shell) {
    if let Some(mut child) = shell.child.lock().unwrap().take() {
        if IS_WIN {
            let _ = Command::new("taskkill").args(["/pid", &child.id().to_string(), "/T"]).output();
        } else {
            let _ = child.kill();
        }
        let _ = child.wait();
    }
}

fn show_window(app: &tauri::AppHandle) {
    if let Some(w) = app.get_webview_window("main") {
        let _ = w.show();
        let _ = w.unminimize();
        let _ = w.set_focus();
    }
}

fn open_dir(dir: &Path) {
    #[cfg(target_os = "macos")]
    let _ = Command::new("open").arg(dir).spawn();
    #[cfg(target_os = "windows")]
    let _ = Command::new("explorer").arg(dir).spawn();
    #[cfg(all(unix, not(target_os = "macos")))]
    let _ = Command::new("xdg-open").arg(dir).spawn();
}

fn build_menu(app: &tauri::AppHandle) -> tauri::Result<Menu<tauri::Wry>> {
    let open_data = MenuItem::with_id(app, "open-home", "打开数据目录", true, None::<&str>)?;
    let open_logs = MenuItem::with_id(app, "open-logs", "打开日志目录", true, None::<&str>)?;
    let quit = MenuItem::with_id(app, "quit", if IS_MAC { "退出 CallFans Lite" } else { "退出" }, true, None::<&str>)?;
    let sep1 = PredefinedMenuItem::separator(app)?;
    let file = Submenu::with_items(app, "文件", true, &[&open_data, &open_logs, &sep1, &quit])?;
    let edit = Submenu::with_items(app, "编辑", true, &[
        &PredefinedMenuItem::undo(app, None)?,
        &PredefinedMenuItem::redo(app, None)?,
        &PredefinedMenuItem::separator(app)?,
        &PredefinedMenuItem::cut(app, None)?,
        &PredefinedMenuItem::copy(app, None)?,
        &PredefinedMenuItem::paste(app, None)?,
        &PredefinedMenuItem::select_all(app, None)?,
    ])?;
    let reload = MenuItem::with_id(app, "reload", "重新加载", true, None::<&str>)?;
    let fullscreen = MenuItem::with_id(app, "fullscreen", "全屏", true, None::<&str>)?;
    let sep2 = PredefinedMenuItem::separator(app)?;
    let view = Submenu::with_items(app, "视图", true, &[&reload, &sep2, &fullscreen])?;

    let app_menu = if IS_MAC {
        Some(Submenu::with_items(app, "CallFans Lite", true, &[
            &PredefinedMenuItem::about(app, None, Some(AboutMetadata::default()))?,
            &PredefinedMenuItem::separator(app)?,
            &PredefinedMenuItem::hide(app, None)?,
            &PredefinedMenuItem::hide_others(app, None)?,
            &PredefinedMenuItem::separator(app)?,
            &quit,
        ])?)
    } else {
        None
    };

    let mut items: Vec<&dyn IsMenuItem<tauri::Wry>> = Vec::new();
    if let Some(m) = &app_menu {
        items.push(m);
    }
    items.push(&file);
    items.push(&edit);
    items.push(&view);
    Menu::with_items(app, &items)
}

fn build_tray(app: &tauri::AppHandle) -> tauri::Result<()> {
    let show = MenuItem::with_id(app, "show", "打开 CallFans Lite", true, None::<&str>)?;
    let quit = MenuItem::with_id(app, "quit-tray", "退出", true, None::<&str>)?;
    let sep = PredefinedMenuItem::separator(app)?;
    let menu = Menu::with_items(app, &[&show, &sep, &quit])?;
    let mut builder = TrayIconBuilder::with_id("main").tooltip("CallFans Lite").menu(&menu);
    if let Some(icon) = app.default_window_icon() {
        builder = builder.icon(icon.clone());
    }
    builder
        .on_menu_event(|app, e| match e.id().as_ref() {
            "show" => show_window(app),
            "quit-tray" => app.exit(0),
            _ => {}
        })
        .on_tray_icon_event(|tray, event| {
            if let TrayIconEvent::Click { button: MouseButton::Left, button_state: MouseButtonState::Up, .. } = event {
                show_window(tray.app_handle());
            }
        })
        .build(app)?;
    Ok(())
}

/// 页面（高性能设置「应用并重启」）请求：停掉后端 → 用同一端口重启 → 就绪后重新加载页面。
/// 配置回滚（runtime.json）与端口变更通知等 Electron 版的细节在后续提交里补齐。
#[tauri::command]
fn restart_backend(app: tauri::AppHandle) -> serde_json::Value {
    let Some(state) = app.try_state::<Arc<Shell>>() else {
        return serde_json::json!({ "ok": false, "error": "no-state" });
    };
    let shell = state.inner().clone();
    let app2 = app.clone();
    std::thread::spawn(move || {
        let prev_port = *shell.port.lock().unwrap();
        stop_backend(&shell);
        let port = pick_port(prev_port, 10);
        if start_backend(&shell, port).is_err() || !wait_ready(port, Duration::from_secs(90)) {
            eprintln!("重启后端失败（端口 {port}）");
            return;
        }
        *shell.port.lock().unwrap() = port;
        *shell.origin.lock().unwrap() = format!("http://127.0.0.1:{port}");
        if let Some(w) = app2.get_webview_window("main") {
            if port == prev_port {
                let _ = w.eval("location.reload()");
            } else {
                let v = app2.package_info().version.to_string();
                let url = format!("http://127.0.0.1:{port}/?v={v}");
                let _ = w.eval(&format!("window.location.replace({url:?})"));
            }
        }
    });
    serde_json::json!({ "ok": true, "started": true })
}

#[tauri::command]
fn get_update_state(updater: tauri::State<'_, updater::Updater>) -> updater::UpdateState {
    updater.get_state()
}

#[tauri::command]
async fn check_update(app: tauri::AppHandle) -> updater::UpdateState {
    let Some(upd) = app.try_state::<updater::Updater>() else {
        return updater::UpdateState::empty("no-updater");
    };
    let st = upd.inner().clone();
    let fallback = st.clone();
    tauri::async_runtime::spawn_blocking(move || st.check(true))
        .await
        .unwrap_or_else(|_| fallback.get_state())
}

#[tauri::command]
async fn download_update(app: tauri::AppHandle) -> updater::UpdateState {
    let Some(upd) = app.try_state::<updater::Updater>() else {
        return updater::UpdateState::empty("no-updater");
    };
    let st = upd.inner().clone();
    let fallback = st.clone();
    tauri::async_runtime::spawn_blocking(move || st.download())
        .await
        .unwrap_or_else(|_| fallback.get_state())
}

#[tauri::command]
async fn install_update_now(app: tauri::AppHandle) -> updater::InstallResult {
    let Some(upd) = app.try_state::<updater::Updater>() else {
        return updater::InstallResult { ok: false, reason: Some("unsupported".into()) };
    };
    let st = upd.inner().clone();
    tauri::async_runtime::spawn_blocking(move || st.install_now())
        .await
        .unwrap_or_else(|_| updater::InstallResult { ok: false, reason: Some("install-failed".into()) })
}

#[tauri::command]
fn skip_update(updater: tauri::State<'_, updater::Updater>) -> updater::UpdateState {
    updater.skip()
}

fn main() {
    let shell = Arc::new(Shell {
        home: resolve_home(),
        backend_dir: Mutex::new(PathBuf::from("resources/backend")),
        port: Mutex::new(PREFERRED_PORT),
        origin: Mutex::new(String::new()),
        child: Mutex::new(None),
    });

    let app = tauri::Builder::default()
        .plugin(tauri_plugin_single_instance::init(|app, _argv, _cwd| show_window(app)))
        .invoke_handler(tauri::generate_handler![
            restart_backend,
            get_update_state,
            check_update,
            download_update,
            install_update_now,
            skip_update,
        ])
        .setup({
            let shell = shell.clone();
            move |app| {
                let version = app.package_info().version.to_string();
                // 打包后资源在 <App>/Contents/Resources/backend；开发时回落到仓库里的 resources/backend
                let bdir = if let Some(p) = env::var_os("CALLFANS_BACKEND_DIR") {
                    PathBuf::from(p)
                } else {
                    let res = app.path().resource_dir().map(|d| d.join("backend")).unwrap_or_else(|_| PathBuf::from("resources/backend"));
                    if res.is_dir() { res } else {
                        let dev = PathBuf::from(env!("CARGO_MANIFEST_DIR")).join("resources").join("backend");
                        if dev.join("callfans-lite.jar").exists() { dev } else { res }
                    }
                };
                *shell.backend_dir.lock().unwrap() = bdir;
                app.manage(shell.clone());

                let shell_for_port = shell.clone();
                let port_getter: Arc<dyn Fn() -> u16 + Send + Sync> =
                    Arc::new(move || *shell_for_port.port.lock().unwrap());
                let updater = updater::Updater::new(
                    app.handle().clone(),
                    shell.home.clone(),
                    version.clone(),
                    port_getter,
                );
                app.manage(updater.clone());
                updater.start();

                let mut builder = WebviewWindowBuilder::new(app, "main", tauri::WebviewUrl::App("index.html".into()))
                    .initialization_script(include_str!("../shim.js"))
                    .title("CallFans Lite")
                    .inner_size(1440.0, 900.0)
                    .min_inner_size(1100.0, 700.0);
                #[cfg(target_os = "macos")]
                {
                    builder = builder.title_bar_style(tauri::TitleBarStyle::Overlay).hidden_title(true);
                }
                let win = builder.build()?;

                let shell_bg = shell.clone();
                let win_bg: WebviewWindow = win.clone();
                thread::spawn(move || {
                    let port = pick_port(PREFERRED_PORT, 10);
                    *shell_bg.port.lock().unwrap() = port;
                    *shell_bg.origin.lock().unwrap() = format!("http://127.0.0.1:{port}");
                    if let Err(e) = start_backend(&shell_bg, port) {
                        eprintln!("启动内置后端失败：{e}");
                        return;
                    }
                    if wait_ready(port, Duration::from_secs(150)) {
                        let url = format!("http://127.0.0.1:{port}/?v={version}");
                        let _ = win_bg.eval(&format!("window.location.replace({url:?})"));
                    } else {
                        eprintln!("内置后端在 150 秒内没有就绪");
                    }
                });

                if let Ok(menu) = build_menu(app.handle()) {
                    let _ = app.set_menu(menu);
                }
                let _ = build_tray(app.handle());
                Ok(())
            }
        })
        .on_menu_event(|app, event| match event.id().as_ref() {
            "open-home" | "open-logs" => {
                if let Some(shell) = app.try_state::<Arc<Shell>>() {
                    let dir = if event.id().as_ref() == "open-home" { shell.home.clone() } else { shell.home.join("logs") };
                    open_dir(&dir);
                }
            }
            "quit" => app.exit(0),
            "reload" => {
                if let Some(w) = app.get_webview_window("main") {
                    let _ = w.eval("location.reload()");
                }
            }
            "fullscreen" => {
                if let Some(w) = app.get_webview_window("main") {
                    let fs = w.is_fullscreen().unwrap_or(false);
                    let _ = w.set_fullscreen(!fs);
                }
            }
            _ => {}
        })
        .on_window_event(|window, event| {
            if let WindowEvent::CloseRequested { api, .. } = event {
                api.prevent_close();
                let _ = window.hide();      // 关闭窗口只是隐藏，后端定时任务继续跑
            }
        })
        .build(tauri::generate_context!())
        .expect("failed to build CallFans Lite");

    app.run(|app, event| {
        if let RunEvent::ExitRequested { .. } | RunEvent::Exit = event {
            if let Some(shell) = app.try_state::<Arc<Shell>>() {
                stop_backend(&shell);
            }
        }
    });
}

package cn.callfans.admin.lite;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;

/**
 * Python 脚本环境一键安装（不依赖系统 Python）：
 * <ol>
 *   <li>下载 python-build-standalone 的 CPython 3.12 免安装包（固定版本 + SHA-256 写死），解压到 {@code runtime/python}；</li>
 *   <li>用它创建虚拟环境 {@code runtime/py}；</li>
 *   <li>安装随包内置的 {@code sma-autoui} 加固 wheel（classpath:lite/python/），并用 pip 从国内镜像 / 官方 PyPI
 *       补齐它的第三方依赖。</li>
 * </ol>
 * 下载源可选：国内镜像（npmmirror 的 python-build-standalone 镜像 + 清华 / 阿里 PyPI 镜像，默认）或官方源
 * （GitHub Release + PyPI 官方）；一个源失败会自动换另一个。
 */
public final class PythonRuntimeInstaller {
    private static final Logger log = LoggerFactory.getLogger(PythonRuntimeInstaller.class);

    public static final String RELEASE = "20261215";
    public static final String PY_VERSION = "3.12.16";
    public static final String ASSET_VERSION = PY_VERSION + "+" + RELEASE;
    /** 随包内置的 sma-autoui 版本（与 uiauto master 的 setup.cfg 保持一致）。 */
    public static final String SMA_AUTOUI_VERSION = "1.5.0";
    static final String WHEEL_RESOURCE_PATTERN = "classpath*:lite/python/sma_autoui-" + SMA_AUTOUI_VERSION + "-*.whl";

    static final String MIRROR_BASE = "https://registry.npmmirror.com/-/binary/python-build-standalone/" + RELEASE + "/";
    static final String OFFICIAL_BASE = "https://github.com/astral-sh/python-build-standalone/releases/download/" + RELEASE + "/";

    public static final String PIP_MIRROR_TUNA = "https://pypi.tuna.tsinghua.edu.cn/simple";
    public static final String PIP_MIRROR_ALIYUN = "https://mirrors.aliyun.com/pypi/simple/";
    public static final String PIP_OFFICIAL = "https://pypi.org/simple";

    public record Target(String rustTarget, String sha256) { }

    /** 平台（os-arch）→ 下载目标与固定 SHA-256（取自 GitHub Release 20261215 的 digest 字段）。 */
    private static final Map<String, Target> TARGETS = Map.of(
            "mac-aarch64", new Target("aarch64-apple-darwin", "608715a9847420a9928bdf8d2fb8138b85fdd688880a5f957c25513160597255"),
            "mac-x86_64", new Target("x86_64-apple-darwin", "c6383b7e07bfda82bde259e716b1a66b57e794601bc883c4a60a14d5685fa995"),
            "win-x86_64", new Target("x86_64-pc-windows-msvc", "51ce1061f62891598a63d3adefd55d4e6381ac82f2d2dbc7fe352511789831da"),
            "win-aarch64", new Target("aarch64-pc-windows-msvc", "64477f2573a4acc1c61310ea50e5d02320da04c0529a61e1f93bc52325b53fcc"),
            "linux-x86_64", new Target("x86_64-unknown-linux-gnu", "482ab7e324d42b0701f9ae88a8a86e9591b84a9a89d69e91d760796474609aad"),
            "linux-aarch64", new Target("aarch64-unknown-linux-gnu", "377068f63325422b75679c9c1b3f9a73d5630ea545b289cfe4bc6b969dfd1c20")
    );

    private PythonRuntimeInstaller() { }

    // ───────────────────────── 平台 / 清单 ─────────────────────────

    static String osFamily(String osName) {
        String os = osName == null ? "" : osName.toLowerCase(Locale.ROOT);
        if (os.contains("mac") || os.contains("darwin")) return "mac";
        if (os.contains("win")) return "win";
        if (os.contains("linux")) return "linux";
        return "";
    }

    static String archName(String osArch) {
        String a = osArch == null ? "" : osArch.toLowerCase(Locale.ROOT);
        if (a.equals("aarch64") || a.equals("arm64")) return "aarch64";
        if (a.equals("amd64") || a.equals("x86_64") || a.equals("x64")) return "x86_64";
        return "";
    }

    /** 当前 JVM 平台的下载目标；不支持的平台返回 null。 */
    public static Target target() {
        return target(System.getProperty("os.name", ""), System.getProperty("os.arch", ""));
    }

    static Target target(String osName, String osArch) {
        String key = osFamily(osName) + "-" + archName(osArch);
        return TARGETS.get(key);
    }

    public static boolean supported() {
        return target() != null;
    }

    static String assetName(Target t) {
        return "cpython-" + ASSET_VERSION + "-" + t.rustTarget() + "-install_only_stripped.tar.gz";
    }

    /** 下载地址；+ 号转成 %2B（npmmirror 跳转后的 CDN 地址也是这种形式）。 */
    static String downloadUrl(String source, Target t) {
        String asset = assetName(t).replace("+", "%2B");
        return ("official".equals(source) ? OFFICIAL_BASE : MIRROR_BASE) + asset;
    }

    /** 下载源顺序：官方源优先或国内镜像优先，失败时自动换另一个兜底。 */
    public static List<String> sourceOrder(String source) {
        String s = normalizeSource(source);
        return "official".equals(s) ? List.of("official", "mirror") : List.of("mirror", "official");
    }

    public static String normalizeSource(String source) {
        if (source == null || source.isBlank() || "auto".equalsIgnoreCase(source.trim())) return "auto";
        String s = source.trim().toLowerCase(Locale.ROOT);
        if ("mirror".equals(s) || "official".equals(s)) return s;
        throw new IllegalArgumentException("不支持的下载源：" + source + "（可选：auto / mirror / official）");
    }

    /** pip 源顺序：国内 = 清华 → 阿里 → 官方；官方 = PyPI 官方 → 清华。 */
    public static List<String> pipIndexes(String source) {
        String s = normalizeSource(source);
        return "official".equals(s)
                ? List.of(PIP_OFFICIAL, PIP_MIRROR_TUNA)
                : List.of(PIP_MIRROR_TUNA, PIP_MIRROR_ALIYUN, PIP_OFFICIAL);
    }

    static String sourceLabel(String source) {
        return "official".equals(source) ? "官方源" : "国内镜像";
    }

    // ───────────────────────── 路径 ─────────────────────────

    /** 虚拟环境里的 python 可执行文件（POSIX：bin/python；Windows：Scripts/python.exe）；不存在返回 null。 */
    public static Path venvPython(Path home) {
        return venvPythonIn(home.resolve("runtime").resolve("py"));
    }

    public static Path venvPythonIn(Path venvDir) {
        for (String rel : new String[]{"bin/python", "bin/python3", "Scripts/python.exe", "python.exe"}) {
            Path p = venvDir.resolve(rel);
            if (Files.isRegularFile(p)) return p;
        }
        return null;
    }

    /** 解压后的基础 Python 可执行文件（python-build-standalone 的 install_only 包：mac 在 bin/，Windows 在根目录）。 */
    static Path basePython(Path baseDir) {
        for (String rel : new String[]{"bin/python3.12", "bin/python3", "bin/python", "python.exe"}) {
            Path p = baseDir.resolve(rel);
            if (Files.isRegularFile(p)) return p;
        }
        return null;
    }

    /** 虚拟环境的 site-packages 目录（Windows 在 Lib/，POSIX 在 lib/pythonX.Y/）。 */
    static List<Path> sitePackageDirs(Path home) {
        Path venv = home.resolve("runtime").resolve("py");
        List<Path> siteDirs = new ArrayList<>();
        siteDirs.add(venv.resolve("Lib").resolve("site-packages"));
        Path lib = venv.resolve("lib");
        if (Files.isDirectory(lib)) {
            try (Stream<Path> s = Files.list(lib)) {
                s.filter(Files::isDirectory).forEach(p -> siteDirs.add(p.resolve("site-packages")));
            } catch (IOException ignored) { }
        }
        return siteDirs;
    }

    /**
     * 已安装的框架是否包含 OCR 独立子进程隔离修复（vision/ocr_worker.py 纯 Python 源码）。
     * 旧 wheel 没有这个文件，不能抵御 RapidOCR/ONNX Runtime 原生访问冲突崩溃。
     */
    public static boolean installedHasOcrIsolation(Path home) {
        for (Path site : sitePackageDirs(home)) {
            if (Files.isRegularFile(site.resolve("sma_autoui").resolve("vision").resolve("ocr_worker.py"))) {
                return true;
            }
        }
        return false;
    }

    /** wheel 资源里是否带有 OCR 隔离文件（纯 Python 源码文件）。 */
    static boolean wheelHasOcrIsolation(Resource r) {
        if (r == null) return false;
        try (InputStream in = r.getInputStream();
             java.util.zip.ZipInputStream z = new java.util.zip.ZipInputStream(in)) {
            for (java.util.zip.ZipEntry e; (e = z.getNextEntry()) != null; ) {
                if ("sma_autoui/vision/ocr_worker.py".equals(e.getName())) return true;
            }
        } catch (Exception ignored) { }
        return false;
    }

    /**
     * 当前内置 wheel 是否包含 OCR 子进程隔离文件。
     * <p>正式安装包由 CI 用 sma_autoui master 重新编译 wheel，包含该文件；
     * 本地直接构建（仓库里跟踪的旧 wheel）可能没有，此时不能强制要求/自动重装旧包。</p>
     */
    public static boolean bundledWheelHasOcrIsolation(Target target) {
        if (target == null) return false;
        try { return wheelHasOcrIsolation(bundledWheel(target)); } catch (Exception e) { return false; }
    }

    /** 当前虚拟环境里已安装的 sma-autoui 版本（读 dist-info/METADATA；没装返回 null）。 */
    public static String installedSmaAutouiVersion(Path home) {
        List<Path> siteDirs = sitePackageDirs(home);
        for (Path site : siteDirs) {
            if (!Files.isDirectory(site)) continue;
            try (Stream<Path> s = Files.list(site)) {
                List<Path> infos = s.filter(p -> p.getFileName().toString().startsWith("sma_autoui-")
                                && p.getFileName().toString().endsWith(".dist-info"))
                        .sorted().toList();
                for (Path info : infos) {
                    Path metadata = info.resolve("METADATA");
                    if (!Files.isRegularFile(metadata)) continue;
                    for (String line : Files.readAllLines(metadata, StandardCharsets.UTF_8)) {
                        if (line.startsWith("Version:")) return line.substring("Version:".length()).trim();
                    }
                }
            } catch (IOException ignored) { }
        }
        return null;
    }

    /** 内置 wheel 与目标平台是否匹配。 */
    static boolean wheelMatchesTarget(String name, Target target) {
        return wheelScore(name, target) >= 0;
    }

    /** 平台专用 wheel 记 1，py3-none-any 记 0，不匹配返回 -1。 */
    static int wheelScore(String name, Target target) {
        if (name == null) return -1;
        String lower = name.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("sma_autoui-" + SMA_AUTOUI_VERSION + "-") || !lower.endsWith(".whl")) return -1;
        if (!lower.contains("-cp312-") && !lower.endsWith("-py3-none-any.whl")) return -1;
        String rt = target.rustTarget().toLowerCase(Locale.ROOT);
        if (lower.endsWith("-py3-none-any.whl")) return 0;
        if (rt.contains("windows-msvc")) {
            if (rt.startsWith("x86_64")) return lower.contains("-win_amd64.whl") ? 1 : -1;
            if (rt.startsWith("aarch64")) return lower.contains("-win_arm64.whl") ? 1 : -1;
            return -1;
        }
        if (rt.contains("apple-darwin")) {
            boolean macWheel = lower.contains("-macosx_");
            if (!macWheel) return -1;
            if (lower.contains("_universal2.whl")) return 1;
            if (rt.startsWith("aarch64")) return lower.contains("_arm64.whl") ? 1 : -1;
            if (rt.startsWith("x86_64")) return lower.contains("_x86_64.whl") ? 1 : -1;
        }
        if (rt.contains("linux")) {
            // Nuitka 构建脚本产出的标签是 cp312-cp312-linux_x86_64；同时兼容 manylinux wheel
            boolean x64 = lower.contains("linux_x86_64.whl") || (lower.contains("manylinux") && lower.contains("_x86_64.whl"));
            boolean arm64 = lower.contains("linux_aarch64.whl") || (lower.contains("manylinux") && lower.contains("_aarch64.whl"));
            if (rt.startsWith("x86_64")) return x64 ? 1 : -1;
            if (rt.startsWith("aarch64")) return arm64 ? 1 : -1;
            return -1;
        }
        return -1;
    }

    /** 在候选资源里选当前平台最匹配的内置 wheel（没有返回 null）。 */
    static Resource pickBundledWheel(Resource[] resources, Target target) {
        Resource picked = null;
        int best = -1;
        if (resources == null) return null;
        for (Resource r : resources) {
            int score = wheelScore(r.getFilename(), target);
            if (score > best) { best = score; picked = r; }
        }
        return picked;
    }

    /** 找到当前平台的内置 sma-autoui wheel；没有对应平台的 wheel 时返回 null。 */
    public static Resource bundledWheel(Target target) throws IOException {
        Resource[] resources = new PathMatchingResourcePatternResolver().getResources(WHEEL_RESOURCE_PATTERN);
        return pickBundledWheel(resources, target);
    }

    /** 把内置 wheel 释放到 {@code runtime/wheels/} 供 pip 安装，返回本地文件。 */
    public static Path releaseBundledWheel(Path home, Target target) throws IOException {
        Resource r = bundledWheel(target);
        if (r == null) return null;
        String name = r.getFilename();
        if (name == null || !name.toLowerCase(Locale.ROOT).endsWith(".whl")) throw new IOException("内置 wheel 文件名不合法");
        Path dir = home.resolve("runtime").resolve("wheels");
        Files.createDirectories(dir);
        Path out = dir.resolve(name);
        Path tmp = dir.resolve(name + ".tmp");
        try (InputStream in = r.getInputStream()) {
            Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
        }
        Files.move(tmp, out, StandardCopyOption.REPLACE_EXISTING);
        return out;
    }

    // ───────────────────────── 基础 Python 下载与解压 ─────────────────────────

    /**
     * 确保 {@code runtime/python} 下有可用的 CPython 3.12（没有就下载、校验、解压），返回基础 python 可执行文件路径。
     * @param log 进度日志回调（一行一行写进安装任务的日志）
     */
    public static Path ensureBasePython(Path runtime, String source, Consumer<String> log) throws Exception {
        Path baseDir = runtime.resolve("python");
        Path existing = basePython(baseDir);
        if (existing != null && isPy312(existing)) {
            log.accept("检测到已有 Python " + PY_VERSION + "：" + existing);
            return existing;
        }
        Target t = target();
        if (t == null) throw new IOException("当前平台暂不支持一键安装 Python（支持 macOS / Windows / Linux 的 x64 / arm64）");
        Files.createDirectories(runtime);
        Path dlDir = runtime.resolve("dl");
        Files.createDirectories(dlDir);
        Path archive = dlDir.resolve(assetName(t));
        boolean downloaded = false;
        List<String> errors = new ArrayList<>();
        for (String src : sourceOrder(source)) {
            String url = downloadUrl(src, t);
            log.accept("下载 Python " + PY_VERSION + "（" + sourceLabel(src) + "）：" + url);
            try {
                download(url, archive, t.sha256(), (got, total) -> {
                    if (total > 0) log.accept("已下载 " + mb(got) + " / " + mb(total) + " MB（" + (int) Math.min(100, got * 100 / total) + "%）");
                    else log.accept("已下载 " + mb(got) + " MB");
                });
                downloaded = true;
                break;
            } catch (Exception e) {
                String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                log.accept("这个下载源失败（" + msg + "），换下一个…");
                errors.add(sourceLabel(src) + "：" + msg);
            }
        }
        if (!downloaded) throw new IOException("无法下载 Python（所有下载源都失败了：" + String.join("；", errors) + "）");

        log.accept("校验通过，正在解压 Python 到 " + baseDir + " …");
        Path tmp = runtime.resolve(".python-extract");
        deleteRecursively(tmp);
        extractTarGz(archive, tmp);
        if (basePython(tmp) == null) {
            deleteRecursively(tmp);
            throw new IOException("解压后没有找到 Python 可执行文件");
        }
        deleteRecursively(baseDir);
        try {
            Files.move(tmp, baseDir, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            Files.move(tmp, baseDir, StandardCopyOption.REPLACE_EXISTING);
        }
        Files.deleteIfExists(archive);
        Path py = basePython(baseDir);
        if (py == null || !isPy312(py)) throw new IOException("安装 Python 后校验失败");
        log.accept("Python " + PY_VERSION + " 已解压：" + py);
        return py;
    }

    static boolean isPy312(Path exe) {
        try {
            Process p = new ProcessBuilder(exe.toString(), "-V").redirectErrorStream(true).start();
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!p.waitFor(15, TimeUnit.SECONDS)) { p.destroyForcibly(); return false; }
            return out.contains("Python 3.12");
        } catch (Exception e) {
            return false;
        }
    }

    // ───────────────────────── 下载 ─────────────────────────

    interface Progress { void accept(long got, long total); }

    /** 下载到 dest 并校验 SHA-256；失败不留下半截文件。 */
    static void download(String url, Path dest, String expectSha, Progress progress) throws IOException {
        Files.createDirectories(dest.getParent());
        Path part = dest.resolveSibling(dest.getFileName() + ".part");
        Files.deleteIfExists(part);
        HttpURLConnection conn = open(url);
        boolean ok = false;
        try {
            long total = conn.getContentLengthLong();
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            try (InputStream in = new BufferedInputStream(conn.getInputStream());
                 OutputStream out = new BufferedOutputStream(Files.newOutputStream(part))) {
                byte[] buf = new byte[64 * 1024];
                long got = 0, lastAt = 0, lastTime = System.currentTimeMillis();
                int n;
                while ((n = in.read(buf)) >= 0) {
                    if (n == 0) continue;
                    out.write(buf, 0, n);
                    md.update(buf, 0, n);
                    got += n;
                    long now = System.currentTimeMillis();
                    long step = total > 0 ? Math.max(2L * 1024 * 1024, total / 10) : 4L * 1024 * 1024;
                    if (now - lastTime >= 1000 && got - lastAt >= step) {
                        progress.accept(got, total);
                        lastAt = got; lastTime = now;
                    }
                }
                progress.accept(got, total);
            }
            String actual = HexFormat.of().formatHex(md.digest());
            if (!actual.equalsIgnoreCase(expectSha)) {
                throw new IOException("下载文件校验失败（sha256 不一致），可能下载不完整或镜像文件被篡改");
            }
            Files.move(part, dest, StandardCopyOption.REPLACE_EXISTING);
            ok = true;
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        } finally {
            conn.disconnect();
            if (!ok) Files.deleteIfExists(part);
        }
    }

    /** 打开下载连接（手动跟随 HTTPS 跳转；超时 / 读超时限制，避免卡死）。 */
    static HttpURLConnection open(String url) throws IOException {
        URI current;
        try { current = URI.create(url); } catch (Exception e) { throw new IOException("下载地址不合法"); }
        for (int hop = 0; hop < 6; hop++) {
            String scheme = current.getScheme() == null ? "" : current.getScheme().toLowerCase(Locale.ROOT);
            boolean loopback = current.getHost() != null && (current.getHost().equalsIgnoreCase("127.0.0.1") || current.getHost().equalsIgnoreCase("localhost"));
            if (!"https".equals(scheme) && !("http".equals(scheme) && loopback)) throw new IOException("拒绝非 HTTPS 下载地址");
            HttpURLConnection c = (HttpURLConnection) new URL(current.toString()).openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(15_000);
            c.setReadTimeout(60_000);
            c.setRequestProperty("User-Agent", "CallFans-Lite");
            c.setRequestProperty("Accept-Encoding", "identity");
            int code = c.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (loc == null || loc.isBlank()) throw new IOException("HTTP " + code + "（没有跳转地址）");
                current = current.resolve(loc.trim());
                continue;
            }
            if (code != 200) {
                c.disconnect();
                throw new IOException("HTTP " + code);
            }
            return c;
        }
        throw new IOException("下载跳转次数过多");
    }

    // ───────────────────────── tar.gz 解压 ─────────────────────────

    /**
     * 解压 python-build-standalone 的 tar.gz（普通文件 / 目录 / 符号链接；跳过 pax、长文件名头等元数据外的一切）。
     * 归档顶层目录是 {@code python/}，解压时剥掉它，内容直接落到 dest 下；拒绝包含 .. 的条目和越界符号链接。
     */
    static void extractTarGz(Path archive, Path dest) throws IOException {
        extractTarGz(archive, dest, "python");
    }

    /** 解压 tar.gz 并剥掉指定的顶层目录（如 python/ 或 node-v26.15.1-darwin-arm64/）。 */
    static void extractTarGz(Path archive, Path dest, String topDir) throws IOException {
        Path base = dest.toAbsolutePath().normalize();
        Files.createDirectories(base);
        byte[] header = new byte[512];
        String paxPath = null, longName = null;
        try (InputStream raw = new BufferedInputStream(Files.newInputStream(archive));
             GZIPInputStream gz = new GZIPInputStream(raw)) {
            while (true) {
                if (!readFully(gz, header)) break;
                if (isZeroBlock(header)) break;
                String name = cstr(header, 0, 100);
                String prefix = cstr(header, 345, 155);
                if (!prefix.isEmpty()) name = prefix + "/" + name;
                long size = parseOctal(header, 124, 12);
                char type = (char) (header[156] & 0xff);
                String link = cstr(header, 157, 100);
                long padded = (size + 511) / 512 * 512;
                long pad = padded - size;
                if (type == 'x' || type == 'g' || type == 'L') {
                    byte[] data = readN(gz, size);
                    skipExact(gz, pad);
                    if (type == 'x') paxPath = paxPath(data);
                    else if (type == 'L') longName = new String(data, StandardCharsets.UTF_8).replace("\0", "").trim();
                    continue;
                }
                if (paxPath != null) { name = paxPath; paxPath = null; }
                if (longName != null) { name = longName; longName = null; }
                String rel = normalizeEntry(name, topDir);
                if (rel == null || rel.isEmpty()) {
                    skipExact(gz, padded);
                    continue;
                }
                Path target = base.resolve(rel).normalize();
                if (!target.startsWith(base)) throw new IOException("非法的归档路径：" + name);
                switch (type) {
                    case '5' -> {
                        skipExact(gz, padded);
                        Files.createDirectories(target);
                    }
                    case '0', '\0', '7' -> {
                        Files.createDirectories(target.getParent());
                        Files.deleteIfExists(target);
                        try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(target))) {
                            copyExact(gz, out, size);
                        }
                        skipExact(gz, pad);
                        long mode = parseOctal(header, 100, 8);
                        if ((mode & 0111) != 0) target.toFile().setExecutable(true, false);
                    }
                    case '2' -> {
                        skipExact(gz, padded);
                        Path linkTarget = target.getParent().resolve(link).normalize();
                        if (!linkTarget.startsWith(base)) throw new IOException("非法的符号链接：" + name + " -> " + link);
                        Files.createDirectories(target.getParent());
                        Files.deleteIfExists(target);
                        try {
                            Files.createSymbolicLink(target, Path.of(link));
                        } catch (UnsupportedOperationException | FileSystemException e) {
                            // 不支持符号链接的环境（如无权限的 Windows）：目标是普通文件就复制一份
                            if (Files.isRegularFile(linkTarget)) Files.copy(linkTarget, target, StandardCopyOption.REPLACE_EXISTING);
                        }
                    }
                    default -> skipExact(gz, padded);   // 硬链接 / 设备文件等忽略
                }
            }
        }
    }

    /** 把归档条目名转换成目标相对路径：剥掉顶层 python/；其他顶层直接忽略（返回 null）；含 .. 或绝对路径抛异常。 */
    static String normalizeEntry(String name) throws IOException {
        return normalizeEntry(name, "python");
    }

    static String normalizeEntry(String name, String topDir) throws IOException {
        String n = name.replace('\\', '/');
        while (n.startsWith("./")) n = n.substring(2);
        if (n.startsWith("/")) throw new IOException("非法的归档路径：" + name);
        for (String seg : n.split("/")) {
            if ("..".equals(seg)) throw new IOException("非法的归档路径：" + name);
        }
        String dir = topDir == null ? "" : topDir.replace('\\', '/');
        while (dir.endsWith("/")) dir = dir.substring(0, dir.length() - 1);
        if (dir.isEmpty()) return n;
        if (n.equals(dir) || n.equals(dir + "/")) return "";
        if (!n.startsWith(dir + "/")) return null;
        return n.substring(dir.length() + 1);
    }

    private static String paxPath(byte[] data) {
        String s = new String(data, StandardCharsets.UTF_8);
        for (String line : s.split("\n")) {
            int sp = line.indexOf(' ');
            int eq = line.indexOf('=', sp + 1);
            if (sp > 0 && eq > sp && "path".equals(line.substring(sp + 1, eq))) {
                return line.substring(eq + 1);
            }
        }
        return null;
    }

    private static boolean readFully(InputStream in, byte[] buf) throws IOException {
        int off = 0;
        while (off < buf.length) {
            int n = in.read(buf, off, buf.length - off);
            if (n < 0) return off > 0;
            off += n;
        }
        return true;
    }

    private static boolean isZeroBlock(byte[] b) {
        for (byte x : b) if (x != 0) return false;
        return true;
    }

    private static String cstr(byte[] b, int off, int len) {
        int end = off;
        while (end < off + len && b[end] != 0) end++;
        return new String(b, off, end - off, StandardCharsets.UTF_8);
    }

    static long parseOctal(byte[] b, int off, int len) {
        String s = cstr(b, off, len).trim();
        if (s.isEmpty()) return 0;
        try { return Long.parseLong(s, 8); } catch (NumberFormatException e) { return 0; }
    }

    private static byte[] readN(InputStream in, long n) throws IOException {
        if (n < 0 || n > 16L * 1024 * 1024) throw new IOException("归档条目过大");
        ByteArrayOutputStream out = new ByteArrayOutputStream((int) n);
        copyExact(in, out, n);
        return out.toByteArray();
    }

    private static void copyExact(InputStream in, OutputStream out, long n) throws IOException {
        byte[] buf = new byte[64 * 1024];
        long left = n;
        while (left > 0) {
            int r = in.read(buf, 0, (int) Math.min(buf.length, left));
            if (r < 0) throw new IOException("归档数据不完整");
            out.write(buf, 0, r);
            left -= r;
        }
    }

    private static void skipExact(InputStream in, long n) throws IOException {
        byte[] buf = new byte[64 * 1024];
        long left = n;
        while (left > 0) {
            int r = in.read(buf, 0, (int) Math.min(buf.length, left));
            if (r < 0) throw new IOException("归档数据不完整");
            left -= r;
        }
    }

    public static void deleteRecursively(Path dir) {
        if (dir == null || !Files.exists(dir)) return;
        try (Stream<Path> s = Files.walk(dir)) {
            s.sorted(Comparator.reverseOrder()).forEach(p -> {
                try { Files.deleteIfExists(p); } catch (IOException ignored) { }
            });
        } catch (IOException ignored) { }
    }

    private static String mb(long bytes) {
        return String.format(Locale.ROOT, "%.1f", bytes / 1024.0 / 1024.0);
    }
}

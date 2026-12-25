package cn.callfans.admin.lite;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/** Python 脚本环境一键安装：版本清单 / 下载源切换 / sha256 校验 / tar.gz 解压（含路径穿越防护）。 */
class PythonRuntimeInstallerTest {
    private HttpServer server;

    @BeforeEach
    void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        byte[] payload = "fake-python-archive-bytes".getBytes(StandardCharsets.UTF_8);
        server.createContext("/ok", ex -> {
            ex.sendResponseHeaders(200, payload.length);
            try (OutputStream out = ex.getResponseBody()) { out.write(payload); }
        });
        server.createContext("/redir", ex -> {
            ex.getResponseHeaders().add("Location", "/ok");
            ex.sendResponseHeaders(302, -1);
            ex.close();
        });
        server.createContext("/bad", ex -> { ex.sendResponseHeaders(500, -1); ex.close(); });
        server.start();
    }

    @AfterEach
    void stopServer() {
        if (server != null) server.stop(0);
    }

    private String base() { return "http://127.0.0.1:" + server.getAddress().getPort(); }

    private static Resource named(String filename, byte content) {
        return new ByteArrayResource(new byte[]{content}) {
            @Override public String getFilename() { return filename; }
        };
    }

    @Test
    void manifestPinsVersionHashAndSwitchesSources() {
        PythonRuntimeInstaller.Target macArm = PythonRuntimeInstaller.target("Mac OS X", "aarch64");
        PythonRuntimeInstaller.Target macX64 = PythonRuntimeInstaller.target("Mac OS X", "x86_64");
        PythonRuntimeInstaller.Target winX64 = PythonRuntimeInstaller.target("Windows 11", "amd64");
        PythonRuntimeInstaller.Target winArm = PythonRuntimeInstaller.target("Windows 10", "aarch64");
        PythonRuntimeInstaller.Target linuxX64 = PythonRuntimeInstaller.target("Linux", "amd64");
        PythonRuntimeInstaller.Target linuxArm = PythonRuntimeInstaller.target("Linux", "aarch64");
        assertNotNull(macArm);
        assertNotNull(macX64);
        assertNotNull(winX64);
        assertNotNull(winArm);
        assertNotNull(linuxX64);
        assertNotNull(linuxArm);
        assertNull(PythonRuntimeInstaller.target("FreeBSD", "amd64"));
        for (PythonRuntimeInstaller.Target t : List.of(macArm, macX64, winX64, winArm, linuxX64, linuxArm)) {
            String asset = PythonRuntimeInstaller.assetName(t);
            assertTrue(asset.startsWith("cpython-3.12.16+20261215-"), asset);
            assertTrue(asset.endsWith("-install_only_stripped.tar.gz"), asset);
            assertTrue(t.sha256().matches("[0-9a-f]{64}"), "sha256 固定 64 位十六进制");
            String mirror = PythonRuntimeInstaller.downloadUrl("mirror", t);
            String official = PythonRuntimeInstaller.downloadUrl("official", t);
            assertTrue(mirror.startsWith("https://registry.npmmirror.com/-/binary/python-build-standalone/20261215/"), mirror);
            assertTrue(mirror.contains("%2B"), "URL 里的 + 号编码为 %2B：" + mirror);
            assertTrue(official.startsWith("https://github.com/astral-sh/python-build-standalone/releases/download/20261215/"), official);
        }
        assertEquals(List.of("mirror", "official"), PythonRuntimeInstaller.sourceOrder(null));
        assertEquals(List.of("mirror", "official"), PythonRuntimeInstaller.sourceOrder("mirror"));
        assertEquals(List.of("official", "mirror"), PythonRuntimeInstaller.sourceOrder("official"));
        assertThrows(IllegalArgumentException.class, () -> PythonRuntimeInstaller.normalizeSource("bogus"));

        assertEquals(PythonRuntimeInstaller.PIP_MIRROR_TUNA, PythonRuntimeInstaller.pipIndexes("mirror").get(0));
        assertEquals(PythonRuntimeInstaller.PIP_OFFICIAL, PythonRuntimeInstaller.pipIndexes("official").get(0));
        assertTrue(PythonRuntimeInstaller.pipIndexes("official").contains(PythonRuntimeInstaller.PIP_MIRROR_TUNA), "官方源失败时回落到国内镜像");
        assertTrue(PythonRuntimeInstaller.pipIndexes("mirror").contains(PythonRuntimeInstaller.PIP_OFFICIAL));
    }

    @Test
    void venvAndBasePythonLocatePerPlatformPaths(@TempDir Path home) throws Exception {
        assertNull(PythonRuntimeInstaller.venvPython(home));
        Path posix = home.resolve("runtime/py/bin/python");
        Files.createDirectories(posix.getParent());
        Files.writeString(posix, "#!/bin/sh\n");
        assertEquals(posix, PythonRuntimeInstaller.venvPython(home));

        Path winHome = Files.createTempDirectory(home, "win");
        Path scripts = winHome.resolve("runtime/py/Scripts/python.exe");
        Files.createDirectories(scripts.getParent());
        Files.writeString(scripts, "MZ");
        assertEquals(scripts, PythonRuntimeInstaller.venvPython(winHome));

        Path base = home.resolve("python");
        Path baseMac = base.resolve("bin/python3.12");
        Files.createDirectories(baseMac.getParent());
        Files.writeString(baseMac, "#!/bin/sh\n");
        assertEquals(baseMac, PythonRuntimeInstaller.basePython(base));

        Path winBase = Files.createTempDirectory(home, "base");
        Files.writeString(winBase.resolve("python.exe"), "MZ");
        assertEquals(winBase.resolve("python.exe"), PythonRuntimeInstaller.basePython(winBase));
    }

    @Test
    void readsInstalledSmaAutouiVersionFromDistInfo(@TempDir Path home) throws Exception {
        assertNull(PythonRuntimeInstaller.installedSmaAutouiVersion(home));
        Path info = home.resolve("runtime/py/lib/python3.12/site-packages/sma_autoui-1.5.0.dist-info");
        Files.createDirectories(info);
        Files.writeString(info.resolve("METADATA"), "Metadata-Version: 2.4\nName: sma-autoui\nVersion: 1.5.0\n");
        assertEquals("1.5.0", PythonRuntimeInstaller.installedSmaAutouiVersion(home));

        Path win = Files.createTempDirectory(home, "win");
        Path winInfo = win.resolve("runtime/py/Lib/site-packages/sma_autoui-1.3.2.dist-info");
        Files.createDirectories(winInfo);
        Files.writeString(winInfo.resolve("METADATA"), "Name: sma-autoui\nVersion: 1.3.2\n");
        assertEquals("1.3.2", PythonRuntimeInstaller.installedSmaAutouiVersion(win));
    }

    @Test
    void detectsOcrIsolationFileInInstalledWheel(@TempDir Path home) throws Exception {
        assertFalse(PythonRuntimeInstaller.installedHasOcrIsolation(home));
        Path worker = home.resolve("runtime/py/Lib/site-packages/sma_autoui/vision/ocr_worker.py");
        Files.createDirectories(worker.getParent());
        Files.writeString(worker, "# worker\n");
        assertTrue(PythonRuntimeInstaller.installedHasOcrIsolation(home));
    }

    @Test
    void detectsOcrIsolationInsideWheelArchive() throws Exception {
        ByteArrayOutputStream plain = new ByteArrayOutputStream();
        try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(plain)) {
            z.putNextEntry(new java.util.zip.ZipEntry("sma_autoui/vision/__init__.py"));
            z.write("x".getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
        assertFalse(PythonRuntimeInstaller.wheelHasOcrIsolation(new ByteArrayResource(plain.toByteArray())));

        ByteArrayOutputStream withWorker = new ByteArrayOutputStream();
        try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(withWorker)) {
            z.putNextEntry(new java.util.zip.ZipEntry("sma_autoui/vision/ocr_worker.py"));
            z.write("# worker\n".getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
        assertTrue(PythonRuntimeInstaller.wheelHasOcrIsolation(new ByteArrayResource(withWorker.toByteArray())));
        assertFalse(PythonRuntimeInstaller.wheelHasOcrIsolation(null));
    }

    @Test
    void picksBundledWheelForCurrentPlatform() {
        PythonRuntimeInstaller.Target win = PythonRuntimeInstaller.target("Windows 11", "amd64");
        PythonRuntimeInstaller.Target mac = PythonRuntimeInstaller.target("Mac OS X", "aarch64");
        PythonRuntimeInstaller.Target linux = PythonRuntimeInstaller.target("Linux", "amd64");
        Resource winWheel = named("sma_autoui-1.5.0-cp312-cp312-win_amd64.whl", (byte) 1);
        Resource macWheel = named("sma_autoui-1.5.0-cp312-cp312-macosx_11_0_arm64.whl", (byte) 2);
        Resource linuxWheel = named("sma_autoui-1.5.0-cp312-cp312-linux_x86_64.whl", (byte) 5);
        Resource any = named("sma_autoui-1.5.0-py3-none-any.whl", (byte) 3);
        Resource old = named("sma_autoui-1.4.0-cp312-cp312-win_amd64.whl", (byte) 4);
        Resource[] all = {old, macWheel, any, winWheel, linuxWheel};

        assertTrue(PythonRuntimeInstaller.wheelMatchesTarget("sma_autoui-1.5.0-cp312-cp312-win_amd64.whl", win));
        assertFalse(PythonRuntimeInstaller.wheelMatchesTarget("sma_autoui-1.5.0-cp312-cp312-macosx_11_0_arm64.whl", win));
        assertTrue(PythonRuntimeInstaller.wheelMatchesTarget("sma_autoui-1.5.0-cp312-cp312-linux_x86_64.whl", linux));
        assertFalse(PythonRuntimeInstaller.wheelMatchesTarget("sma_autoui-1.5.0-cp312-cp312-win_amd64.whl", linux));
        assertTrue(PythonRuntimeInstaller.wheelMatchesTarget("sma_autoui-1.5.0-cp312-cp312-manylinux_2_17_x86_64.manylinux2014_x86_64.whl", linux));
        assertEquals(winWheel, PythonRuntimeInstaller.pickBundledWheel(all, win), "优先平台专用 wheel");
        assertEquals(macWheel, PythonRuntimeInstaller.pickBundledWheel(all, mac));
        assertEquals(linuxWheel, PythonRuntimeInstaller.pickBundledWheel(all, linux));
        assertEquals(winWheel, PythonRuntimeInstaller.pickBundledWheel(new Resource[]{any, winWheel}, win));
        assertEquals(any, PythonRuntimeInstaller.pickBundledWheel(new Resource[]{any}, win), "没有平台 wheel 时退回纯 Python wheel");
        assertNull(PythonRuntimeInstaller.pickBundledWheel(new Resource[]{macWheel}, win));
    }

    @Test
    void discoversBundledWheelsFromResources() throws Exception {
        PythonRuntimeInstaller.Target win = PythonRuntimeInstaller.target("Windows 11", "amd64");
        PythonRuntimeInstaller.Target mac = PythonRuntimeInstaller.target("Mac OS X", "aarch64");
        Resource w = PythonRuntimeInstaller.bundledWheel(win);
        Resource m = PythonRuntimeInstaller.bundledWheel(mac);
        assertNotNull(w, "应能发现 Windows 加固 wheel");
        assertNotNull(m, "应能发现 macOS 加固 wheel");
        assertEquals("sma_autoui-1.5.0-cp312-cp312-win_amd64.whl", w.getFilename());
        assertEquals("sma_autoui-1.5.0-cp312-cp312-macosx_11_0_arm64.whl", m.getFilename());
    }

    // ───────────────────────── tar.gz ─────────────────────────

    private static byte[] tgz(String... entries) throws IOException {
        ByteArrayOutputStream tar = new ByteArrayOutputStream();
        for (int i = 0; i + 1 < entries.length; i += 2) {
            String spec = entries[i];
            String content = entries[i + 1];
            // spec 形如 "path|type|mode|link"
            String[] p = spec.split("\\|", -1);
            String name = p[0];
            char type = p.length > 1 && !p[1].isEmpty() ? p[1].charAt(0) : '0';
            int mode = p.length > 2 && !p[2].isEmpty() ? Integer.parseInt(p[2], 8) : 0644;
            String link = p.length > 3 ? p[3] : "";
            byte[] data = content == null ? new byte[0] : content.getBytes(StandardCharsets.UTF_8);
            if (type == '2') { link = content == null ? "" : content; data = new byte[0]; }
            tar.writeBytes(header(name, data.length, mode, type, link));
            tar.writeBytes(data);
            int pad = (512 - (data.length % 512)) % 512;
            tar.writeBytes(new byte[pad]);
        }
        tar.writeBytes(new byte[1024]);
        ByteArrayOutputStream gz = new ByteArrayOutputStream();
        try (GZIPOutputStream out = new GZIPOutputStream(gz)) { out.write(tar.toByteArray()); }
        return gz.toByteArray();
    }

    private static byte[] header(String name, long size, int mode, char type, String link) {
        byte[] h = new byte[512];
        put(h, 0, name);
        put(h, 100, String.format("%07o", mode));
        put(h, 124, String.format("%011o", size));
        h[156] = (byte) type;
        if (link != null && !link.isEmpty()) put(h, 157, link);
        Arrays.fill(h, 148, 156, (byte) ' ');
        int sum = 0;
        for (byte b : h) sum += b & 0xff;
        put(h, 148, String.format("%06o", sum));
        h[154] = 0;
        h[155] = ' ';
        return h;
    }

    private static void put(byte[] h, int off, String s) {
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        System.arraycopy(b, 0, h, off, Math.min(b.length, h.length - off));
    }

    @Test
    void extractTarGzHandlesFilesDirsAndSymlinks(@TempDir Path tmp) throws Exception {
        byte[] archive = tgz(
                "python/|5|0755|", "",
                "python/bin/|5|0755|", "",
                "python/bin/python3.12|0|0755|", "#!/bin/sh\necho Python 3.12.16\n",
                "python/bin/python3|2|0777|", "python3.12",
                "python/lib/hello.txt|0|0644|", "hello",
                "README|0|0644|", "outside top dir should be ignored");
        Path file = tmp.resolve("py.tar.gz");
        Files.write(file, archive);
        Path dest = tmp.resolve("out");
        PythonRuntimeInstaller.extractTarGz(file, dest);

        assertEquals("hello", Files.readString(dest.resolve("lib/hello.txt")));
        assertTrue(Files.readString(dest.resolve("bin/python3.12")).contains("Python 3.12.16"));
        assertTrue(Files.isExecutable(dest.resolve("bin/python3.12")), "保留可执行位");
        assertNotNull(PythonRuntimeInstaller.basePython(dest));
        assertFalse(Files.exists(dest.resolve("README")), "顶层 python/ 之外的内容不落盘");
        Path link = dest.resolve("bin/python3");
        if (Files.isSymbolicLink(link)) {
            assertEquals("python3.12", Files.readSymbolicLink(link).toString());
            assertEquals("hello", Files.readString(dest.resolve("lib/hello.txt")));
        }
    }

    @Test
    void extractTarGzRejectsPathTraversalAndAbsolutePaths(@TempDir Path tmp) throws Exception {
        assertThrows(IOException.class, () -> PythonRuntimeInstaller.normalizeEntry("python/../../evil"));
        assertThrows(IOException.class, () -> PythonRuntimeInstaller.normalizeEntry("/etc/passwd"));
        assertNull(PythonRuntimeInstaller.normalizeEntry("other/file"));

        Path evilFile = tmp.resolve("evil.tar.gz");
        Files.write(evilFile, tgz("python/../evil.txt|0|0644|", "boom"));
        Path dest = tmp.resolve("out");
        assertThrows(IOException.class, () -> PythonRuntimeInstaller.extractTarGz(evilFile, dest));
        assertFalse(Files.exists(tmp.resolve("evil.txt")));
        assertFalse(Files.exists(dest.getParent().resolve("evil.txt")));
    }

    // ───────────────────────── 下载 ─────────────────────────

    private static String sha256(byte[] b) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));
    }

    @Test
    void downloadFollowsRedirectAndVerifiesSha256(@TempDir Path tmp) throws Exception {
        String goodSha = sha256("fake-python-archive-bytes".getBytes(StandardCharsets.UTF_8));
        Path dest = tmp.resolve("dl/archive.tar.gz");
        AtomicInteger reports = new AtomicInteger();
        PythonRuntimeInstaller.download(base() + "/redir", dest, goodSha, (got, total) -> reports.incrementAndGet());
        assertEquals("fake-python-archive-bytes", Files.readString(dest));
        assertTrue(reports.get() >= 1, "有下载进度回调");
        assertFalse(Files.exists(tmp.resolve("dl/archive.tar.gz.part")), "不留下半截文件");

        Path wrongDest = tmp.resolve("dl/wrong.tar.gz");
        IOException e = assertThrows(IOException.class,
                () -> PythonRuntimeInstaller.download(base() + "/ok", wrongDest, "0".repeat(64), (a, b) -> { }));
        assertTrue(e.getMessage().contains("sha256"), e.getMessage());
        assertFalse(Files.exists(wrongDest));
        assertFalse(Files.exists(tmp.resolve("dl/wrong.tar.gz.part")));

        IOException httpErr = assertThrows(IOException.class,
                () -> PythonRuntimeInstaller.download(base() + "/bad", wrongDest, goodSha, (a, b) -> { }));
        assertTrue(httpErr.getMessage().contains("HTTP 500"), httpErr.getMessage());
    }
}

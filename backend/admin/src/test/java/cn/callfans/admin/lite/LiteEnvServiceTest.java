package cn.callfans.admin.lite;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockHttpServletRequest;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LiteEnvServiceTest {
    @SuppressWarnings("unchecked")
    private static <T> ObjectProvider<T> provider(T v) {
        ObjectProvider<T> p = mock(ObjectProvider.class);
        when(p.getIfAvailable()).thenReturn(v);
        return p;
    }

    private LiteEnvService svc(Path home, String adbPath, String problem) {
        LiteAdbDeviceService a = mock(LiteAdbDeviceService.class);
        when(a.locateAdb()).thenReturn(adbPath);
        LiteScriptRunner r = mock(LiteScriptRunner.class);
        when(r.problem()).thenReturn(problem);
        when(r.canInstallRuntime()).thenReturn(true);
        // 4723 之外的端口，避免本机恰好有 Appium 在跑
        return new LiteEnvService(provider(a), provider(r), home.toString(), "http://127.0.0.1:1/wd/hub");
    }

    @Test
    void nothingInstalledReportsMissingAndGuides(@TempDir Path home) {
        var items = svc(home, null, "Python 运行环境没有安装").check();
        var adb = items.stream().filter(i -> i.key().equals("adb")).findFirst().orElseThrow();
        assertFalse(adb.installed());
        assertTrue(adb.canInstall(), "adb 可一键下载");
        assertTrue(adb.required());
        var appium = items.stream().filter(i -> i.key().equals("appium")).findFirst().orElseThrow();
        assertFalse(appium.installed());
        assertTrue(appium.required());
        assertFalse(appium.guide().isBlank());
        var py = items.stream().filter(i -> i.key().equals("python")).findFirst().orElseThrow();
        assertFalse(py.installed());
        assertTrue(py.detail().contains("Python"));
        assertTrue(py.canInstall(), "Python 脚本环境可一键安装");
        assertTrue(py.guide().contains("国内镜像"));
        assertTrue(items.stream().allMatch(i -> i.url().startsWith("https://")));
    }

    @Test
    void installedWhenPresent(@TempDir Path home) throws Exception {
        Path bin = home.resolve("runtime/appium/node_modules/.bin/appium");
        Files.createDirectories(bin.getParent());
        Files.writeString(bin, "#!/bin/sh\n");
        bin.toFile().setExecutable(true);
        Files.createDirectories(home.resolve("runtime/appium/node_modules/appium"));
        Files.writeString(home.resolve("runtime/appium/node_modules/appium/package.json"), "{\"name\":\"appium\",\"version\":\"3.9.1\",\"bin\":{\"appium\":\"index.js\"}}");
        Files.writeString(home.resolve("runtime/appium/node_modules/appium/index.js"), "console.log('appium');\n");
        Path driver = home.resolve("runtime/appium/home/node_modules/appium-uiautomator2-driver/package.json");
        Files.createDirectories(driver.getParent());
        Files.writeString(driver, "{\"name\":\"appium-uiautomator2-driver\",\"version\":\"8.7.3\"}");
        Path plugin = home.resolve("runtime/appium/home/node_modules/@appium/images-plugin/package.json");
        Files.createDirectories(plugin.getParent());
        Files.writeString(plugin, "{\"name\":\"@appium/images-plugin\",\"version\":\"5.0.2\"}");
        Path node = home.resolve("runtime/node/bin/node");
        Files.createDirectories(node.getParent());
        Files.writeString(node, "#!/bin/sh\n");
        node.toFile().setExecutable(true);
        Path fakeAdb = home.resolve("adb");
        Files.writeString(fakeAdb, "#!/bin/sh\necho 'Android Debug Bridge version 1.0.41'\n");
        fakeAdb.toFile().setExecutable(true);
        var items = svc(home, fakeAdb.toString(), "").check();
        var adb = items.stream().filter(i -> i.key().equals("adb")).findFirst().orElseThrow();
        assertTrue(adb.installed());
        assertEquals("1.0.41", adb.version().replace("Android Debug Bridge version ", "").split("\\s")[0]);
        assertFalse(adb.canInstall());
        var appium = items.stream().filter(i -> i.key().equals("appium")).findFirst().orElseThrow();
        assertTrue(appium.installed());
        assertEquals("3.9.1", appium.version());
        assertTrue(items.stream().filter(i -> i.key().equals("python")).findFirst().orElseThrow().installed());
    }

    @Test
    void reportsAppiumNotInstalledWhenDriverMissing(@TempDir Path home) throws Exception {
        Path pkg = home.resolve("runtime/appium/node_modules/appium");
        Files.createDirectories(pkg);
        Files.writeString(pkg.resolve("package.json"), "{\"name\":\"appium\",\"version\":\"3.9.1\",\"bin\":{\"appium\":\"index.js\"}}");
        Files.writeString(pkg.resolve("index.js"), "console.log('appium');\n");
        Path node = home.resolve("runtime/node/bin/node");
        Files.createDirectories(node.getParent());
        Files.writeString(node, "#!/bin/sh\n");
        node.toFile().setExecutable(true);
        var appium = svc(home, null, "").check().stream().filter(i -> i.key().equals("appium")).findFirst().orElseThrow();
        assertFalse(appium.installed(), "缺少 UiAutomator2 驱动不能算 Appium 已就绪");
        assertTrue(appium.detail().contains("UiAutomator2"));
        assertTrue(appium.canInstall());
    }

    @Test
    void onlyAdbAppiumAndPythonCanBeInstalledAndControllerIsLoopbackOnly(@TempDir Path home) {
        var s = svc(home, null, "");
        assertThrows(IllegalArgumentException.class, () -> s.install("rm"));
        // python 只接受已知下载源（不合法时同步报错，不启动后台任务）
        assertThrows(IllegalArgumentException.class, () -> s.install("python", "bogus"));
        var ctl = new LiteEnvController(s);
        MockHttpServletRequest remote = new MockHttpServletRequest();
        remote.setRemoteAddr("10.0.0.5");
        assertEquals(403, ctl.check(remote).getStatusCode().value());
        assertEquals(403, ctl.install("adb", null, remote).getStatusCode().value());
        MockHttpServletRequest local = new MockHttpServletRequest();
        local.setRemoteAddr("127.0.0.1");
        assertEquals(400, ctl.install("../x", null, local).getStatusCode().value());
        assertEquals(400, ctl.install("python", "bogus", local).getStatusCode().value());
        assertEquals(200, ctl.check(local).getStatusCode().value());
    }
}

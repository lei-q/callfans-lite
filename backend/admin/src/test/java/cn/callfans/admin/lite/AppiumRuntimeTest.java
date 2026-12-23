package cn.callfans.admin.lite;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AppiumRuntimeTest {
    @Test
    void resolvesNodeAndPackageBinEntryInsteadOfUnixShellShim(@TempDir Path home) throws Exception {
        Path node = home.resolve("runtime/node/bin/node");
        Files.createDirectories(node.getParent());
        Files.writeString(node, "#!/bin/sh\n", StandardCharsets.UTF_8);
        Path pkg = home.resolve("runtime/appium/node_modules/appium");
        Files.createDirectories(pkg);
        Files.writeString(pkg.resolve("package.json"), "{\"name\":\"appium\",\"version\":\"2.0.0\",\"bin\":{\"appium\":\"index.js\"}}", StandardCharsets.UTF_8);
        Files.writeString(pkg.resolve("index.js"), "console.log('appium')\n", StandardCharsets.UTF_8);
        // Windows 上 npm 的 .bin/appium 是 shell 脚本，这里放一个同名文件确保不会优先选它
        Path binDir = home.resolve("runtime/appium/node_modules/.bin");
        Files.createDirectories(binDir);
        Files.writeString(binDir.resolve("appium"), "#!/bin/sh\n", StandardCharsets.UTF_8);

        assertTrue(AppiumRuntime.installed(home));
        List<String> cmd = AppiumRuntime.commandWith(home, "--address", "127.0.0.1", "--port", "4723", "--base-path", "/wd/hub");
        assertNotNull(cmd);
        assertEquals(node.toString(), cmd.get(0));
        assertEquals(pkg.resolve("index.js").toString(), cmd.get(1));
        assertTrue(cmd.contains("--port"));
        assertFalse(cmd.get(1).contains(".bin"), "不能再用 .bin/appium 包装脚本启动");
    }

    @Test
    void supportsStringBinAndFallsBackToCommonEntry(@TempDir Path home) throws Exception {
        Path node = home.resolve("runtime/node/node.exe");
        Files.createDirectories(node.getParent());
        Files.writeString(node, "", StandardCharsets.UTF_8);
        Path pkg = home.resolve("runtime/appium/node_modules/appium");
        Files.createDirectories(pkg.resolve("build/lib"));
        Files.writeString(pkg.resolve("build/lib/main.js"), "// entry\n", StandardCharsets.UTF_8);
        Files.writeString(pkg.resolve("package.json"), "{\"name\":\"appium\",\"version\":\"2.0.0\",\"bin\":\"build/lib/main.js\"}", StandardCharsets.UTF_8);
        assertEquals(pkg.resolve("build/lib/main.js"), AppiumRuntime.entry(home));
        assertEquals(node.toString(), AppiumRuntime.command(home).get(0));
    }

    @Test
    void missingPackageReturnsNullCommand(@TempDir Path home) {
        assertFalse(AppiumRuntime.installed(home));
        assertNull(AppiumRuntime.command(home));
        assertNull(AppiumRuntime.entry(home));
    }

    @Test
    void detectsUiautomator2DriverUnderAppiumHome(@TempDir Path home) throws Exception {
        assertFalse(AppiumRuntime.driverInstalled(home));
        Path driver = AppiumRuntime.appiumHome(home).resolve("node_modules/appium-uiautomator2-driver/package.json");
        Files.createDirectories(driver.getParent());
        Files.writeString(driver, "{\"name\":\"appium-uiautomator2-driver\"}", StandardCharsets.UTF_8);
        assertTrue(AppiumRuntime.driverInstalled(home));
        assertTrue(AppiumRuntime.driverCompatible(home), "无版本信息时按兼容处理");
    }

    @Test
    void checksDriverCompatibilityWithAppiumMajor(@TempDir Path home) throws Exception {
        Path appium = AppiumRuntime.appiumDir(home).resolve("node_modules/appium");
        Path driver = AppiumRuntime.driverDir(home);
        Files.createDirectories(appium);
        Files.createDirectories(driver);
        Files.writeString(driver.resolve("package.json"), "{\"name\":\"appium-uiautomator2-driver\",\"version\":\"8.7.0\"}", StandardCharsets.UTF_8);
        Files.writeString(appium.resolve("package.json"), "{\"name\":\"appium\",\"version\":\"2.19.0\"}", StandardCharsets.UTF_8);
        assertFalse(AppiumRuntime.driverCompatible(home), "Appium 2 不能配需要 Appium 3 的驱动 8.x");
        Files.writeString(appium.resolve("package.json"), "{\"name\":\"appium\",\"version\":\"3.8.0\"}", StandardCharsets.UTF_8);
        assertTrue(AppiumRuntime.driverCompatible(home));
        Files.writeString(driver.resolve("package.json"), "{\"name\":\"appium-uiautomator2-driver\",\"version\":\"4.2.9\"}", StandardCharsets.UTF_8);
        assertTrue(AppiumRuntime.driverCompatible(home), "4.2.9 同时兼容 Appium 2/3");
    }
}

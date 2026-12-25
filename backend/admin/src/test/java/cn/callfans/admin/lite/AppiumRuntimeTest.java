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
        assertFalse(AppiumRuntime.driverCompatible(home), "读不到版本时不能当作固定版本已就绪");
    }

    @Test
    void requiresPinnedUiautomator2DriverVersion(@TempDir Path home) throws Exception {
        Path driver = AppiumRuntime.driverDir(home);
        Files.createDirectories(driver);
        Files.writeString(driver.resolve("package.json"), "{\"name\":\"appium-uiautomator2-driver\",\"version\":\"8.7.0\"}", StandardCharsets.UTF_8);
        assertFalse(AppiumRuntime.driverCompatible(home), "旧版 8.7.0 需要升级到 8.7.3");
        Files.writeString(driver.resolve("package.json"), "{\"name\":\"appium-uiautomator2-driver\",\"version\":\"10.12.0\"}", StandardCharsets.UTF_8);
        assertFalse(AppiumRuntime.driverCompatible(home), "Appium 4 的驱动 10.x 不能配 Appium 3");
        Files.writeString(driver.resolve("package.json"), "{\"name\":\"appium-uiautomator2-driver\",\"version\":\"8.7.3\"}", StandardCharsets.UTF_8);
        assertTrue(AppiumRuntime.driverCompatible(home));
    }

    @Test
    void checksAppiumAndImagesPluginCompatibility(@TempDir Path home) throws Exception {
        Path appium = AppiumRuntime.appiumDir(home).resolve("node_modules/appium");
        Files.createDirectories(appium);
        Files.writeString(appium.resolve("package.json"), "{\"name\":\"appium\",\"version\":\"2.19.0\"}", StandardCharsets.UTF_8);
        assertFalse(AppiumRuntime.appiumCompatible(home));
        Files.writeString(appium.resolve("package.json"), "{\"name\":\"appium\",\"version\":\"3.8.0\"}", StandardCharsets.UTF_8);
        assertFalse(AppiumRuntime.appiumCompatible(home), "旧版 3.8.0 需要升级到 3.9.1");
        Files.writeString(appium.resolve("package.json"), "{\"name\":\"appium\",\"version\":\"4.1.0\"}", StandardCharsets.UTF_8);
        assertFalse(AppiumRuntime.appiumCompatible(home), "Appium 4 与 autoui 使用的 Appium 3 不匹配");
        Files.writeString(appium.resolve("package.json"), "{\"name\":\"appium\",\"version\":\"3.9.1\"}", StandardCharsets.UTF_8);
        assertTrue(AppiumRuntime.appiumCompatible(home));
        assertFalse(AppiumRuntime.imagesPluginCompatible(home), "未安装 images 插件");
        Path plugin = AppiumRuntime.imagesPluginDir(home);
        Files.createDirectories(plugin);
        Files.writeString(plugin.resolve("package.json"), "{\"name\":\"@appium/images-plugin\",\"version\":\"4.2.8\"}", StandardCharsets.UTF_8);
        assertFalse(AppiumRuntime.imagesPluginCompatible(home), "旧版 images 插件需要升级到 5.0.2");
        Files.writeString(plugin.resolve("package.json"), "{\"name\":\"@appium/images-plugin\",\"version\":\"6.1.0\"}", StandardCharsets.UTF_8);
        assertFalse(AppiumRuntime.imagesPluginCompatible(home), "Appium 4 的 images 插件 6.x 不能配 Appium 3");
        Files.writeString(plugin.resolve("package.json"), "{\"name\":\"@appium/images-plugin\",\"version\":\"5.0.2\"}", StandardCharsets.UTF_8);
        assertTrue(AppiumRuntime.imagesPluginCompatible(home));
    }
}

package cn.callfans.admin.lite;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** 脚本定位：安装包里按「脚本 id = 文件名」查找，带不带连字符都认 */
class LiteScriptRunnerTest {
    private static final String ID = "02e2ace0cebf11f18f2a0000054c5638";

    private LiteScriptRunner runner(Path home) {
        // 没有 DataSource 的 JdbcTemplate：查库会抛异常并被 resolveScript 吞掉，正好只验证随包文件分支
        return new LiteScriptRunner(new JdbcTemplate(), null, home.toString(), "",
                "python3", "http://127.0.0.1:4723/wd/hub", 1, 1, 13200,
                "http://127.0.0.1:13200/rpa-local", "127.0.0.1", "6379", "");
    }

    @Test
    void resolvesBundledScriptByProcessId(@TempDir Path home) throws Exception {
        Path dir = home.resolve("runtime/scripts/by-id");
        Files.createDirectories(dir);
        Path script = dir.resolve(ID + ".py");
        Files.writeString(script, "print('ok')\n");

        assertEquals(script.toAbsolutePath().normalize(), runner(home).resolveScript(ID));
        assertEquals(script.toAbsolutePath().normalize(), runner(home).resolveScript("02e2ace0-cebf-11f1-8f2a-0000054c5638"));
    }

    @Test
    void returnsNullWhenScriptMissing(@TempDir Path home) {
        assertNull(runner(home).resolveScript("ffffffffffffffffffffffffffffffff"));
    }

    @Test
    void problemReportsSmaAutouiVersionMismatch(@TempDir Path home) throws Exception {
        Path py = home.resolve("runtime/py/bin/python");
        Files.createDirectories(py.getParent());
        Files.writeString(py, "#!/bin/sh\n");
        Path info = home.resolve("runtime/py/lib/python3.12/site-packages/sma_autoui-1.3.2.dist-info");
        Files.createDirectories(info);
        Files.writeString(info.resolve("METADATA"), "Name: sma-autoui\nVersion: 1.3.2\n");
        String why = runner(home).problem();
        assertTrue(why.contains("1.3.2") && why.contains("1.5.0"), why);
        Files.writeString(info.resolve("METADATA"), "Name: sma-autoui\nVersion: 1.5.0\n");
        // 内置 wheel 带 OCR 隔离修复时，缺少 ocr_worker.py 才提示重新安装（本地旧 wheel 不强制）
        if (PythonRuntimeInstaller.bundledWheelHasOcrIsolation(PythonRuntimeInstaller.target())) {
            assertTrue(runner(home).problem().contains("OCR"), runner(home).problem());
        }
        Path lo = home.resolve("runtime/py/lib/python3.12/site-packages/sma_autoui/vision");
        Files.createDirectories(lo);
        Files.writeString(lo.resolve("ocr_worker.py"), "# worker\n");
        assertEquals("", runner(home).problem());
    }

    @Test
    void autoInstallsMissingUiautomator2Driver(@TempDir Path home) throws Exception {
        Path node = home.resolve("runtime/node/bin/node");
        Files.createDirectories(node.getParent());
        Files.writeString(node, "#!/bin/sh\necho \"$@\"\nmkdir -p \"$APPIUM_HOME/node_modules/appium-uiautomator2-driver\"\nprintf '{\"name\":\"appium-uiautomator2-driver\",\"version\":\"8.7.3\"}' > \"$APPIUM_HOME/node_modules/appium-uiautomator2-driver/package.json\"\nexit 0\n");
        node.toFile().setExecutable(true);
        Path pkg = home.resolve("runtime/appium/node_modules/appium");
        Files.createDirectories(pkg);
        Files.writeString(pkg.resolve("package.json"), "{\"name\":\"appium\",\"version\":\"3.9.1\",\"bin\":{\"appium\":\"index.js\"}}");
        Files.writeString(pkg.resolve("index.js"), "console.log('appium');\n");

        LiteScriptRunner r = runner(home);
        assertFalse(AppiumRuntime.driverInstalled(home));
        assertNull(r.ensureAppiumDriver());
        assertTrue(AppiumRuntime.driverInstalled(home), "应自动安装到 runtime/appium/home 下");
        assertTrue(Files.readString(home.resolve("logs/appium.log")).contains("driver install uiautomator2@8.7.3"));
    }

    @Test
    void replacesIncompatibleDriverByUninstallingFirst(@TempDir Path home) throws Exception {
        Path node = home.resolve("runtime/node/bin/node");
        Files.createDirectories(node.getParent());
        Files.writeString(node, "#!/bin/sh\necho \"$@\"\ncase \"$*\" in\n  *uninstall*) rm -rf \"$APPIUM_HOME/node_modules/appium-uiautomator2-driver\" ;;\n  *install*) mkdir -p \"$APPIUM_HOME/node_modules/appium-uiautomator2-driver\" && printf '{\"name\":\"appium-uiautomator2-driver\",\"version\":\"8.7.3\"}' > \"$APPIUM_HOME/node_modules/appium-uiautomator2-driver/package.json\" ;;\nesac\nexit 0\n");
        node.toFile().setExecutable(true);
        Path pkg = home.resolve("runtime/appium/node_modules/appium");
        Files.createDirectories(pkg);
        Files.writeString(pkg.resolve("package.json"), "{\"name\":\"appium\",\"version\":\"3.9.1\",\"bin\":{\"appium\":\"index.js\"}}");
        Files.writeString(pkg.resolve("index.js"), "console.log('appium');\n");
        Path driver = AppiumRuntime.driverDir(home);
        Files.createDirectories(driver);
        Files.writeString(driver.resolve("package.json"), "{\"name\":\"appium-uiautomator2-driver\",\"version\":\"8.7.0\"}");
        assertFalse(AppiumRuntime.driverCompatible(home));

        LiteScriptRunner r = runner(home);
        assertNull(r.ensureAppiumDriver());
        assertTrue(AppiumRuntime.driverCompatible(home), "应先卸载不匹配的驱动再安装固定版本");
        String log = Files.readString(home.resolve("logs/appium.log"));
        assertTrue(log.contains("driver uninstall uiautomator2"));
        assertTrue(log.contains("driver install uiautomator2@8.7.3"));
    }
}
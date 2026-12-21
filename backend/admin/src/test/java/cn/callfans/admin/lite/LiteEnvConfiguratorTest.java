package cn.callfans.admin.lite;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class LiteEnvConfiguratorTest {
    @TempDir
    Path home;

    private void touch(Path p) throws Exception {
        Files.createDirectories(p.getParent());
        Files.writeString(p, "#!/bin/sh\n");
        p.toFile().setExecutable(true);
    }

    @Test
    void buildsAndPersistsRuntimeEnvironment() throws Exception {
        touch(home.resolve("runtime/adb/adb"));
        touch(home.resolve("runtime/appium/node_modules/.bin/appium"));
        touch(home.resolve("runtime/py/bin/python"));
        Files.createDirectories(home.resolve("runtime/bin"));

        var plan = LiteEnvConfigurator.configure(home, false, home);
        assertTrue(plan.pathDirs().contains(home.resolve("runtime/adb").toString()));
        assertTrue(plan.pathDirs().contains(home.resolve("runtime/appium/node_modules/.bin").toString()));
        assertTrue(plan.pathDirs().contains(home.resolve("runtime/py/bin").toString()));
        assertEquals(home.resolve("runtime/sdk").toString(), plan.vars().get("ANDROID_HOME"));
        assertEquals(plan.vars().get("ANDROID_HOME"), plan.vars().get("ANDROID_SDK_ROOT"));
        assertEquals(home.resolve("runtime/appium/home").toString(), plan.vars().get("APPIUM_HOME"));
        assertEquals(home.resolve("runtime/py").toString(), plan.vars().get("VIRTUAL_ENV"));
        assertTrue(Files.isRegularFile(home.resolve("runtime/env.json")));
        assertTrue(Files.isRegularFile(home.resolve("runtime/sdk/platform-tools/adb")), "已准备 ANDROID_HOME/platform-tools");
        String envSh = Files.readString(home.resolve("runtime/env.sh"));
        assertTrue(envSh.contains("ANDROID_HOME="));
        assertTrue(envSh.contains("APPIUM_HOME="));
        assertTrue(envSh.contains("PATH"));
        String profile = Files.readString(home.resolve(".zshrc"));
        assertTrue(profile.contains(LiteEnvConfigurator.MARK_BEGIN));
        assertTrue(profile.contains("env.sh"));

        // 重复配置不会重复追加配置块
        LiteEnvConfigurator.configure(home, false, home);
        String again = Files.readString(home.resolve(".zshrc"));
        assertEquals(1, again.split(java.util.regex.Pattern.quote(LiteEnvConfigurator.MARK_BEGIN), -1).length - 1);
    }

    @Test
    void omitsDirectoriesForComponentsNotInstalled() throws Exception {
        var plan = LiteEnvConfigurator.buildPlan(home);
        assertTrue(plan.empty());
    }
}

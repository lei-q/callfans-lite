package cn.callfans.admin.lite;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class LiteBundledAssetsTest {
    /** 随包脚本之一：文件名就是 rpa_process 的 id */
    private static final String SCRIPT_ID = "02e2ace0cebf11f18f2a0000054c5638";
    /** 补录的旧脚本（不在 CSV 导出里，仍被应用功能引用） */
    private static final String LEGACY_SCRIPT_ID = "62e56b3e735211f083020000054c5638";

    @Test
    void releasesLogosAndScripts_andDoesNotOverwriteLogosButUpdatesChangedScripts(@TempDir Path home) throws Exception {
        new LiteBundledAssets(home.toString()).run(null);
        Path logo = home.resolve("storage/social-media/1795419349709anm4e.png");     // LinkedIn
        assertTrue(Files.size(logo) > 1000, "图标应已释放");
        Path script = home.resolve("runtime/scripts/by-id/" + SCRIPT_ID + ".py");
        assertTrue(Files.size(script) > 1000, "脚本应已释放");
        assertTrue(Files.size(home.resolve("runtime/scripts/by-id/" + LEGACY_SCRIPT_ID + ".py")) > 1000, "补录脚本应已释放");
        assertTrue(Files.size(home.resolve("storage/social-media/fn-publish.png")) > 1000, "应用功能图标应已释放");

        Files.writeString(logo, "user");                // 图标已存在：不覆盖
        Files.writeString(script, "old");                // 脚本内容不同：随版本更新
        new LiteBundledAssets(home.toString()).run(null);
        assertEquals("user", Files.readString(logo));
        assertTrue(Files.size(script) > 1000);
    }

    @Test
    void removesLegacyScriptLibrary(@TempDir Path home) throws Exception {
        Path legacy = home.resolve("runtime/scripts/script/douyin");
        Files.createDirectories(legacy);
        Files.writeString(legacy.resolve("douyin_comment.py"), "old");
        new LiteBundledAssets(home.toString()).run(null);
        assertFalse(Files.exists(home.resolve("runtime/scripts/script")), "旧脚本库应被清理");
        assertTrue(Files.isRegularFile(home.resolve("runtime/scripts/by-id/" + SCRIPT_ID + ".py")));
    }

    @Test
    void blankHomeDoesNothing() {
        assertDoesNotThrow(() -> new LiteBundledAssets("").run(null));
    }
}
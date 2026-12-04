package cn.callfans.admin.lite;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class LiteBundledAssetsTest {
    @Test
    void releasesLogosAndScripts_andDoesNotOverwriteLogosButUpdatesChangedScripts(@TempDir Path home) throws Exception {
        new LiteBundledAssets(home.toString()).run(null);
        Path logo = home.resolve("storage/social-media/1795419349709anm4e.png");     // LinkedIn
        assertTrue(Files.size(logo) > 1000, "图标应已释放");
        Path script = home.resolve("runtime/scripts/script/douyin/douyin_comment.py");
        assertTrue(Files.size(script) > 1000, "脚本应已释放");

        Files.writeString(logo, "user");                // 图标已存在：不覆盖
        Files.writeString(script, "old");                // 脚本内容不同：随版本更新
        new LiteBundledAssets(home.toString()).run(null);
        assertEquals("user", Files.readString(logo));
        assertTrue(Files.size(script) > 1000);
    }

    @Test
    void blankHomeDoesNothing() {
        assertDoesNotThrow(() -> new LiteBundledAssets("").run(null));
    }
}

package cn.callfans.admin.lite;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 任务录屏设置：默认值、保存后重新加载、越界值收敛。
 */
class LiteRecordingSettingsTest {

    private LiteRecordingSettings settings(Path home) {
        return new LiteRecordingSettings(home.toString(), true, 7, 2_000_000, 180, 40);
    }

    @Test
    void defaultsWhenNoFile(@TempDir Path home) {
        LiteRecordingSettings s = settings(home);
        assertTrue(s.get().enabled);
        assertEquals(7, s.get().retentionDays);
        assertEquals(2_000_000, s.get().bitrate);
        assertEquals(180, s.get().segmentSeconds);
        assertEquals(40, s.get().maxParts);
    }

    @Test
    void saveAndReload(@TempDir Path home) throws Exception {
        LiteRecordingSettings s = settings(home);
        LiteRecordingSettings.Config c = new LiteRecordingSettings.Config();
        c.enabled = false;
        c.retentionDays = 30;
        c.bitrate = 4_000_000;
        c.segmentSeconds = 60;
        c.maxParts = 10;
        s.save(c);
        assertTrue(Files.isRegularFile(home.resolve("config/recording.json")));

        LiteRecordingSettings reloaded = settings(home);
        assertFalse(reloaded.get().enabled);
        assertEquals(30, reloaded.get().retentionDays);
        assertEquals(4_000_000, reloaded.get().bitrate);
        assertEquals(60, reloaded.get().segmentSeconds);
        assertEquals(10, reloaded.get().maxParts);
    }

    @Test
    void outOfRangeValuesAreClamped(@TempDir Path home) {
        LiteRecordingSettings s = settings(home);
        LiteRecordingSettings.Config c = new LiteRecordingSettings.Config();
        c.retentionDays = 0;
        c.bitrate = 1;
        c.segmentSeconds = 999;
        c.maxParts = 0;
        s.save(c);
        assertEquals(1, s.get().retentionDays);
        assertEquals(200_000, s.get().bitrate);
        assertEquals(180, s.get().segmentSeconds);
        assertEquals(1, s.get().maxParts);
    }

    @Test
    void corruptFileFallsBackToDefaults(@TempDir Path home) throws Exception {
        Files.createDirectories(home.resolve("config"));
        Files.writeString(home.resolve("config/recording.json"), "{not-json");
        LiteRecordingSettings s = settings(home);
        assertEquals(7, s.get().retentionDays);
        assertTrue(s.get().enabled);
    }
}

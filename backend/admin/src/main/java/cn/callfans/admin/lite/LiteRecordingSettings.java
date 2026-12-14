package cn.callfans.admin.lite;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * 任务录屏的可调设置（「高性能设置 · 任务录屏」页），保存到 {@code <home>/config/recording.json}，
 * 立即生效、不需要重启：{@link LiteTaskRecordingService} 在每次开始录制/清理时读这里。
 * <p>
 * 文件不存在或损坏时回落到 application-lite.yaml 里的默认值（enabled / retention-days / bitrate / segment-seconds / max-parts）。
 * 不是凭据，只做 0600 以外的普通权限保护（目录本身在用户 home 下）。
 */
@Component
public class LiteRecordingSettings {
    private static final Log log = LogFactory.getLog(LiteRecordingSettings.class);
    private static final ObjectMapper JSON = new ObjectMapper();

    /** 可调项；字段名与前端 JSON 一致。 */
    public static class Config {
        public boolean enabled = true;
        public int retentionDays = 7;
        public int bitrate = 2_000_000;
        public int segmentSeconds = 180;
        public int maxParts = 40;

        public Config copy() {
            Config c = new Config();
            c.enabled = enabled;
            c.retentionDays = retentionDays;
            c.bitrate = bitrate;
            c.segmentSeconds = segmentSeconds;
            c.maxParts = maxParts;
            return c;
        }
    }

    private final Path file;
    private volatile Config config;

    public LiteRecordingSettings(@Value("${callfans.home}") String home,
                                 @Value("${callfans.lite.recording.enabled:true}") boolean enabled,
                                 @Value("${callfans.lite.recording.retention-days:7}") int retentionDays,
                                 @Value("${callfans.lite.recording.bitrate:2000000}") int bitrate,
                                 @Value("${callfans.lite.recording.segment-seconds:180}") int segmentSeconds,
                                 @Value("${callfans.lite.recording.max-parts:40}") int maxParts) {
        this.file = Path.of(home, "config", "recording.json");
        Config def = new Config();
        def.enabled = enabled;
        def.retentionDays = retentionDays;
        def.bitrate = bitrate;
        def.segmentSeconds = segmentSeconds;
        def.maxParts = maxParts;
        this.config = normalize(def);
        load();
    }

    public Config get() { return config; }

    /** 校验并保存；非法值抛 IllegalArgumentException（给前端提示用）。 */
    public synchronized Config save(Config next) {
        Config c = normalize(next);
        try {
            Files.createDirectories(file.getParent());
            Path tmp = Files.createTempFile(file.getParent(), ".recording-", ".tmp");
            try {
                JSON.writerWithDefaultPrettyPrinter().writeValue(tmp.toFile(), c);
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } finally {
                Files.deleteIfExists(tmp);
            }
        } catch (IOException e) {
            throw new IllegalStateException("保存录屏设置失败：" + e.getMessage(), e);
        }
        config = c;
        return c.copy();
    }

    private void load() {
        if (!Files.isRegularFile(file)) return;
        try {
            Config c = JSON.readValue(file.toFile(), Config.class);
            if (c != null) config = normalize(c);
        } catch (Exception e) {
            log.warn("录屏设置文件无法解析，使用默认值：" + file + "（" + e.getMessage() + "）");
        }
    }

    private static Config normalize(Config in) {
        Config c = in == null ? new Config() : in;
        c.retentionDays = Math.min(365, Math.max(1, c.retentionDays));
        c.bitrate = Math.min(20_000_000, Math.max(200_000, c.bitrate));
        c.segmentSeconds = Math.min(180, Math.max(30, c.segmentSeconds));
        c.maxParts = Math.min(200, Math.max(1, c.maxParts));
        return c;
    }
}

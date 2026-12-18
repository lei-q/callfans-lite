package cn.callfans.admin.lite;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 设备剪贴板读写（「从设备复制出来」和「从外面粘贴进设备」）。
 * Android 10+ 不允许 adb shell 直接读写剪贴板，所以借用 scrcpy 的设备端服务（首次使用时下载并推送到设备的 /data/local/tmp，
 * 只开控制通道，不传视频/音频），通过 adb forward 连上它。会话复用，空闲 90 秒自动关闭（同时结束设备端进程）。
 * 设备上留下的只有 /data/local/tmp/scrcpy-server-v3.1.jar（约 90KB）。
 */
@Component
@ConditionalOnProperty(name = "callfans.lite.usb.enabled", havingValue = "true", matchIfMissing = true)
public class LiteClipboardService {
    private static final Log log = LogFactory.getLog(LiteClipboardService.class);
    private record Entry(ScrcpyControlSession session, ScrcpyLauncher.Server server) { }

    private final LiteDeviceScreenService screen;
    private final LiteAdbDeviceService adbService;
    private final String home;
    private final Map<String, Entry> sessions = new ConcurrentHashMap<>();
    private final Map<String, Object> locks = new ConcurrentHashMap<>();

    public LiteClipboardService(LiteDeviceScreenService screen, LiteAdbDeviceService adbService,
                                @Value("${callfans.home:${user.home}/.callfans}") String home) {
        this.screen = screen;
        this.adbService = adbService;
        this.home = home;
    }

    // ------------------------------------------------------------------ 对外接口

    /** 该设备当前是否有活跃的剪贴板会话（集群忙碌判定）。 */
    public boolean hasActiveSession(String serial) {
        if (serial == null) return false;
        for (String k : sessions.keySet()) if (k.startsWith(serial + "|")) return true;
        return false;
    }

    public String get(long deviceId) {
        LiteDeviceScreenService.Target t = screen.serialOf(deviceId);
        return withSession(t, s -> s.getClipboard(4000));
    }

    public void set(long deviceId, String text, boolean paste) {
        if (text == null) throw new IllegalArgumentException("缺少文本");
        LiteDeviceScreenService.Target t = screen.serialOf(deviceId);
        withSession(t, s -> { s.setClipboard(text, paste, 4000); return null; });
    }

    private interface Op<T> { T run(ScrcpyControlSession s) throws IOException; }

    /** 取（或新建）会话执行；会话坏了就关掉重建一次。 */
    private <T> T withSession(LiteDeviceScreenService.Target t, Op<T> op) {
        String key = t.serial() + "|" + t.dedicated();
        Object lock = locks.computeIfAbsent(key, k -> new Object());
        synchronized (lock) {
            for (int attempt = 0; attempt < 2; attempt++) {
                Entry e = sessions.get(key);
                try {
                    if (e == null || e.session().isClosed() || !e.server().isAlive()) {
                        if (e != null) closeEntry(key, e);
                        e = open(t);
                        sessions.put(key, e);
                    }
                    return op.run(e.session());
                } catch (IOException | RuntimeException ex) {
                    Entry cur = sessions.get(key);
                    if (cur != null) closeEntry(key, cur);
                    if (ex instanceof IllegalArgumentException iae) throw iae;
                    if (attempt == 1) throw new LiteDeviceScreenService.DeviceUnavailable("剪贴板服务不可用：" + ex.getMessage());
                    log.info("设备 " + t.serial() + " 的剪贴板会话失败，重建一次：" + ex.getMessage());
                }
            }
            throw new LiteDeviceScreenService.DeviceUnavailable("剪贴板服务不可用");
        }
    }

    // ------------------------------------------------------------------ 建立会话

    private Entry open(LiteDeviceScreenService.Target t) throws IOException {
        ScrcpyLauncher.Server srv = ScrcpyLauncher.start(adbService, t, home, "video=false audio=false control=true", 1);
        log.info("剪贴板会话已建立：" + t.serial());
        return new Entry(new ScrcpyControlSession(srv.sockets.get(0)), srv);
    }

    private void closeEntry(String key, Entry e) {
        sessions.remove(key, e);
        e.session().close();
        e.server().close();
    }

    @Scheduled(fixedDelay = 30_000, initialDelay = 30_000)
    void reapIdle() {
        for (Map.Entry<String, Entry> me : new ArrayList<>(sessions.entrySet())) {
            if (me.getValue().session().isClosed() || me.getValue().session().idleMillis() > 90_000) {
                log.info("关闭空闲的剪贴板会话：" + me.getValue().server().serial);
                closeEntry(me.getKey(), me.getValue());
            }
        }
    }

    @jakarta.annotation.PreDestroy
    void closeAll() {
        for (Map.Entry<String, Entry> me : new ArrayList<>(sessions.entrySet())) closeEntry(me.getKey(), me.getValue());
    }
}

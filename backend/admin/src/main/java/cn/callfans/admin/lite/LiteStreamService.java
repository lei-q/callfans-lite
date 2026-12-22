package cn.callfans.admin.lite;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.BinaryMessage;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.*;

/**
 * 实时投屏：设备端 scrcpy 服务编码 H.264，经 adb forward 到本机，再由这里通过 WebSocket 转给浏览器（WebCodecs 解码）；
 * 触摸/按键反向走 scrcpy 的控制通道直接注入，没有额外进程，延迟只有几十毫秒。
 * <ul>
 *   <li>每台设备每个画质档位只开一路视频，多个窗口共享；最后一个窗口关闭 5 秒后停止设备端服务；</li>
 *   <li>同时开着的实时流数量有上限（{@code callfans.lite.stream.max}，默认 8），每一路都占设备的编码器和这台电脑的带宽；</li>
 *   <li>慢的观看者（发送缓冲积压）会被丢帧直到下一个关键帧，不会拖慢其他观看者；</li>
 *   <li>WebSocket 用一次性票据鉴权（票据 30 秒有效、只能用一次），不把登录令牌放进 URL。</li>
 * </ul>
 */
@Component
@ConditionalOnProperty(name = "callfans.lite.usb.enabled", havingValue = "true", matchIfMissing = true)
public class LiteStreamService {
    private static final Log log = LogFactory.getLog(LiteStreamService.class);
    private static final SecureRandom RND = new SecureRandom();
    private static final int SLOW_VIEWER_BYTES = 1_000_000;

    private final LiteDeviceScreenService screen;
    private final LiteAdbDeviceService adbService;
    private final String home;
    private final int maxStreams;
    private final Map<String, Session> sessions = new ConcurrentHashMap<>();
    private final Map<String, Object> openLocks = new ConcurrentHashMap<>();
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(r -> { Thread t = new Thread(r, "lite-stream-timer"); t.setDaemon(true); return t; });

    // ------------------------------------------------------------------ 票据

    private record Ticket(long deviceId, int size, int fps, long expiresAt) { }
    private final Map<String, Ticket> tickets = new ConcurrentHashMap<>();

    public LiteStreamService(LiteDeviceScreenService screen, LiteAdbDeviceService adbService,
                             @Value("${callfans.home:${user.home}/.callfans}") String home,
                             @Value("${callfans.lite.stream.max:8}") int maxStreams) {
        this.screen = screen;
        this.adbService = adbService;
        this.home = home;
        this.maxStreams = maxStreams;
    }

    /** 该设备序列号当前是否有活跃的实时投屏会话（集群忙碌判定）。 */
    public boolean hasActiveStream(String serial) {
        if (serial == null) return false;
        for (Session s : sessions.values()) {
            if (!s.closed && s.key.startsWith(serial + "|")) return true;
        }
        return false;
    }

    /** 签发一次性票据（调用方已通过登录鉴权）。同时校验设备存在且可用，让错误尽早返回给前端。 */
    public String issueTicket(long deviceId, int size, int fps) {
        screen.serialOf(deviceId);
        tickets.values().removeIf(t -> t.expiresAt() < System.currentTimeMillis());
        byte[] b = new byte[24];
        RND.nextBytes(b);
        String id = Base64.getUrlEncoder().withoutPadding().encodeToString(b);
        tickets.put(id, new Ticket(deviceId, LiteStreamProtocol.snapSize(size), LiteStreamProtocol.snapFps(fps), System.currentTimeMillis() + 30_000));
        return id;
    }

    /** 握手时消费票据；无效、过期、已用过、设备不匹配都返回 null。 */
    public int[] consumeTicket(String id, long deviceId) {
        if (id == null) return null;
        Ticket t = tickets.remove(id);
        if (t == null || t.expiresAt() < System.currentTimeMillis() || t.deviceId() != deviceId) return null;
        return new int[]{t.size(), t.fps()};
    }

    // ------------------------------------------------------------------ 观看者

    static final class Viewer {
        final ConcurrentWebSocketSessionDecorator ws;
        volatile boolean needKey = true;
        Viewer(WebSocketSession s) { this.ws = new ConcurrentWebSocketSessionDecorator(s, 5000, 4 * 1024 * 1024); }
    }

    private final class Session {
        final String key;
        final ScrcpyLauncher.Server srv;
        final DataInputStream video;
        final OutputStream control;
        final int width0, height0;
        volatile int width, height;
        volatile byte[] configWire;
        final List<Viewer> viewers = new CopyOnWriteArrayList<>();
        volatile ScheduledFuture<?> closeTask;
        volatile boolean closed;

        Session(String key, ScrcpyLauncher.Server srv, int w, int h) throws IOException {
            this.key = key;
            this.srv = srv;
            this.video = new DataInputStream(new java.io.BufferedInputStream(srv.sockets.get(0).getInputStream(), 1 << 16));
            this.control = srv.sockets.get(1).getOutputStream();
            this.width0 = this.width = w;
            this.height0 = this.height = h;
        }

        void readLoop() {
            try {
                while (!closed) {
                    long ptsFlags = video.readLong();
                    int size = video.readInt();
                    if (size < 0 || size > 8 * 1024 * 1024) throw new IOException("视频包长度异常：" + size);
                    byte[] payload = new byte[size];
                    video.readFully(payload);
                    byte[] wire = LiteStreamProtocol.toWire(ptsFlags, payload);
                    int type = LiteStreamProtocol.wireType(wire);
                    if (type == 0) { configWire = wire; updateSize(payload); }
                    broadcast(wire, type);
                }
            } catch (IOException e) {
                if (!closed) log.info("视频流结束（" + srv.serial + "）：" + e.getMessage());
            } finally {
                shutdown("视频流已结束");
            }
        }

        /** 配置包里是 Annex-B 的 SPS/PPS；设备旋转后分辨率会变，从 SPS 里解出新的宽高。 */
        void updateSize(byte[] cfg) {
            int[] wh = H264Sps.parseSize(cfg);
            if (wh != null) { width = wh[0]; height = wh[1]; }
        }

        void broadcast(byte[] wire, int type) {
            BinaryMessage msg = new BinaryMessage(wire);
            for (Viewer v : viewers) {
                if (!v.ws.isOpen()) continue;
                if (type == 2 && v.needKey) continue;
                if (type == 2 && v.ws.getBufferSize() > SLOW_VIEWER_BYTES) { v.needKey = true; requestKeyFrame(); continue; }
                if (type == 1) v.needKey = false;
                try { v.ws.sendMessage(msg); } catch (Exception e) { removeViewer(v, null); }
            }
        }

        synchronized void sendControl(byte[] m) throws IOException { control.write(m); control.flush(); }

        void requestKeyFrame() { try { sendControl(new byte[]{17}); } catch (IOException ignored) { } }

        void shutdown(String reason) {
            if (closed) return;
            closed = true;
            sessions.remove(key, this);
            for (Viewer v : viewers) { try { v.ws.close(new CloseStatus(4003, reason)); } catch (Exception ignored) { } }
            viewers.clear();
            srv.close();
            log.info("实时投屏已停止：" + srv.serial + "（" + reason + "）");
        }
    }

    // ------------------------------------------------------------------ WebSocket 入口

    /** 新连接：必要时启动设备端服务，发送元信息和配置包，并请求关键帧。耗时操作，调用方应在握手完成后的线程里执行。 */
    public void attach(long deviceId, int size, int fps, WebSocketSession wsSession) throws IOException {
        boolean baseline = Boolean.TRUE.equals(wsSession.getAttributes().get("baseline"));   // 手机观看：软解码器只认 baseline
        LiteDeviceScreenService.Target t = screen.serialOf(deviceId);
        String key = t.serial() + "|" + t.dedicated() + "|" + size + "|" + fps + (baseline ? "|b" : "");
        Session s = open(key, t, size, fps, baseline);
        Viewer v = new Viewer(wsSession);
        wsSession.getAttributes().put("viewer", v);
        wsSession.getAttributes().put("session", s);
        ScheduledFuture<?> ct = s.closeTask;
        if (ct != null) ct.cancel(false);
        s.viewers.add(v);
        v.ws.sendMessage(new TextMessage("{\"type\":\"meta\",\"codec\":\"h264\",\"width\":" + s.width + ",\"height\":" + s.height + "}"));
        byte[] cfg = s.configWire;
        if (cfg != null) v.ws.sendMessage(new BinaryMessage(cfg));
        s.requestKeyFrame();
    }

    private Session open(String key, LiteDeviceScreenService.Target t, int size, int fps, boolean baseline) throws IOException {
        Session cur = sessions.get(key);
        if (cur != null && !cur.closed && cur.srv.isAlive()) return cur;
        Object lock = openLocks.computeIfAbsent(key, k -> new Object());
        synchronized (lock) {
            cur = sessions.get(key);
            if (cur != null && !cur.closed && cur.srv.isAlive()) return cur;
            if (sessions.size() >= maxStreams) throw new IOException("实时投屏数量已达上限（" + maxStreams + " 路），请先关闭一些窗口，或切换到截图模式");
            String opts = "video=true audio=false control=true video_codec=h264 max_size=" + size + " max_fps=" + fps
                    + " video_bit_rate=" + LiteStreamProtocol.bitrate(size, fps) + " send_frame_meta=true send_codec_meta=true"
                    + (baseline ? " video_codec_options=profile:int=1" : "");
            ScrcpyLauncher.Server srv = ScrcpyLauncher.start(adbService, t, home, opts, 2);
            Session s = null;
            try {
                DataInputStream head = new DataInputStream(srv.sockets.get(0).getInputStream());
                srv.sockets.get(0).setSoTimeout(8000);
                int codec = head.readInt();
                int w = head.readInt(), h = head.readInt();
                srv.sockets.get(0).setSoTimeout(0);
                if (codec != 0x68323634) throw new IOException("设备返回了不支持的编码：0x" + Integer.toHexString(codec));
                s = new Session(key, srv, w, h);
            } catch (IOException | RuntimeException e) {
                srv.close();
                throw e instanceof IOException io ? io : new IOException(e);
            }
            sessions.put(key, s);
            Session started = s;
            Thread th = new Thread(started::readLoop, "lite-stream-" + t.serial());
            th.setDaemon(true);
            th.start();
            log.info("实时投屏已启动：" + t.serial() + "（" + started.width + "x" + started.height + "，max_size=" + size + "，" + fps + "fps）");
            return started;
        }
    }

    /** 当前实时投屏会话统计（AI 诊断/恢复用）。 */
    public Map<String, Object> stats() {
        List<Map<String, Object>> list = new ArrayList<>();
        for (Session s : sessions.values()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("serial", s.srv.serial);
            m.put("key", s.key);
            m.put("width", s.width);
            m.put("height", s.height);
            m.put("viewers", s.viewers.size());
            m.put("closed", s.closed);
            m.put("serverAlive", s.srv.isAlive());
            m.put("dedicated", s.srv.dedicated);
            list.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("maxStreams", maxStreams);
        out.put("activeSessions", list.size());
        out.put("sessions", list);
        out.put("pendingTickets", (int) tickets.values().stream().filter(t -> t.expiresAt() >= System.currentTimeMillis()).count());
        return out;
    }

    /**
     * 重置投屏会话：关闭匹配设备（serial 为空则关闭全部）的实时流、设备端 scrcpy 服务并清理 adb forward，
     * 下次打开投屏时会重新启动设备端服务。返回关闭的会话数量。
     */
    public int resetSessions(String serial) {
        int closed = 0;
        boolean all = serial == null || serial.isBlank();
        for (Session s : new ArrayList<>(sessions.values())) {
            if (all || serial.equals(s.srv.serial)) {
                s.shutdown("AI 恢复投屏：重置实时投屏会话");
                closed++;
            }
        }
        return closed;
    }

    /** 浏览器发来的操作。非法操作只丢弃，不断开连接。 */
    public void onClientMessage(WebSocketSession wsSession, byte[] data) {
        Session s = (Session) wsSession.getAttributes().get("session");
        if (s == null || s.closed) return;
        // 只读的观看者（生成二维码时没勾选「允许操作」）：只允许「请求关键帧」，其余操作一律丢弃
        if (Boolean.TRUE.equals(wsSession.getAttributes().get("readonly")) && !(data.length == 1 && data[0] == 4)) return;
        try {
            s.sendControl(LiteStreamProtocol.toControlMessage(data, s.width, s.height));
        } catch (IllegalArgumentException e) {
            log.debug("忽略非法操作：" + e.getMessage());
        } catch (IOException e) {
            s.shutdown("控制通道已断开");
        }
    }

    public void detach(WebSocketSession wsSession) {
        Viewer v = (Viewer) wsSession.getAttributes().get("viewer");
        Session s = (Session) wsSession.getAttributes().get("session");
        if (v != null && s != null) removeViewer(v, s);
    }

    private void removeViewer(Viewer v, Session known) {
        for (Session s : sessions.values()) {
            if (known != null && s != known) continue;
            if (s.viewers.remove(v) && s.viewers.isEmpty()) {
                s.closeTask = timer.schedule(() -> { if (s.viewers.isEmpty()) s.shutdown("没有观看者了"); }, 5, TimeUnit.SECONDS);
            }
        }
    }

    @jakarta.annotation.PreDestroy
    void closeAll() {
        for (Session s : new ArrayList<>(sessions.values())) s.shutdown("应用退出");
        timer.shutdownNow();
    }
}

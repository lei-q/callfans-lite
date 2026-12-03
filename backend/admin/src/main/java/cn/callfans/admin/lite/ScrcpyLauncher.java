package cn.callfans.admin.lite;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;

/**
 * 启动设备端 scrcpy 服务并连上它的各条通道（视频、控制），剪贴板服务和实时投屏共用。
 * 流程：确保 jar 已下载 → 推送到设备 → 启动（adb 是 root 时优先以 shell 用户 `su -c '…' 2000` 启动）→ adb forward → 依次连接各通道。
 * 设备端 socket 的接入顺序固定为 视频 → 控制（scrcpy 服务端按这个顺序 accept），第一个通道会先收到 1 个 dummy 字节。
 */
final class ScrcpyLauncher {
    private static final Log log = LogFactory.getLog(ScrcpyLauncher.class);
    static final String DEVICE_JAR = "/data/local/tmp/scrcpy-server-v" + ScrcpyServerRuntime.VERSION + ".jar";
    private static final SecureRandom RND = new SecureRandom();

    private ScrcpyLauncher() { }

    /** 已启动的设备端服务及其已连接的通道（顺序与 channels 参数一致）。 */
    static final class Server implements AutoCloseable {
        final Process process;
        final List<Socket> sockets;
        final int port;
        final boolean dedicated;
        final String serial;
        final String adb;
        private final LiteAdbDeviceService adbService;

        Server(Process process, List<Socket> sockets, int port, boolean dedicated, String serial, String adb, LiteAdbDeviceService adbService) {
            this.process = process; this.sockets = sockets; this.port = port; this.dedicated = dedicated;
            this.serial = serial; this.adb = adb; this.adbService = adbService;
        }

        boolean isAlive() { return process.isAlive(); }

        @Override public void close() {
            for (Socket s : sockets) { try { s.close(); } catch (IOException ignored) { } }
            process.destroy();
            adbService.run(4, dedicated, adb, "-s", serial, "forward", "--remove", "tcp:" + port);
        }
    }

    /**
     * @param serverOptions 追加的 key=value 选项（空格分隔），例如 "video=false audio=false control=true"
     * @param channels      要连接的通道数（1 = 只有控制或只有视频；2 = 视频 + 控制）
     */
    static Server start(LiteAdbDeviceService adbService, LiteDeviceScreenService.Target t, String home, String serverOptions, int channels) throws IOException {
        String adb = adbService.locateAdb();
        if (adb == null) throw new IOException("还没有可用的 adb");
        Path jar;
        try { jar = ScrcpyServerRuntime.ensure(Paths.get(home, "runtime", "scrcpy")); }
        catch (InterruptedException ie) { Thread.currentThread().interrupt(); throw new IOException("已中断"); }

        String has = adbService.run(8, t.dedicated(), adb, "-s", t.serial(), "shell", "[ -f " + DEVICE_JAR + " ] && echo yes");
        if (has == null || !has.contains("yes")) {
            String pushed = adbService.run(30, t.dedicated(), adb, "-s", t.serial(), "push", jar.toString(), DEVICE_JAR);
            if (pushed == null || !pushed.contains("pushed")) throw new IOException("推送 scrcpy 服务端到设备失败：" + (pushed == null ? "超时" : pushed.trim()));
            log.info("已把 scrcpy 服务端推送到设备 " + t.serial() + "：" + DEVICE_JAR);
        }

        // adb 以 root 运行时：root 读不了剪贴板、有的设备上 root 抓屏也受限，所以优先用 shell 用户启动，不行再退回直接启动
        String uid = adbService.run(5, t.dedicated(), adb, "-s", t.serial(), "shell", "id -u");
        boolean root = uid != null && uid.trim().equals("0");
        IOException first = null;
        for (boolean asShell : root ? new boolean[]{true, false} : new boolean[]{false}) {
            try {
                return startOnce(adbService, t, adb, serverOptions, channels, asShell);
            } catch (IOException e) {
                first = first == null ? e : first;
                log.info("以 " + (asShell ? "shell 用户（su 2000）" : "默认用户") + " 启动 scrcpy 服务端失败：" + e.getMessage());
            }
        }
        throw first;
    }

    private static Server startOnce(LiteAdbDeviceService adbService, LiteDeviceScreenService.Target t, String adb, String serverOptions, int channels, boolean asShell) throws IOException {
        String scid = String.format("%08x", RND.nextInt() & 0x7fffffff);
        // 命令里只有常量、十六进制 scid 和调用方给的固定选项，没有任何外部输入
        String base = "CLASSPATH=" + DEVICE_JAR + " app_process / com.genymobile.scrcpy.Server " + ScrcpyServerRuntime.VERSION
                + " scid=" + scid + " log_level=error tunnel_forward=true send_dummy_byte=true send_device_meta=false clipboard_autosync=false " + serverOptions;
        String remote = asShell ? "su -c '" + base + "' 2000" : base;
        ProcessBuilder pb = new ProcessBuilder(adb, "-s", t.serial(), "shell", remote).redirectErrorStream(true);
        if (t.dedicated()) pb.environment().put("ANDROID_ADB_SERVER_PORT", String.valueOf(adbService.dedicatedPort()));
        Process server = pb.start();
        Thread drain = new Thread(() -> {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(server.getInputStream()))) {
                for (String line; (line = r.readLine()) != null; ) log.warn("scrcpy 服务端（" + t.serial() + "）：" + line);
            } catch (IOException ignored) { }
        }, "scrcpy-drain");
        drain.setDaemon(true);
        drain.start();

        List<Socket> socks = new ArrayList<>();
        int port = -1;
        try {
            String fwd = adbService.run(6, t.dedicated(), adb, "-s", t.serial(), "forward", "tcp:0", "localabstract:scrcpy_" + scid);
            try { port = Integer.parseInt(fwd == null ? "" : fwd.trim()); }
            catch (NumberFormatException e) { throw new IOException("adb forward 失败：" + (fwd == null ? "超时" : fwd.trim())); }

            for (int i = 0; i < channels; i++) socks.add(connectChannel(server, port, i == 0));
            log.info("scrcpy 通道已连接（" + t.serial() + "，" + channels + " 条，" + (asShell ? "shell 用户" : "默认用户") + "）");
            return new Server(server, socks, port, t.dedicated(), t.serial(), adb, adbService);
        } catch (IOException | RuntimeException e) {
            for (Socket s : socks) { try { s.close(); } catch (IOException ignored) { } }
            server.destroyForcibly();
            if (port > 0) adbService.run(4, t.dedicated(), adb, "-s", t.serial(), "forward", "--remove", "tcp:" + port);
            throw e;
        }
    }

    /** 连接 forward 出来的本地端口；服务端还没开始监听时连接会马上被关闭，所以要重试。第一个通道要读掉 dummy 字节。 */
    private static Socket connectChannel(Process server, int port, boolean first) throws IOException {
        long deadline = System.currentTimeMillis() + 8000;
        IOException last = null;
        while (System.currentTimeMillis() < deadline) {
            if (!server.isAlive()) throw new IOException("设备端服务启动后立即退出（见日志）");
            Socket s = new Socket();
            try {
                s.connect(new InetSocketAddress("127.0.0.1", port), 1000);
                s.setTcpNoDelay(true);
                s.setSoTimeout(1500);
                if (first && s.getInputStream().read() < 0) throw new IOException("连接被关闭");
                s.setSoTimeout(0);
                return s;
            } catch (IOException e) {
                last = e;
                try { s.close(); } catch (IOException ignored) { }
                try { Thread.sleep(200); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); throw new IOException("已中断"); }
            }
        }
        throw new IOException("连接设备端服务超时" + (last == null ? "" : "：" + last.getMessage()));
    }
}

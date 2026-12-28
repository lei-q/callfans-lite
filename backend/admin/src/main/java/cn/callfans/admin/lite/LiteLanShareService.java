package cn.callfans.admin.lite;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.catalina.connector.Connector;
import org.apache.catalina.startup.Tomcat;
import org.apache.coyote.http11.AbstractHttp11Protocol;
import org.apache.coyote.http11.Http11NioProtocol;
import org.apache.tomcat.util.net.SSLHostConfig;
import org.apache.tomcat.util.net.SSLHostConfigCertificate;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.embedded.tomcat.TomcatWebServer;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 「手机扫码看设备屏幕」的局域网入口。
 * <ul>
 *   <li>局域网端口默认关闭；由用户在界面里点「手机扫码观看」才打开（额外的 Tomcat 连接器，监听 0.0.0.0:{@code callfans.lite.lan.port}），
 *       「关闭共享」或应用退出时关闭。主服务仍只监听 127.0.0.1。</li>
 *   <li>这个端口上<b>只</b>放行 {@code /lan/**} 与 {@code /lan-ws/**}，其余路径一律 404（见 LanPortFilter）。</li>
 *   <li>访问凭据是随机令牌（192 位），绑定到一台设备，默认 1 小时过期，可随时吊销；生成时可选「允许操作」，不允许时观看者只读。</li>
 * </ul>
 */
@Component
@ConditionalOnProperty(name = "callfans.lite.usb.enabled", havingValue = "true", matchIfMissing = true)
public class LiteLanShareService {
    private static final Log log = LogFactory.getLog(LiteLanShareService.class);
    private static final SecureRandom RND = new SecureRandom();
    static final long TTL_MS = 60L * 60 * 1000;

    record Share(long deviceId, long expiresAt, boolean control) { }

    private final ServletWebServerApplicationContext ctx;
    private final LiteDeviceScreenService screen;
    private final LiteBgsRelay bgs;
    private final int port;
    private final String home;
    private final boolean httpsWanted;
    private volatile boolean https;
    private final Map<String, Share> shares = new ConcurrentHashMap<>();
    private volatile Connector connector;

    public LiteLanShareService(ServletWebServerApplicationContext ctx, LiteDeviceScreenService screen, LiteBgsRelay bgs,
                               @Value("${callfans.lite.lan.port:13201}") int port,
                               @Value("${callfans.home:${user.home}/.callfans}") String home,
                               @Value("${callfans.lite.lan.https:true}") boolean httpsWanted) {
        this.ctx = ctx;
        this.screen = screen;
        this.bgs = bgs;
        this.port = port;
        this.home = home;
        this.httpsWanted = httpsWanted;
    }

    public int port() { return port; }
    public boolean isEnabled() { return connector != null; }
    public boolean isHttps() { return https; }

    public synchronized void enable(List<String> addresses) throws IOException {
        if (connector != null) return;
        if (!(ctx.getWebServer() instanceof TomcatWebServer tws)) throw new IOException("当前 Web 服务器不支持局域网共享");
        Tomcat tomcat = tws.getTomcat();
        Connector c = new Connector("org.apache.coyote.http11.Http11NioProtocol");
        c.setPort(port);
        boolean tls = false;
        try {
            ((AbstractHttp11Protocol<?>) c.getProtocolHandler()).setAddress(InetAddress.getByName("0.0.0.0"));
            if (httpsWanted) {
                try {
                    Path[] ks = ensureKeystore(addresses);
                    String pass = Files.readString(ks[1], StandardCharsets.UTF_8).trim();
                    Http11NioProtocol proto = (Http11NioProtocol) c.getProtocolHandler();
                    proto.setSSLEnabled(true);
                    SSLHostConfig h = new SSLHostConfig();
                    SSLHostConfigCertificate cert = new SSLHostConfigCertificate(h, SSLHostConfigCertificate.Type.RSA);
                    cert.setCertificateKeystoreFile(ks[0].toString());
                    cert.setCertificateKeystorePassword(pass);
                    cert.setCertificateKeystoreType("PKCS12");
                    h.addCertificate(cert);
                    c.addSslHostConfig(h);
                    c.setScheme("https");
                    c.setSecure(true);
                    tls = true;
                } catch (Exception e) {
                    log.warn("无法启用 HTTPS（" + e.getMessage() + "），改用 HTTP：手机将使用软解码");
                }
            }
            tomcat.getService().addConnector(c);
            if (c.getState().isAvailable() == false) c.start();
        } catch (Exception e) {
            try { c.destroy(); } catch (Exception ignored) { }
            throw new IOException("无法在端口 " + port + " 上开启局域网共享：" + e.getMessage(), e);
        }
        connector = c;
        https = tls;
        log.info("局域网共享已开启：0.0.0.0:" + port + (tls ? "（HTTPS，自签证书）" : "（HTTP）") + "（只放行 /lan/** 和 /lan-ws/**）");
    }

    public synchronized void disable() {
        Connector c = connector;
        if (c == null) return;
        connector = null;
        shares.clear();
        try {
            if (ctx.getWebServer() instanceof TomcatWebServer tws) tws.getTomcat().getService().removeConnector(c);
            c.stop();
            c.destroy();
        } catch (Exception e) {
            log.warn("关闭局域网共享时出错：" + e.getMessage());
        }
        log.info("局域网共享已关闭");
    }

    /**
     * 自签证书（PKCS12）：保存在 {@code <home>/config/lan-tls.p12}，口令随机、放在同目录 0600 的文件里；证书的 SAN 包含本机当前的局域网 IP，
     * IP 变了（比如换了 Wi-Fi）就重新生成。用 JRE 自带的 keytool 生成，参数都是数组、不经 shell，IP 来自本机网卡枚举。
     * 手机第一次访问会提示证书不受信任，需要点「继续访问」——这是自签证书无法避免的。
     */
    private Path[] ensureKeystore(List<String> ips) throws IOException, InterruptedException {
        Path dir = Paths.get(home, "config");
        Files.createDirectories(dir);
        Path p12 = dir.resolve("lan-tls.p12"), pass = dir.resolve("lan-tls.pass"), san = dir.resolve("lan-tls.ips");
        String want = String.join(",", new TreeSet<>(ips));
        if (Files.isRegularFile(p12) && Files.isRegularFile(pass) && Files.isRegularFile(san)
                && Files.readString(san, StandardCharsets.UTF_8).trim().equals(want)) return new Path[]{p12, pass};
        byte[] r = new byte[18];
        RND.nextBytes(r);
        String pw = Base64.getUrlEncoder().withoutPadding().encodeToString(r);
        Files.deleteIfExists(p12);
        writeOwnerOnly(pass, pw);
        StringBuilder ext = new StringBuilder("san=dns:localhost");
        for (String ip : ips) { InetAddress.getByName(ip); ext.append(",ip:").append(ip); }
        String keytool = Paths.get(System.getProperty("java.home"), "bin", System.getProperty("os.name", "").toLowerCase().contains("win") ? "keytool.exe" : "keytool").toString();
        Process pr = new ProcessBuilder(keytool, "-genkeypair", "-alias", "callfans-lan", "-keyalg", "RSA", "-keysize", "2048", "-sigalg", "SHA256withRSA",
                "-validity", "825", "-dname", "CN=CallFans Lite (LAN)", "-ext", ext.toString(), "-keystore", p12.toString(), "-storetype", "PKCS12",
                "-storepass", pw, "-keypass", pw).redirectErrorStream(true).start();
        String out = new String(pr.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (!pr.waitFor(30, java.util.concurrent.TimeUnit.SECONDS) || pr.exitValue() != 0 || !Files.isRegularFile(p12)) throw new IOException("keytool 失败：" + out.trim());
        try { Files.setPosixFilePermissions(p12, PosixFilePermissions.fromString("rw-------")); } catch (UnsupportedOperationException ignored) { }
        writeOwnerOnly(san, want);
        log.info("已生成局域网 HTTPS 自签证书（SAN：" + want + "）：" + p12);
        return new Path[]{p12, pass};
    }

    private static void writeOwnerOnly(Path f, String content) throws IOException {
        Files.deleteIfExists(f);
        try { Files.createFile(f, java.nio.file.attribute.PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"))); }
        catch (UnsupportedOperationException e) { Files.createFile(f); }
        Files.writeString(f, content + "\n", StandardCharsets.UTF_8);
    }

    /** 为设备签发观看令牌（调用方已登录）。返回令牌。 */
    public String createShare(long deviceId, boolean control) {
        if (control && bgs.lookup(deviceId).isPresent()) { /* 官方通道设备：不依赖 adb */ } else screen.serialOf(deviceId);   // 设备必须存在且可用
        long now = System.currentTimeMillis();
        shares.values().removeIf(s -> s.expiresAt() < now);
        byte[] b = new byte[24];
        RND.nextBytes(b);
        String t = Base64.getUrlEncoder().withoutPadding().encodeToString(b);
        shares.put(t, new Share(deviceId, now + TTL_MS, control));
        return t;
    }

    /** 校验令牌，返回设备 id；无效或过期返回 -1。 */
    public long resolve(String token) {
        if (token == null) return -1;
        Share s = shares.get(token);
        if (s == null || s.expiresAt() < System.currentTimeMillis()) { shares.remove(token); return -1; }
        return s.deviceId();
    }

    /** 该令牌是否允许操作设备（无效令牌返回 false）。 */
    /** 这个令牌用官方 BgsSdk 通道时的节点信息；不适用返回 empty（只读令牌、非 AIBOX_L02 设备都不适用）。 */
    public Optional<LiteBgsRelay.Node> bgsNode(String token) {
        long id = resolve(token);
        return id < 0 || !canControl(token) ? Optional.empty() : bgs.lookup(id);
    }

    public boolean canControl(String token) {
        Share s = token == null ? null : shares.get(token);
        return s != null && s.expiresAt() >= System.currentTimeMillis() && s.control();
    }

    public void revokeAll() { shares.clear(); }

    /**
     * 本机的局域网 IPv4 地址（只取私网地址，跳过回环、虚拟网卡、容器/Docker 网桥和未启用的网卡）。
     * <p>Docker 自定义网络（{@code br-xxxx}）、veth、virbr、cni 等网桥只存在于本机内部，其他机器不可达；
     * 把它们当成本机地址广告出去会导致对端心跳、连接和局域网共享全都失败。
     * 主出口地址排在第一位，其次 192.168/10/172.16-31 私网地址按字典序排列。</p>
     */
    public static List<String> lanAddresses() {
        List<NetworkInterface> all = new ArrayList<>();
        try {
            all.addAll(Collections.list(NetworkInterface.getNetworkInterfaces()));
        } catch (SocketException ignored) { }
        return lanAddresses(all);
    }

    static List<String> lanAddresses(Collection<NetworkInterface> interfaces) {
        List<String> out = new ArrayList<>();
        for (NetworkInterface ni : interfaces) {
            if (!isUsableInterface(ni)) continue;
            for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                if (a instanceof Inet4Address && a.isSiteLocalAddress()) {
                    String ip = a.getHostAddress();
                    if (!out.contains(ip)) out.add(ip);
                }
            }
        }
        return sortLanAddresses(out, preferredOutboundAddress());
    }

    static boolean isUsableInterface(NetworkInterface ni) {
        if (ni == null) return false;
        try {
            if (!ni.isUp() || ni.isLoopback() || ni.isVirtual() || ni.isPointToPoint()) return false;
        } catch (SocketException e) {
            return false;
        }
        String name = ni.getName() == null ? "" : ni.getName().trim().toLowerCase(Locale.ROOT);
        if (isIgnoredInterfaceName(name)) return false;
        // Linux 网桥（/sys/class/net/<name>/bridge 存在）：容器/Docker 网桥一律跳过；br0 可能是宿主机真实网桥，保留
        if (!name.equals("br0") && Files.isDirectory(Paths.get("/sys/class/net", name, "bridge"))) return false;
        return true;
    }

    /** 容器、虚拟机、隧道等虚拟网卡名前缀（小写比较）。 */
    private static final List<String> IGNORED_IFACE_PREFIXES = List.of(
            "lo", "utun", "awdl", "llw", "bridge", "docker", "vmnet", "vboxnet",
            "br-", "br_", "veth", "virbr", "lxcbr", "lxdbr", "cni", "flannel", "cali",
            "kube", "podman", "vnet", "vethernet");

    static boolean isIgnoredInterfaceName(String name) {
        if (name == null) return true;
        String n = name.trim().toLowerCase(Locale.ROOT);
        for (String p : IGNORED_IFACE_PREFIXES) {
            if (n.startsWith(p)) return true;
        }
        return false;
    }

    /** 当前主出口地址（UDP connect 只选路由，不发包）；没有默认路由返回 null。 */
    static String preferredOutboundAddress() {
        try (DatagramSocket s = new DatagramSocket()) {
            s.connect(InetAddress.getByName("10.255.255.255"), 9);
            InetAddress a = s.getLocalAddress();
            if (a instanceof Inet4Address && !a.isLoopbackAddress() && a.isSiteLocalAddress()) return a.getHostAddress();
        } catch (Exception ignored) { }
        return null;
    }

    static List<String> sortLanAddresses(Collection<String> ips, String preferred) {
        List<String> out = new ArrayList<>();
        if (ips != null) for (String ip : ips) if (ip != null && !out.contains(ip)) out.add(ip);
        out.sort(Comparator
                .comparing((String s) -> !s.equals(preferred))
                .thenComparing(s -> !s.startsWith("192.168."))
                .thenComparing(Comparator.naturalOrder()));
        return out;
    }

    @jakarta.annotation.PreDestroy
    void shutdown() { disable(); }

    /** 局域网端口上只允许 /lan/**、/lan-ws/**、/lan-bgs/**，其余一律 404，防止把整个应用暴露出去。 */
    @Component
    @Order(Ordered.HIGHEST_PRECEDENCE)
    public static class LanPortFilter extends OncePerRequestFilter {
        private final int lanPort;
        public LanPortFilter(@Value("${callfans.lite.lan.port:13201}") int lanPort) { this.lanPort = lanPort; }

        @Override
        protected void doFilterInternal(HttpServletRequest req, HttpServletResponse resp, FilterChain chain) throws ServletException, IOException {
            if (req.getLocalPort() == lanPort) {
                String p = req.getRequestURI();
                if (!(p.startsWith("/lan/") || p.startsWith("/lan-ws/") || p.startsWith("/lan-bgs/") || "/social/feishu/oauth/callback".equals(p))) { resp.setStatus(404); return; }
            }
            chain.doFilter(req, resp);
        }
    }
}

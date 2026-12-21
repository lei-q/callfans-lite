package cn.callfans.admin.lite.cluster;

import cn.callfans.admin.lite.LiteLanShareService;
import jakarta.annotation.PreDestroy;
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
import java.io.InputStream;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.util.*;
import java.util.concurrent.TimeUnit;

/**
 * 集群共享的局域网入口：生成节点邀请串或加入其它节点时打开一个额外的 Tomcat 连接器
 * （HTTPS，自签证书，监听 0.0.0.0:{@code callfans.lite.cluster.port}，默认 13202）。
 * <ul>
 *   <li>该端口上<b>只</b>放行 {@code /team/**}（集群节点间接口 {@code /team/cluster/**}），其余路径一律 404；主服务仍只监听 127.0.0.1。</li>
 *   <li>证书沿用原团队共享生成的 {@code team-tls.p12}（兼容已有集群节点指纹），把证书 DER 的 SHA-256
 *       写进邀请串，对端节点据此校验本节点身份（防中间人）。</li>
 *   <li>「关闭集群端口」或应用退出时关闭端口；重新开启时沿用证书（IP 变了才重新生成）。</li>
 * </ul>
 */
@Component
@ConditionalOnProperty(name = "callfans.lite.usb.enabled", havingValue = "true", matchIfMissing = true)
public class LiteClusterServer {
    private static final Log log = LogFactory.getLog(LiteClusterServer.class);
    private static final SecureRandom RND = new SecureRandom();
    private static final String ALIAS = "callfans-team";

    private final ServletWebServerApplicationContext ctx;
    private final int port;
    private final String home;
    private volatile Connector connector;
    private volatile String fingerprint;
    private volatile List<String> urls = List.of();

    public LiteClusterServer(ServletWebServerApplicationContext ctx,
                          @Value("${callfans.lite.cluster.port:${callfans.lite.team.port:13202}}") int port,
                          @Value("${callfans.home:${user.home}/.callfans}") String home) {
        this.ctx = ctx;
        this.port = port;
        this.home = home;
    }

    public int port() { return port; }
    public boolean isEnabled() { return connector != null; }
    public String fingerprint() { return fingerprint; }
    public List<String> urls() { return urls; }

    /**
     * 证书 SAN 里仍然属于本机当前网卡的局域网 IP：只要还有交集就复用旧证书（保持指纹不变，已加入的成员不会掉线）；
     * 主机主 IP 真的变了、旧证书不覆盖任何当前局域网地址时才重新签发。
     */
    static List<String> usableLanIps(java.util.Collection<String> certSanIps, List<String> currentLanIps) {
        List<String> out = new ArrayList<>();
        if (certSanIps == null || currentLanIps == null) return out;
        for (String ip : currentLanIps) if (certSanIps.contains(ip) && !out.contains(ip)) out.add(ip);
        return out;
    }

    /** 读取已有 p12 证书 SAN 里的 IP 列表（证书过期/损坏返回空集合，调用方会重新签发）。 */
    static Set<String> certSanIps(Path p12, String pass) {
        Set<String> out = new LinkedHashSet<>();
        try (InputStream in = Files.newInputStream(p12)) {
            KeyStore ks = KeyStore.getInstance("PKCS12");
            ks.load(in, pass.toCharArray());
            Certificate cert = ks.getCertificate(ALIAS);
            if (!(cert instanceof java.security.cert.X509Certificate x)) return out;
            x.checkValidity();
            var sans = x.getSubjectAlternativeNames();
            if (sans != null) {
                for (List<?> entry : sans) {
                    if (entry.size() >= 2 && Integer.valueOf(7).equals(entry.get(0)) && entry.get(1) != null) {
                        out.add(String.valueOf(entry.get(1)));
                    }
                }
            }
        } catch (Exception e) {
            return new LinkedHashSet<>();
        }
        return out;
    }

    public synchronized void enable() throws IOException {
        if (connector != null) return;
        if (!(ctx.getWebServer() instanceof TomcatWebServer tws)) throw new IOException("当前 Web 服务器不支持集群共享");
        List<String> lan = new ArrayList<>(LiteLanShareService.lanAddresses());
        Path dir = Paths.get(home, "config");
        Path p12 = dir.resolve("team-tls.p12"), passFile = dir.resolve("team-tls.pass");
        List<String> advertised = null;
        if (Files.isRegularFile(p12) && Files.isRegularFile(passFile)) {
            try {
                String oldPass = Files.readString(passFile, StandardCharsets.UTF_8).trim();
                Set<String> oldSan = certSanIps(p12, oldPass);
                List<String> usable = usableLanIps(oldSan, lan);
                if (!lan.isEmpty() && !usable.isEmpty()) {
                    advertised = new ArrayList<>(usable);
                    if (oldSan.contains("127.0.0.1")) advertised.add("127.0.0.1");
                } else if (lan.isEmpty() && oldSan.contains("127.0.0.1")) {
                    advertised = new ArrayList<>(List.of("127.0.0.1"));
                }
            } catch (Exception ignored) { }
        }
        Path[] ks;
        if (advertised != null) {
            ks = new Path[]{p12, passFile};
            log.info("集群共享沿用已有证书（指纹不变，SAN 可用地址：" + String.join(",", advertised) + "）");
        } else {
            // 没有旧证书，或旧证书不再覆盖当前任何局域网 IP（主机主 IP 变了/证书过期）：重新签发
            try { Files.deleteIfExists(p12); Files.deleteIfExists(passFile); Files.deleteIfExists(dir.resolve("team-tls.ips")); } catch (Exception ignored) { }
            List<String> san = new ArrayList<>(lan);
            if (!san.contains("127.0.0.1")) san.add("127.0.0.1");
            ks = ensureKeystore(san);
            advertised = new ArrayList<>(san);
        }
        String pass = Files.readString(ks[1], StandardCharsets.UTF_8).trim();
        String fp;
        try {
            fp = certFingerprint(ks[0], pass);
        } catch (Exception e) {
            throw new IOException("读取集群共享证书失败：" + e.getMessage(), e);
        }
        Connector c = new Connector("org.apache.coyote.http11.Http11NioProtocol");
        c.setPort(port);
        try {
            ((AbstractHttp11Protocol<?>) c.getProtocolHandler()).setAddress(InetAddress.getByName("0.0.0.0"));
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
            tws.getTomcat().getService().addConnector(c);
            if (!c.getState().isAvailable()) c.start();
        } catch (Exception e) {
            try { c.destroy(); } catch (Exception ignored) { }
            throw new IOException("无法在端口 " + port + " 上开启集群共享（端口可能被占用）：" + e.getMessage(), e);
        }
        List<String> u = new ArrayList<>();
        for (String ip : advertised) {
            if ("127.0.0.1".equals(ip)) continue;
            u.add("https://" + ip + ":" + port);
        }
        u.add("https://127.0.0.1:" + port);
        connector = c;
        fingerprint = fp;
        urls = List.copyOf(u);
        log.info("集群共享已开启：0.0.0.0:" + port + "（HTTPS，只放行 /team/**）");
    }

    public synchronized void disable() {
        Connector c = connector;
        if (c == null) return;
        connector = null;
        try {
            if (ctx.getWebServer() instanceof TomcatWebServer tws) tws.getTomcat().getService().removeConnector(c);
            c.stop();
            c.destroy();
        } catch (Exception e) {
            log.warn("关闭集群共享端口时出错：" + e.getMessage());
        }
        log.info("集群共享端口已关闭");
    }

    @PreDestroy
    void shutdown() { disable(); }

    private Path[] ensureKeystore(List<String> ips) throws IOException {
        Path dir = Paths.get(home, "config");
        Files.createDirectories(dir);
        Path p12 = dir.resolve("team-tls.p12"), pass = dir.resolve("team-tls.pass"), san = dir.resolve("team-tls.ips");
        String want = String.join(",", new TreeSet<>(ips));
        if (Files.isRegularFile(p12) && Files.isRegularFile(pass) && Files.isRegularFile(san)
                && Files.readString(san, StandardCharsets.UTF_8).trim().equals(want)) {
            return new Path[]{p12, pass};
        }
        byte[] r = new byte[18];
        RND.nextBytes(r);
        String pw = Base64.getUrlEncoder().withoutPadding().encodeToString(r);
        Files.deleteIfExists(p12);
        writeOwnerOnly(pass, pw);
        StringBuilder ext = new StringBuilder("san=dns:localhost");
        for (String ip : ips) { InetAddress.getByName(ip); ext.append(",ip:").append(ip); }
        String keytool = Paths.get(System.getProperty("java.home"), "bin",
                System.getProperty("os.name", "").toLowerCase().contains("win") ? "keytool.exe" : "keytool").toString();
        Process pr = new ProcessBuilder(keytool, "-genkeypair", "-alias", ALIAS, "-keyalg", "RSA", "-keysize", "2048",
                "-sigalg", "SHA256withRSA", "-validity", "825", "-dname", "CN=CallFans Lite (Cluster)",
                "-ext", ext.toString(), "-keystore", p12.toString(), "-storetype", "PKCS12",
                "-storepass", pw, "-keypass", pw).redirectErrorStream(true).start();
        String out = new String(pr.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        try {
            if (!pr.waitFor(30, TimeUnit.SECONDS) || pr.exitValue() != 0 || !Files.isRegularFile(p12)) {
                throw new IOException("keytool 失败：" + out.trim());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("生成集群共享证书被中断");
        }
        try { Files.setPosixFilePermissions(p12, PosixFilePermissions.fromString("rw-------")); } catch (UnsupportedOperationException ignored) { }
        writeOwnerOnly(san, want);
        log.info("已生成集群共享 HTTPS 自签证书（SAN：" + want + "）：" + p12);
        return new Path[]{p12, pass};
    }

    private static void writeOwnerOnly(Path f, String content) throws IOException {
        Files.deleteIfExists(f);
        try { Files.createFile(f, java.nio.file.attribute.PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"))); }
        catch (UnsupportedOperationException e) { Files.createFile(f); }
        Files.writeString(f, content + "\n", StandardCharsets.UTF_8);
    }

    /** 证书 DER 的 SHA-256（小写 hex），写进邀请串供成员端校验。 */
    private static String certFingerprint(Path p12, String pass) throws Exception {
        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(p12)) { ks.load(in, pass.toCharArray()); }
        Certificate cert = ks.getCertificate(ALIAS);
        if (cert == null) throw new IllegalStateException("找不到集群共享证书");
        return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(cert.getEncoded()));
    }

    /** 集群共享端口上只允许 /team/**，其余一律 404，防止把主应用暴露到局域网。 */
    @Component
    @Order(Ordered.HIGHEST_PRECEDENCE)
    public static class ClusterPortFilter extends OncePerRequestFilter {
        private final int teamPort;
        public ClusterPortFilter(@Value("${callfans.lite.cluster.port:${callfans.lite.team.port:13202}}") int teamPort) { this.teamPort = teamPort; }

        @Override
        protected void doFilterInternal(HttpServletRequest req, HttpServletResponse resp, FilterChain chain) throws ServletException, IOException {
            if (req.getLocalPort() == teamPort) {
                String p = req.getRequestURI();
                if (!p.startsWith("/team/")) { resp.setStatus(404); return; }
            }
            chain.doFilter(req, resp);
        }
    }
}

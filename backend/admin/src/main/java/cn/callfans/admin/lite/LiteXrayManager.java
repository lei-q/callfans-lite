package cn.callfans.admin.lite;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.*;
import java.net.*;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * VMess 代理兼容层。
 * <p>standard 里 VMess 靠一个独立的「协议服务」：收到 {@code vmess://} 链接后在节点上起一个本地 SOCKS5 入口，设备配的其实是这个 socks5。
 * Lite 没有那个服务，这里用 Xray 内核自己做：每条 VMess 链接起一个 Xray 进程，监听本机局域网地址上的一个 SOCKS5 端口，
 * 只放行设备所在网段，设备把它当普通 SOCKS5 代理用（{@code dg config -a proxy.host=<本机局域网IP> -a proxy.port=<端口>}）。
 * <ul>
 *   <li>内核：首次使用时下载固定版本的 Xray 官方发布包，<b>SHA-256 写死在代码里</b>，不匹配就拒绝；先试官方地址，再试镜像。</li>
 *   <li>配置由代码用 Jackson 生成（不拼字符串、不经过 shell），含 UUID 的配置文件权限 0600。</li>
 *   <li>入口只监听一个局域网地址；路由规则只放行 {@code allow-from} 网段，其余一律 blackhole。</li>
 *   <li>状态落盘（{@code <home>/config/protocol-state.json}，0600），应用重启后自动拉起，端口保持不变。</li>
 * </ul>
 */
@Component
@ConditionalOnProperty(name = "callfans.lite.protocol.enabled", havingValue = "true", matchIfMissing = true)
public class LiteXrayManager {
    private static final Log log = LogFactory.getLog(LiteXrayManager.class);
    private static final ObjectMapper OM = new ObjectMapper();

    static final String XRAY_VERSION = "v26.11.9";
    /** 官方发布页给出的 SHA-256（api.github.com 的 asset digest），按平台固定 */
    private static final Map<String, String> SHA256 = Map.of(
            "Xray-macos-arm64-v8a.zip", "233f0c66681cd0726f81a6b2b6ed6a5710869e312047b522e46ed53035bebd26",
            "Xray-macos-64.zip", "488963e676e06f5e48547f9dd38116aaca8de4234959b4272ae8f284e658dfd0",
            "Xray-windows-64.zip", "1262522266337b824f07beb8e1375786b437683b3890105469088f8e17e0a69d",
            "Xray-linux-64.zip", "b651f7e1d9966ee2c1b1ee1bf8b52c72771824d3065dce96bbc8bcc19ed95f82",
            "Xray-linux-arm64-v8a.zip", "64ed6858982a7f5eb85d88b811089063bd4f17561f4c8f44e0f1dc8e6f6430be");

    private static final Pattern HOST_OK = Pattern.compile("^[A-Za-z0-9.\\-]{1,253}$");
    private static final Pattern UUID_OK = Pattern.compile("^[0-9a-fA-F\\-]{32,36}$");

    public static class BadLink extends RuntimeException { public BadLink(String m) { super(m); } }

    /** 解析后的 VMess 出口 */
    public record Vmess(String name, String address, int port, String uuid, int alterId, String security, String net,
                        String headerType, String host, String path, String tls, String sni, String alpn, String fp) { }

    static final class Entry {
        final String link, tag; final int port; Process proc; long pid;
        Entry(String link, String tag, int port) { this.link = link; this.tag = tag; this.port = port; }
    }

    private final Path home;
    private final String bindOverride;
    private final String allowFrom;
    private final Map<String, Entry> entries = new ConcurrentHashMap<>();
    private volatile boolean installing;
    private volatile String installError = "";

    public LiteXrayManager(@Value("${callfans.home:${user.home}/.callfans}") String home,
                           @Value("${callfans.lite.protocol.bind:}") String bind,
                           @Value("${callfans.lite.protocol.allow-from:172.25.0.0/16,127.0.0.1/32}") String allowFrom) {
        this.home = Path.of(home);
        this.bindOverride = bind == null ? "" : bind.trim();
        this.allowFrom = allowFrom;
    }

    // ------------------------------------------------------------------ 链接解析

    private static final Pattern SR_FORM = Pattern.compile("^([A-Za-z0-9\\-]{2,32}):([0-9a-fA-F\\-]{32,36})@([^:@/\\s]+):(\\d{1,5})$");

    /**
     * 支持三种写法：
     * 1) vmess://base64({"v":..,"add":..,"port":..,"id":..,"net":..})          —— v2rayN 通用格式；
     * 2) vmess://uuid@host:port?type=ws&security=tls&path=…                    —— 标准 URI；
     * 3) vmess://base64(method:uuid@host:port)?remarks=…&alterId=0&obfs=…&tls=1 —— Shadowrocket / Quantumult 格式。
     */
    public static Vmess parse(String link) {
        if (link == null || !link.startsWith("vmess://")) throw new BadLink("网络链接必须是 vmess:// 开头");
        String body = link.substring(8).trim();
        if (body.length() > 4096) throw new BadLink("链接过长");
        try {
            if (body.contains("@")) return parseUri(body);
            int qi = body.indexOf('?');
            String b64 = (qi >= 0 ? body.substring(0, qi) : body).replace('-', '+').replace('_', '/');
            Map<String, String> q = qi >= 0 ? query(body.substring(qi + 1)) : Map.of();
            String decoded = new String(Base64.getMimeDecoder().decode(b64), StandardCharsets.UTF_8).trim();
            if (!decoded.startsWith("{")) {
                var m = SR_FORM.matcher(decoded);
                if (!m.matches()) throw new BadLink("链接解码后既不是 JSON，也不是 method:uuid@host:port 格式");
                String obfs = orDef(q.get("obfs"), "none").toLowerCase();
                String net = switch (obfs) { case "websocket", "ws" -> "ws"; case "h2", "http2" -> "h2"; case "grpc" -> "grpc"; case "httpupgrade" -> "httpupgrade"; default -> "tcp"; };
                boolean tls = List.of("1", "true", "tls").contains(orDef(q.get("tls"), "").toLowerCase());
                return check(new Vmess(orDef(q.get("remarks"), ""), m.group(3), Integer.parseInt(m.group(4)), m.group(2),
                        Integer.parseInt(orDef(q.get("alterId"), "0")), m.group(1), net, "http".equals(obfs) ? "http" : "none",
                        orDef(q.get("obfsParam"), orDef(q.get("host"), "")), orDef(q.get("path"), ""), tls ? "tls" : "", orDef(q.get("peer"), orDef(q.get("sni"), "")),
                        orDef(q.get("alpn"), ""), orDef(q.get("fp"), "")));
            }
            JsonNode j = OM.readTree(decoded);
            String add = text(j, "add"), id = text(j, "id");
            int port = Integer.parseInt(text(j, "port"));
            int aid = j.hasNonNull("aid") && !text(j, "aid").isEmpty() ? Integer.parseInt(text(j, "aid")) : 0;
            return check(new Vmess(text(j, "ps"), add, port, id, aid, orDef(text(j, "scy"), "auto"), orDef(text(j, "net"), "tcp"),
                    orDef(text(j, "type"), "none"), text(j, "host"), text(j, "path"), text(j, "tls"), text(j, "sni"), text(j, "alpn"), text(j, "fp")));
        } catch (BadLink e) { throw e;
        } catch (IllegalArgumentException e) { throw new BadLink(e instanceof NumberFormatException ? "链接里的端口或 aid 不是数字" : "链接不是有效的 base64");
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new BadLink("链接解码后不是有效的 JSON");
        } catch (Exception e) { throw new BadLink("vmess 链接解析失败"); }
    }

    private static Map<String, String> query(String raw) {
        Map<String, String> q = new HashMap<>();
        for (String kv : raw.split("&")) {
            int i = kv.indexOf('=');
            if (i > 0) q.put(kv.substring(0, i), URLDecoder.decode(kv.substring(i + 1), StandardCharsets.UTF_8));
        }
        return q;
    }

    private static Vmess parseUri(String body) throws Exception {
        URI u = new URI("vmess://" + body);
        String ui = u.getUserInfo();
        Map<String, String> q = u.getRawQuery() == null ? Map.of() : query(u.getRawQuery());
        String frag = u.getFragment() == null ? "" : u.getFragment();
        return check(new Vmess(frag, u.getHost(), u.getPort(), ui, 0, orDef(q.get("encryption"), "auto"), orDef(q.get("type"), "tcp"),
                orDef(q.get("headerType"), "none"), orDef(q.get("host"), ""), orDef(q.get("path"), q.getOrDefault("serviceName", "")),
                "tls".equals(q.get("security")) ? "tls" : "", orDef(q.get("sni"), ""), orDef(q.get("alpn"), ""), orDef(q.get("fp"), "")));
    }

    private static Vmess check(Vmess v) {
        if (v.address() == null || !HOST_OK.matcher(v.address()).matches()) throw new BadLink("服务器地址不合法");
        if (v.port() < 1 || v.port() > 65535) throw new BadLink("服务器端口不合法");
        if (v.uuid() == null || !UUID_OK.matcher(v.uuid()).matches()) throw new BadLink("用户 ID（UUID）不合法");
        if (!List.of("tcp", "ws", "grpc", "h2", "httpupgrade").contains(v.net())) throw new BadLink("暂不支持的传输方式：" + v.net() + "（支持 tcp / ws / grpc / h2 / httpupgrade）");
        if (!List.of("auto", "aes-128-gcm", "chacha20-poly1305", "none", "zero").contains(v.security())) throw new BadLink("不支持的加密方式：" + v.security());
        return v;
    }

    private static String text(JsonNode j, String k) { return j.hasNonNull(k) ? j.get(k).asText("").trim() : ""; }
    private static String orDef(String s, String d) { return s == null || s.isEmpty() ? d : s; }

    // ------------------------------------------------------------------ Xray 配置（Jackson 生成，不拼字符串）

    ObjectNode buildConfig(Vmess v, String tag, String bindIp, int port) {
        ObjectNode root = OM.createObjectNode();
        root.putObject("log").put("loglevel", "warning");
        ObjectNode in = OM.createObjectNode();
        in.put("tag", "in-" + tag).put("listen", bindIp).put("port", port).put("protocol", "socks");
        ObjectNode inS = in.putObject("settings");
        inS.put("auth", "noauth").put("udp", true).put("ip", bindIp);
        root.putArray("inbounds").add(in);

        ArrayNode outs = root.putArray("outbounds");
        outs.addObject().put("tag", "block").put("protocol", "blackhole");   // 第一个出口 = 默认出口：不在白名单里的来源一律丢弃
        ObjectNode out = outs.addObject();
        out.put("tag", "out-" + tag).put("protocol", "vmess");
        ObjectNode user = OM.createObjectNode().put("id", v.uuid()).put("alterId", v.alterId()).put("security", v.security());
        ObjectNode vnext = OM.createObjectNode().put("address", v.address()).put("port", v.port());
        vnext.putArray("users").add(user);
        out.putObject("settings").putArray("vnext").add(vnext);

        ObjectNode ss = out.putObject("streamSettings");
        ss.put("network", v.net());
        if ("tls".equalsIgnoreCase(v.tls())) {
            ss.put("security", "tls");
            ObjectNode t = ss.putObject("tlsSettings");
            t.put("serverName", !v.sni().isEmpty() ? v.sni() : !v.host().isEmpty() ? v.host() : v.address());
            t.put("allowInsecure", false);
            if (!v.alpn().isEmpty()) { ArrayNode a = t.putArray("alpn"); for (String x : v.alpn().split(",")) if (!x.isBlank()) a.add(x.trim()); }
            if (!v.fp().isEmpty()) t.put("fingerprint", v.fp());
        } else ss.put("security", "none");
        String path = v.path().isEmpty() ? "/" : v.path();
        switch (v.net()) {
            case "ws" -> {
                ObjectNode w = ss.putObject("wsSettings"); w.put("path", path);
                if (!v.host().isEmpty()) w.putObject("headers").put("Host", v.host());
            }
            case "grpc" -> ss.putObject("grpcSettings").put("serviceName", v.path());
            case "h2" -> { ObjectNode h = ss.putObject("httpSettings"); h.put("path", path); if (!v.host().isEmpty()) h.putArray("host").add(v.host()); }
            case "httpupgrade" -> { ObjectNode h = ss.putObject("httpupgradeSettings"); h.put("path", path); if (!v.host().isEmpty()) h.put("host", v.host()); }
            case "tcp" -> {
                if ("http".equals(v.headerType())) {
                    ObjectNode hd = ss.putObject("tcpSettings").putObject("header"); hd.put("type", "http");
                    ObjectNode rq = hd.putObject("request"); rq.putArray("path").add(path);
                    if (!v.host().isEmpty()) rq.putObject("headers").putArray("Host").add(v.host());
                }
            }
            default -> { }
        }

        ObjectNode routing = root.putObject("routing");
        routing.put("domainStrategy", "AsIs");
        ObjectNode rule = OM.createObjectNode().put("type", "field").put("outboundTag", "out-" + tag);
        rule.putArray("inboundTag").add("in-" + tag);
        ArrayNode src = rule.putArray("source");
        for (String c : allowFrom.split(",")) if (!c.isBlank()) src.add(c.trim());
        routing.putArray("rules").add(rule);
        return root;
    }

    // ------------------------------------------------------------------ 安装（固定版本 + 固定 SHA-256）

    private static String assetName() {
        String os = System.getProperty("os.name", "").toLowerCase(), arch = System.getProperty("os.arch", "").toLowerCase();
        boolean arm = arch.contains("aarch64") || arch.contains("arm64");
        if (os.contains("mac")) return arm ? "Xray-macos-arm64-v8a.zip" : "Xray-macos-64.zip";
        if (os.contains("win")) return "Xray-windows-64.zip";
        return arm ? "Xray-linux-arm64-v8a.zip" : "Xray-linux-64.zip";
    }

    Path binary() { return home.resolve("runtime/xray/bin").resolve(assetName().contains("windows") ? "xray.exe" : "xray"); }

    public boolean installed() { return Files.isExecutable(binary()); }
    public boolean installing() { return installing; }
    public String installError() { return installError; }

    static String sha256(Path p) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = Files.newInputStream(p)) { byte[] b = new byte[65536]; int n; while ((n = in.read(b)) > 0) md.update(b, 0, n); }
        return HexFormat.of().formatHex(md.digest());
    }

    /** 后台安装（已在装则忽略）。成功后可用 {@link #installed()} 判断。 */
    public synchronized void installAsync() {
        if (installed() || installing) return;
        installing = true;
        Thread t = new Thread(() -> {
            try { install(); installError = ""; log.info("Xray 内核已安装：" + binary()); }
            catch (Exception e) { installError = e.getMessage(); log.warn("安装 Xray 内核失败：" + e.getMessage()); }
            finally { installing = false; }
        }, "xray-installer");
        t.setDaemon(true); t.start();
    }

    private void install() throws Exception {
        String name = assetName(), want = SHA256.get(name);
        Path dl = home.resolve("runtime/xray/dl"); Files.createDirectories(dl);
        Path zip = dl.resolve(name);
        if (!(Files.isRegularFile(zip) && want.equals(sha256(zip)))) {
            String official = "https://github.com/XTLS/Xray-core/releases/download/" + XRAY_VERSION + "/" + name;
            List<String> urls = List.of(official, "https://gh-proxy.com/" + official);
            HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(15)).build();
            String last = "";
            for (String u : urls) {
                Path tmp = Files.createTempFile(dl, ".xray-", ".part");
                try {
                    HttpResponse<Path> r = http.send(HttpRequest.newBuilder(URI.create(u)).timeout(Duration.ofMinutes(3)).build(), HttpResponse.BodyHandlers.ofFile(tmp));
                    if (r.statusCode() == 200 && want.equals(sha256(tmp))) { Files.move(tmp, zip, StandardCopyOption.REPLACE_EXISTING); last = ""; break; }
                    last = r.statusCode() == 200 ? "校验和不匹配（来源 " + URI.create(u).getHost() + "），已丢弃" : "HTTP " + r.statusCode();
                } catch (Exception e) { last = e.getClass().getSimpleName(); }
                finally { Files.deleteIfExists(tmp); }
            }
            if (!last.isEmpty() || !Files.isRegularFile(zip)) throw new IOException("下载 Xray 失败：" + last);
        }
        Path bin = binary(); Files.createDirectories(bin.getParent());
        boolean win = name.contains("windows");
        try (ZipInputStream z = new ZipInputStream(Files.newInputStream(zip))) {
            ZipEntry e;
            while ((e = z.getNextEntry()) != null) {
                if (e.isDirectory() || !e.getName().equals(win ? "xray.exe" : "xray")) continue;   // 只取可执行文件本身，不展开其它条目（避免 zip-slip）
                Path tmp = Files.createTempFile(bin.getParent(), ".xray-", ".tmp");
                Files.copy(z, tmp, StandardCopyOption.REPLACE_EXISTING);
                tmp.toFile().setExecutable(true, false);
                Files.move(tmp, bin, StandardCopyOption.REPLACE_EXISTING);
            }
        }
        if (!installed()) throw new IOException("压缩包里没有 xray 可执行文件");
    }

    // ------------------------------------------------------------------ 进程管理

    private static String tagOf(String link) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(link.getBytes(StandardCharsets.UTF_8))).substring(0, 12);
    }

    private volatile String chosenBind;

    /** 隧道/虚拟网卡（VPN、代理软件的 TUN、容器网桥等）：它们的地址设备访问不到，而且会随代理软件开关变化，绝不能选 */
    static boolean isTunnelName(String name) {
        String n = name == null ? "" : name.toLowerCase();
        return n.startsWith("utun") || n.startsWith("tun") || n.startsWith("tap") || n.startsWith("ppp") || n.startsWith("ipsec") || n.startsWith("vmnet")
                || n.startsWith("docker") || n.startsWith("br-") || n.startsWith("veth") || n.startsWith("awdl") || n.startsWith("llw") || n.startsWith("anpi")
                || n.startsWith("bridge") || n.startsWith("gif") || n.startsWith("stf") || n.startsWith("vboxnet") || n.startsWith("zt") || n.startsWith("tailscale")
                || n.startsWith("wg") || n.startsWith("lo");
    }

    /** 本机物理网卡上的 IPv4 地址（按网卡名排序，en0 优先） */
    static List<String> physicalAddresses() {
        List<String> out = new ArrayList<>();
        try {
            List<NetworkInterface> nis = new ArrayList<>(Collections.list(NetworkInterface.getNetworkInterfaces()));
            nis.sort(Comparator.comparing((NetworkInterface x) -> !x.getName().equals("en0")).thenComparing(NetworkInterface::getName));
            for (NetworkInterface ni : nis) {
                if (!ni.isUp() || ni.isLoopback() || ni.isPointToPoint() || ni.isVirtual() || isTunnelName(ni.getName())) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses()))
                    if (a instanceof Inet4Address && !a.isLinkLocalAddress() && !a.isLoopbackAddress()) out.add(a.getHostAddress());
            }
        } catch (SocketException ignored) { }
        return out;
    }

    private static boolean isLocalAddress(String ip) {
        try { return NetworkInterface.getByInetAddress(InetAddress.getByName(ip)) != null; } catch (Exception e) { return false; }
    }

    /**
     * 设备能连到的本机局域网地址：配置 > 上次选定且仍在本机 > 物理网卡里选一个（排除隧道网卡）。
     * 选定后写进状态文件，重启后沿用——设备上配的就是这个地址，中途换了就等于把代理指到了别处。
     */
    public synchronized String bindAddress() {
        if (!bindOverride.isEmpty()) return bindOverride;
        if (chosenBind != null && isLocalAddress(chosenBind)) return chosenBind;
        if (chosenBind != null) log.warn("上次选定的入口地址 " + chosenBind + " 已不在本机，重新选择（设备上已下发的代理需要重新下发）");
        List<String> cands = physicalAddresses();
        String pick = null;
        try (DatagramSocket s = new DatagramSocket()) {                       // 优先「到设备网段的出口地址」，但必须是物理网卡上的
            s.connect(InetAddress.getByName("172.25.0.1"), 9);
            String a = s.getLocalAddress().getHostAddress();
            if (cands.contains(a)) pick = a;
        } catch (Exception ignored) { }
        if (pick == null && !cands.isEmpty()) pick = cands.get(0);
        if (pick == null) throw new IllegalStateException("找不到这台电脑的局域网地址（可用 callfans.lite.protocol.bind 指定）");
        chosenBind = pick;
        return pick;
    }

    public record Added(String inboundTag, String outboundTag, String bindAddr, int port, Vmess vmess) { }

    /** 添加（幂等：同一条链接重复添加返回已有的入口）。内核没装好会抛 IllegalStateException（带原因）。 */
    public synchronized Added add(String link) throws Exception {
        Vmess v = parse(link);
        if (!installed()) {
            installAsync();
            throw new IllegalStateException(installing ? "Xray 内核正在下载（首次约半分钟），请稍后重试" : "Xray 内核不可用：" + installError);
        }
        String tag = tagOf(link), bind = bindAddress();
        Entry e = entries.get(tag);
        if (e == null || e.proc == null || !e.proc.isAlive()) {
            int port = e != null ? e.port : pickPort(bind);
            e = new Entry(link, tag, port);
            start(e, v, bind);
            entries.put(tag, e);
            saveState();
        }
        return new Added("in-" + tag, "out-" + tag, bind, e.port, v);
    }

    public synchronized boolean remove(String inboundTag, String outboundTag) {
        String tag = inboundTag != null && inboundTag.startsWith("in-") ? inboundTag.substring(3) : outboundTag != null && outboundTag.startsWith("out-") ? outboundTag.substring(4) : "";
        if (inboundTag != null && inboundTag.matches("port-\\d{2,5}")) {        // 保存路径没存 tag 时按入口端口找
            int port = Integer.parseInt(inboundTag.substring(5));
            tag = entries.values().stream().filter(x -> x.port == port).map(x -> x.tag).findFirst().orElse("");
        }
        if (!tag.matches("[0-9a-f]{12}")) return false;
        Entry e = entries.remove(tag);
        if (e == null) return false;
        stop(e);
        try { Files.deleteIfExists(confFile(tag)); } catch (IOException ignored) { }
        saveState();
        return true;
    }

    private Path confFile(String tag) { return home.resolve("runtime/xray/conf/" + tag + ".json"); }

    private void start(Entry e, Vmess v, String bind) throws Exception {
        Path conf = confFile(e.tag); Files.createDirectories(conf.getParent());
        writeSecret(conf, OM.writerWithDefaultPrettyPrinter().writeValueAsString(buildConfig(v, e.tag, bind, e.port)));
        Path logf = home.resolve("logs/xray-" + e.tag + ".log"); Files.createDirectories(logf.getParent());
        ProcessBuilder pb = new ProcessBuilder(binary().toString(), "run", "-config", conf.toString())
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.appendTo(logf.toFile()));
        e.proc = pb.start();
        e.pid = e.proc.pid();
        for (int i = 0; i < 40; i++) {                       // 最多等 8 秒，端口能连上才算起来
            if (!e.proc.isAlive()) break;
            try (Socket s = new Socket()) { s.connect(new InetSocketAddress(bind, e.port), 300); return; } catch (IOException ignored) { }
            Thread.sleep(200);
        }
        boolean alive = e.proc.isAlive();
        stop(e);
        throw new IOException("Xray 没能启动" + (alive ? "（端口 " + e.port + " 没有就绪）" : "（进程已退出）") + "，详情见 " + logf);
    }

    private void stop(Entry e) {
        if (e.proc == null) return;
        e.proc.destroy();
        try { if (!e.proc.waitFor(3, java.util.concurrent.TimeUnit.SECONDS)) e.proc.destroyForcibly(); } catch (InterruptedException ex) { Thread.currentThread().interrupt(); e.proc.destroyForcibly(); }
    }

    /** 上次应用被强杀时遗留的 xray：只杀「pid 对得上、且命令行里是我们这条配置文件」的进程，绝不按名字乱杀 */
    private void killOrphan(long pid, String tag) {
        if (pid <= 0) return;
        ProcessHandle.of(pid).filter(ProcessHandle::isAlive).ifPresent(h -> {
            String cmd = h.info().commandLine().orElse("");
            if (cmd.contains("xray") && cmd.contains(confFile(tag).toString())) {
                log.info("清理上次遗留的 Xray 进程 pid=" + pid);
                h.destroy();
                try { Thread.sleep(500); } catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
                if (h.isAlive()) h.destroyForcibly();
            }
        });
    }

    private int pickPort(String bind) throws IOException {
        Set<Integer> used = new HashSet<>(); entries.values().forEach(x -> used.add(x.port));
        for (int p = 35000; p < 36000; p++) {
            if (used.contains(p)) continue;
            try (ServerSocket s = new ServerSocket()) { s.bind(new InetSocketAddress(bind, p)); return p; } catch (IOException ignored) { }
        }
        throw new IOException("35000–35999 里没有空闲端口");
    }

    /** 含凭据的文件：先以 0600 创建再写入（不留「先 644 再收紧」的窗口）；不支持 POSIX 权限的系统（Windows）退回普通写入 */
    private static void writeSecret(Path p, String content) throws IOException {
        Files.deleteIfExists(p);
        try { Files.createFile(p, java.nio.file.attribute.PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"))); }
        catch (UnsupportedOperationException ex) { Files.createFile(p); }
        Files.writeString(p, content, StandardCharsets.UTF_8);
    }

    private static void restrict(Path p) {
        try { Files.setPosixFilePermissions(p, PosixFilePermissions.fromString("rw-------")); } catch (Exception ignored) { }
    }

    // ------------------------------------------------------------------ 状态落盘 / 恢复

    private Path stateFile() { return home.resolve("config/protocol-state.json"); }

    private synchronized void saveState() {
        try {
            ObjectNode r = OM.createObjectNode();
            if (chosenBind != null) r.put("bind", chosenBind);
            ArrayNode a = r.putArray("entries");
            for (Entry e : entries.values()) a.addObject().put("link", e.link).put("port", e.port).put("pid", e.pid);
            Files.createDirectories(stateFile().getParent());
            writeSecret(stateFile(), OM.writeValueAsString(r));
        } catch (Exception e) { log.warn("保存 VMess 状态失败：" + e.getMessage()); }
    }

    @PostConstruct
    void restore() {
        Thread t = new Thread(() -> {
            try {
                if (!Files.isRegularFile(stateFile())) return;
                JsonNode r = OM.readTree(stateFile().toFile());
                if (r.hasNonNull("bind")) chosenBind = r.get("bind").asText();
                if (!r.has("entries") || r.get("entries").isEmpty()) return;
                if (!installed()) { installAsync(); for (int i = 0; i < 300 && !installed() && installing; i++) Thread.sleep(1000); }
                if (!installed()) return;
                String bind = bindAddress();
                for (JsonNode n : r.get("entries")) {
                    try {
                        String link = n.get("link").asText();
                        Entry e = new Entry(link, tagOf(link), n.get("port").asInt());
                        killOrphan(n.path("pid").asLong(0), e.tag);
                        start(e, parse(link), bind);
                        entries.put(e.tag, e);
                        log.info("已恢复 VMess 入口 socks5://" + bind + ":" + e.port);
                    } catch (Exception ex) { log.warn("恢复 VMess 入口失败：" + ex.getMessage()); }
                }
                saveState();   // 把新进程号写回去，下次异常退出后才能认出并清理遗留进程
            } catch (Exception ex) { log.warn("恢复 VMess 状态失败：" + ex.getMessage()); }
        }, "xray-restore");
        t.setDaemon(true); t.start();
    }

    @PreDestroy
    void shutdown() { entries.values().forEach(this::stop); }
}

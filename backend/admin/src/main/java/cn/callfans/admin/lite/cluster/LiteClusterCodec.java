package cn.callfans.admin.lite.cluster;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/**
 * 节点邀请串与公共小工具。邀请串形如 {@code CFC1.<base64url(JSON)>}：
 * 节点 id、节点名、一次性邀请码、节点 https 地址列表、证书 DER 的 SHA-256 指纹。
 * 与团队邀请串 {@code CFT1.} 分开，旧版本不会误解析。
 */
public final class LiteClusterCodec {
    public static final String PREFIX = "CFC1.";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final SecureRandom RND = new SecureRandom();
    /** 邀请码字符集：去掉容易混淆的 0/O/1/I/L，32 个字符，8 位约 40 bit 熵。 */
    private static final char[] CODE_CHARS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789".toCharArray();

    private LiteClusterCodec() { }

    public record NodeInfo(String nodeId, String name, List<String> urls, String fingerprint) { }

    public record NodeInvite(String nodeName, String nodeId, String code, List<String> urls, String fingerprint) { }

    public static String encode(NodeInvite inv) {
        try {
            var n = JSON.createObjectNode();
            n.put("v", 1);
            n.put("t", "node");
            n.put("id", inv.nodeId());
            n.put("n", inv.nodeName() == null ? "" : inv.nodeName());
            n.put("c", inv.code());
            var arr = n.putArray("u");
            for (String u : inv.urls()) arr.add(u);
            n.put("f", inv.fingerprint());
            return PREFIX + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(JSON.writeValueAsBytes(n));
        } catch (Exception e) {
            throw new IllegalStateException("生成节点邀请串失败：" + e.getMessage(), e);
        }
    }

    public static NodeInvite decode(String raw) {
        if (raw == null) throw new IllegalArgumentException("请粘贴节点提供的集群邀请串");
        String s = raw.trim().replaceAll("\\s+", "");
        if (!s.startsWith(PREFIX)) throw new IllegalArgumentException("集群邀请串格式不正确（应以 " + PREFIX + " 开头）");
        JsonNode n;
        try {
            n = JSON.readTree(java.util.Base64.getUrlDecoder().decode(s.substring(PREFIX.length())));
        } catch (Exception e) {
            throw new IllegalArgumentException("集群邀请串格式不正确（内容已损坏或被截断）");
        }
        String nodeId = n.path("id").asText("").trim();
        String code = n.path("c").asText("").trim();
        String fp = n.path("f").asText("").trim().toLowerCase();
        String name = n.path("n").asText("");
        if (nodeId.isEmpty() || nodeId.length() > 64) throw new IllegalArgumentException("邀请串里缺少节点标识");
        if (code.isEmpty() || code.length() > 64) throw new IllegalArgumentException("邀请串里缺少邀请码");
        if (!fp.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("邀请串里缺少节点证书指纹");
        List<String> urls = new ArrayList<>();
        for (JsonNode u : n.path("u")) {
            String url = u.asText("").trim();
            if (url.startsWith("https://") && url.length() <= 200) urls.add(url.endsWith("/") ? url.substring(0, url.length() - 1) : url);
        }
        if (urls.isEmpty()) throw new IllegalArgumentException("邀请串里缺少节点地址");
        return new NodeInvite(name, nodeId, code, List.copyOf(urls), fp);
    }

    public static String sha256Hex(String s) {
        return sha256Hex(s == null ? new byte[0] : s.getBytes(StandardCharsets.UTF_8));
    }

    public static String sha256Hex(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public static String sha256(String s) { return sha256Hex(s); }

    public static String randomCode(int len) {
        char[] out = new char[len];
        for (int i = 0; i < len; i++) out[i] = CODE_CHARS[RND.nextInt(CODE_CHARS.length)];
        return new String(out);
    }

    public static String randomToken() {
        byte[] b = new byte[32];
        RND.nextBytes(b);
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    public static NodeInfo nodeInfo(JsonNode n) {
        if (n == null || !n.isObject()) return null;
        String id = n.path("nodeId").asText("").trim();
        if (id.isEmpty() || id.length() > 64) return null;
        String name = n.path("name").asText("");
        String fp = n.path("fingerprint").asText("").trim().toLowerCase();
        if (!fp.matches("[0-9a-f]{64}")) return null;
        List<String> urls = new ArrayList<>();
        for (JsonNode u : n.path("urls")) {
            String url = u.asText("").trim();
            if (url.startsWith("https://") && url.length() <= 200) urls.add(url.endsWith("/") ? url.substring(0, url.length() - 1) : url);
        }
        if (urls.isEmpty()) return null;
        return new NodeInfo(id, name, List.copyOf(urls), fp);
    }

    public static com.fasterxml.jackson.databind.node.ObjectNode nodeJson(NodeInfo info) {
        var n = JSON.createObjectNode();
        n.put("nodeId", info.nodeId());
        n.put("name", info.name() == null ? "" : info.name());
        var arr = n.putArray("urls");
        for (String u : info.urls()) arr.add(u);
        n.put("fingerprint", info.fingerprint());
        return n;
    }

    public static ObjectMapper json() { return JSON; }
}

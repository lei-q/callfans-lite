package cn.callfans.admin.lite.cluster;

import cn.callfans.admin.lite.team.LiteTeamCodec;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;

/**
 * 节点邀请串与公共小工具。邀请串形如 {@code CFC1.<base64url(JSON)>}：
 * 节点 id、节点名、一次性邀请码、节点 https 地址列表、证书 DER 的 SHA-256 指纹。
 * 与团队邀请串 {@code CFT1.} 分开，旧版本不会误解析。
 */
public final class LiteClusterCodec {
    public static final String PREFIX = "CFC1.";
    private static final ObjectMapper JSON = new ObjectMapper();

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

    public static String sha256(String s) { return LiteTeamCodec.sha256Hex(s); }
    public static String randomCode(int len) { return LiteTeamCodec.randomCode(len); }
    public static String randomToken() { return LiteTeamCodec.randomToken(); }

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

package cn.callfans.admin.lite.team;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;

/**
 * 团队邀请串的编解码与随机令牌工具。
 * <p>
 * 邀请串形如 {@code CFT1.<base64url(JSON)>}，JSON 里带团队名、一次性邀请码、主机地址（https）和主机证书指纹。
 * 成员端拿到邀请串就能直接连主机，不需要先知道主机 IP；指纹用来校验主机自签证书（防中间人）。
 */
public final class LiteTeamCodec {
    public static final String PREFIX = "CFT1.";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final SecureRandom RND = new SecureRandom();
    /** 邀请码字符集：去掉容易混淆的 0/O/1/I/L，32 个字符，8 位约 40 bit 熵。 */
    private static final char[] CODE_CHARS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789".toCharArray();

    private LiteTeamCodec() { }

    public record Invite(String teamName, String code, List<String> urls, String fingerprint) { }

    public static String encode(Invite inv) {
        try {
            var node = JSON.createObjectNode();
            node.put("v", 1);
            node.put("n", inv.teamName() == null ? "" : inv.teamName());
            node.put("c", inv.code());
            var arr = node.putArray("u");
            for (String u : inv.urls()) arr.add(u);
            node.put("f", inv.fingerprint());
            String b64 = Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(JSON.writeValueAsBytes(node));
            return PREFIX + b64;
        } catch (Exception e) {
            throw new IllegalStateException("生成邀请串失败：" + e.getMessage(), e);
        }
    }

    /** 解析邀请串；格式不对抛 {@link IllegalArgumentException}（直接给用户看中文原因）。 */
    public static Invite decode(String raw) {
        if (raw == null) throw new IllegalArgumentException("请粘贴主机提供的邀请串");
        String s = raw.trim().replaceAll("\\s+", "");
        if (!s.startsWith(PREFIX)) throw new IllegalArgumentException("邀请串格式不正确（应以 " + PREFIX + " 开头）");
        JsonNode n;
        try {
            byte[] bytes = Base64.getUrlDecoder().decode(s.substring(PREFIX.length()));
            n = JSON.readTree(bytes);
        } catch (Exception e) {
            throw new IllegalArgumentException("邀请串格式不正确（内容已损坏或被截断）");
        }
        String code = n.path("c").asText("").trim();
        String fp = n.path("f").asText("").trim().toLowerCase();
        String name = n.path("n").asText("");
        if (code.isEmpty() || code.length() > 64) throw new IllegalArgumentException("邀请串里缺少邀请码");
        if (!fp.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("邀请串里缺少主机证书指纹");
        List<String> urls = new ArrayList<>();
        for (JsonNode u : n.path("u")) {
            String url = u.asText("").trim();
            if (url.startsWith("https://") && url.length() <= 200) urls.add(url.endsWith("/") ? url.substring(0, url.length() - 1) : url);
        }
        if (urls.isEmpty()) throw new IllegalArgumentException("邀请串里缺少主机地址");
        return new Invite(name, code, List.copyOf(urls), fp);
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

    public static String randomCode(int len) {
        char[] out = new char[len];
        for (int i = 0; i < len; i++) out[i] = CODE_CHARS[RND.nextInt(CODE_CHARS.length)];
        return new String(out);
    }

    /** 成员令牌：32 字节随机，base64url 无填充（43 字符）。 */
    public static String randomToken() {
        byte[] b = new byte[32];
        RND.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }
}

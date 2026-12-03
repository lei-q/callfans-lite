package cn.callfans.ingest.server.infra;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * ID / 指纹 / 摘要 计算工具
 * 技术设计 §2：幂等 fingerprint = sha256(join(sorted(eventIds), ","))；
 * 事件 ID 本身就是 SHA-256 hex 内容。
 */
public final class IdHash {

    private IdHash() {}

    /**
     * SHA-256 hex 输出（小写）
     */
    public static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            return bytesToHexLower(digest);
        } catch (Exception e) {
            throw new RuntimeException("SHA-256 不可用", e);
        }
    }

    /**
     * 批次幂等指纹：sha256(join(sorted(eventIds), ","))
     */
    public static String batchFingerprint(List<String> eventIds) {
        if (eventIds == null || eventIds.isEmpty()) {
            return "";
        }
        List<String> sorted = new ArrayList<>(eventIds);
        Collections.sort(sorted);
        return sha256Hex(String.join(",", sorted));
    }

    /**
     * byte → 小写 hex 字符串
     */
    public static String bytesToHexLower(byte[] bytes) {
        if (bytes == null) return "";
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b & 0xff));
        }
        return sb.toString();
    }

    /** UUIDv4 → 去掉连字符的 32 位小写 hex（用作 batchId） */
    public static String uuidNoDash() {
        return java.util.UUID.randomUUID().toString().replace("-", "");
    }
}

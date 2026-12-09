package cn.callfans.admin.lite.platform.notify;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/**
 * 本机密文存储：AES-256-GCM，密文格式 {@code v1:base64(iv||ct)}。
 * 密钥是本机随机生成的 32 字节，保存在 {@code <callfans.home>/config/notify.key}（权限 600），首次使用时创建；不进数据库、不进代码。
 */
@Component
public class NotifySecretCipher {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String PREFIX = "v1:";
    private static final String DOT = "••••";

    private final Path keyFile;
    private volatile SecretKey key;

    public NotifySecretCipher(@Value("${callfans.home:${user.home}/.callfans}") String home) {
        this.keyFile = Path.of(home, "config", "notify.key");
    }

    public String encrypt(String plain) {
        try {
            byte[] iv = new byte[12];
            RANDOM.nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key(), new GCMParameterSpec(128, iv));
            byte[] ct = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] all = new byte[iv.length + ct.length];
            System.arraycopy(iv, 0, all, 0, iv.length);
            System.arraycopy(ct, 0, all, iv.length, ct.length);
            return PREFIX + Base64.getEncoder().encodeToString(all);
        } catch (Exception e) {
            throw new NotifyBizException(NotifyBizException.UNKNOWN, "加密失败：" + e.getClass().getSimpleName());
        }
    }

    public String decrypt(String enc) {
        try {
            if (enc == null || !enc.startsWith(PREFIX)) throw new IllegalArgumentException("格式不对");
            byte[] all = Base64.getDecoder().decode(enc.substring(PREFIX.length()));
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, all, 0, 12));
            return new String(c.doFinal(all, 12, all.length - 12), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new NotifyBizException(NotifyBizException.UNKNOWN, "解密失败（本机密钥可能已变化），请重新填写该渠道的 Webhook 地址");
        }
    }

    public static String hash(String plain) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(plain.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** 展示用掩码：只保留域名和末 4 位。 */
    public static String mask(String url) {
        if (url == null || url.isBlank()) return "";
        String s = url.trim();
        int schemeEnd = s.indexOf("://");
        int hostEnd = schemeEnd < 0 ? -1 : s.indexOf('/', schemeEnd + 3);
        String head = hostEnd < 0 ? "" : s.substring(0, hostEnd);
        String tail = s.length() > 8 ? s.substring(s.length() - 4) : "";
        return head + "/" + DOT + tail;
    }

    /** 通用密文掩码：只给出「已配置」+ 末 4 位（太短则不给）。 */
    public static String maskSecret(String plain) {
        if (plain == null || plain.isEmpty()) return "";
        return plain.length() > 8 ? DOT + plain.substring(plain.length() - 4) : DOT;
    }

    private SecretKey key() throws IOException {
        SecretKey k = key;
        if (k != null) return k;
        synchronized (this) {
            if (key != null) return key;
            byte[] raw;
            if (Files.exists(keyFile)) {
                raw = Base64.getDecoder().decode(Files.readString(keyFile, StandardCharsets.UTF_8).trim());
            } else {
                raw = new byte[32];
                RANDOM.nextBytes(raw);
                Files.createDirectories(keyFile.getParent());
                try {
                    Files.createFile(keyFile, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
                } catch (UnsupportedOperationException e) {
                    Files.createFile(keyFile);
                }
                Files.writeString(keyFile, Base64.getEncoder().encodeToString(raw), StandardCharsets.UTF_8, StandardOpenOption.TRUNCATE_EXISTING);
            }
            if (raw.length != 32) throw new IOException("notify.key 长度不对");
            key = new SecretKeySpec(raw, "AES");
            return key;
        }
    }
}

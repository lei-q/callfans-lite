package cn.callfans.ingest.server.infra;

import cn.callfans.ingest.server.config.IngestProperties;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * AES-256-GCM 加解密工具（infrastructure）
 *
 * <p>格式约定：[1B 版本][12B IV][N 密文][16B Tag] — GCM Tag 固定 128 位</p>
 *
 * <p>输出 / 输入均为 Base64 编码字符串。密钥从 {@link IngestProperties.Security#aesKeyB64} 注入，
 * 建议通过环境变量 {@code RX_AES_KEY_B64} 提供；密钥长度必须 32 字节（AES-256）。</p>
 *
 * <p>v0.2 语义：客户端可选择加密或明文，由 {@code rx.security.aes-enabled} 开关控制服务端是否强制要求密文。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AesGcmCipher {

    /** 当前版本号（格式的第一个字节） */
    public static final byte VERSION = 0x01;

    /** GCM IV 长度（12 字节，NIST 推荐） */
    public static final int IV_LEN = 12;

    /** GCM Tag 长度（16 字节 = 128 位） */
    public static final int TAG_LEN = 16;

    private static final String TRANSFORMATION = "AES/GCM/NoPadding";

    private final IngestProperties properties;

    private SecretKeySpec secretKey;
    private SecureRandom secureRandom = new SecureRandom();

    @PostConstruct
    public void init() {
        String keyB64 = properties.getSecurity().getAesKeyB64();
        if (keyB64 == null || keyB64.isBlank()) {
            log.warn("[AesGcmCipher] rx.security.aes-key-b64 未配置，加密功能将不可用。" +
                    "客户端可提交明文；若后续开启 aes-enabled=true 请先注入密钥。");
            secretKey = null;
            return;
        }
        byte[] keyBytes = Base64.getDecoder().decode(keyB64.trim());
        if (keyBytes.length != 32) {
            throw new IllegalStateException("AES-256 密钥必须是 32 字节 Base64，实际 " + keyBytes.length + " 字节");
        }
        this.secretKey = new SecretKeySpec(keyBytes, "AES");
        log.info("[AesGcmCipher] 初始化完成，密钥长度 32 字节，aes-enabled={}", properties.getSecurity().isAesEnabled());
    }

    /**
     * 加密
     *
     * @param plain 明文字符串（UTF-8）
     * @return Base64 密文（[1B ver][12B IV][N 密文][16B Tag] 整体 base64）；密钥未配置时返回 null
     */
    public String encrypt(String plain) {
        if (secretKey == null || plain == null) {
            return null;
        }
        try {
            byte[] iv = new byte[IV_LEN];
            secureRandom.nextBytes(iv);

            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            GCMParameterSpec gcmSpec = new GCMParameterSpec(TAG_LEN * 8, iv);
            cipher.init(Cipher.ENCRYPT_MODE, secretKey, gcmSpec);

            byte[] cipherAndTag = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));

            ByteBuffer out = ByteBuffer.allocate(1 + IV_LEN + cipherAndTag.length);
            out.put(VERSION);
            out.put(iv);
            out.put(cipherAndTag);

            return Base64.getEncoder().encodeToString(out.array());
        } catch (Exception e) {
            log.error("[AesGcmCipher] 加密失败", e);
            return null;
        }
    }

    /**
     * 解密
     *
     * @param cipherB64 Base64 密文（{@link #encrypt} 输出）
     * @return 明文字符串；格式/密钥错误时返回 null
     */
    public String decrypt(String cipherB64) {
        if (secretKey == null || cipherB64 == null) {
            return null;
        }
        try {
            byte[] raw = Base64.getDecoder().decode(cipherB64.trim());
            if (raw.length < 1 + IV_LEN + TAG_LEN + 1) {
                log.warn("[AesGcmCipher] 密文长度异常：{} bytes", raw.length);
                return null;
            }

            ByteBuffer buf = ByteBuffer.wrap(raw);
            byte version = buf.get();
            if (version != VERSION) {
                log.warn("[AesGcmCipher] 不支持的密文版本：{}", version);
                return null;
            }
            byte[] iv = new byte[IV_LEN];
            buf.get(iv);
            byte[] cipherAndTag = new byte[buf.remaining()];
            buf.get(cipherAndTag);

            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            GCMParameterSpec gcmSpec = new GCMParameterSpec(TAG_LEN * 8, iv);
            cipher.init(Cipher.DECRYPT_MODE, secretKey, gcmSpec);

            byte[] plain = cipher.doFinal(cipherAndTag);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (Exception e) {
            log.warn("[AesGcmCipher] 解密失败：{}", e.getMessage());
            return null;
        }
    }

    /** 密钥是否就绪 */
    public boolean isAvailable() {
        return secretKey != null;
    }
}

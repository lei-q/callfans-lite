package cn.callfans.framework.cache.lite;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;

/**
 * Lite 模式下为每台机器生成自己的令牌签名密钥（{@code token.secret}），替换配置文件里写死的默认值。
 * 密钥保存在 {@code <callfans.home>/config/token.secret}（0600，只含这一行），首次启动生成，之后复用——这样重启后已登录的令牌仍有效。
 * 只在 {@code callfans.lite.generate-secrets=true} 时生效；显式设置了环境变量 TOKEN_SECRET 则以环境变量为准。
 */
public class LiteSecretEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {
    @Override
    public int getOrder() { return ConfigDataEnvironmentPostProcessor.ORDER + 11; }

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment env, SpringApplication app) {
        if (!"true".equalsIgnoreCase(env.getProperty("callfans.lite.generate-secrets", "false"))) return;
        if (System.getenv("TOKEN_SECRET") != null) return;
        Path home = Paths.get(env.getProperty("callfans.home", System.getProperty("user.home") + "/.callfans"));
        Path file = home.resolve("config").resolve("token.secret");
        try {
            String secret;
            if (Files.isRegularFile(file) && !(secret = Files.readString(file, StandardCharsets.UTF_8).trim()).isEmpty()) {
                // 已有
            } else {
                byte[] b = new byte[48];
                new SecureRandom().nextBytes(b);
                secret = Base64.getUrlEncoder().withoutPadding().encodeToString(b);
                Files.createDirectories(file.getParent());
                try {
                    Files.createFile(file, java.nio.file.attribute.PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
                } catch (UnsupportedOperationException e) {
                    Files.createFile(file);
                }
                Files.writeString(file, secret + "\n", StandardCharsets.UTF_8);
            }
            // 设备数据加密密钥（16 位十六进制，AES-128）：同样每台机器各自生成
            Path keyFile = home.resolve("config").resolve("data.key");
            String dataKey;
            if (Files.isRegularFile(keyFile) && !(dataKey = Files.readString(keyFile, StandardCharsets.UTF_8).trim()).isEmpty()) {
                // 已有
            } else {
                byte[] k = new byte[8];
                new SecureRandom().nextBytes(k);
                dataKey = java.util.HexFormat.of().formatHex(k);
                try {
                    Files.createFile(keyFile, java.nio.file.attribute.PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
                } catch (UnsupportedOperationException e) {
                    Files.createFile(keyFile);
                }
                Files.writeString(keyFile, dataKey + "\n", StandardCharsets.UTF_8);
            }
            env.getPropertySources().addFirst(new MapPropertySource("callfansLiteSecrets", Map.of("token.secret", secret, "mobile.data.encryptKey", dataKey)));
        } catch (IOException e) {
            throw new IllegalStateException("无法读取或生成令牌密钥文件：" + file + "（" + e.getMessage() + "）", e);
        }
    }
}

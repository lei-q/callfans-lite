package cn.callfans.framework.cloud;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Set;

/**
 * 云机平台配置：{@code <callfans.home>/config/cloud.json}（权限 0600，只有当前用户能读）。
 * 里面有开放平台的 AK/SK，所以：不进安装包、不进默认配置、读写日志都不带取值。
 */
public class CloudConfigStore {
    public static final String SECRET_MASK = "******";
    private static final ObjectMapper JSON = new ObjectMapper();

    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class Config {
        /** 开放平台地址，空则用默认 https://openapi.vmaos.com */
        public String baseUrl;
        public String accessKey;
        public String secretKey;
        /** 是否开启云机 ADB 通道（隧道 + 保活任务） */
        public boolean adbEnabled = false;

        public boolean hasCredentials() {
            return accessKey != null && !accessKey.isBlank() && secretKey != null && !secretKey.isBlank();
        }
    }

    public enum State { MISSING, OK, INSECURE, CORRUPT }

    public record Loaded(State state, Config config) { }

    private final Path file;

    public CloudConfigStore(Path home) { this.file = home.resolve("config").resolve("cloud.json"); }

    public Path file() { return file; }

    private static boolean posix() { return java.nio.file.FileSystems.getDefault().supportedFileAttributeViews().contains("posix"); }

    public Loaded load() {
        if (!Files.exists(file)) return new Loaded(State.MISSING, new Config());
        try {
            if (posix()) {
                Set<PosixFilePermission> p = Files.getPosixFilePermissions(file);
                if (p.stream().anyMatch(x -> x.name().startsWith("GROUP") || x.name().startsWith("OTHERS")))
                    return new Loaded(State.INSECURE, new Config());
            }
            return new Loaded(State.OK, JSON.readValue(Files.readAllBytes(file), Config.class));
        } catch (IOException | RuntimeException e) {
            return new Loaded(State.CORRUPT, new Config());
        }
    }

    /** 先写临时文件（0600）再原子替换，崩溃时不会留下半截文件或宽权限文件。 */
    public void save(Config c) throws IOException {
        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling("cloud." + ProcessHandle.current().pid() + ".tmp");
        if (posix()) {
            Files.deleteIfExists(tmp);
            Files.createFile(tmp, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        }
        Files.write(tmp, JSON.writerWithDefaultPrettyPrinter().writeValueAsBytes(c));
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }
}

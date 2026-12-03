package cn.callfans.framework.runtime;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Set;

/**
 * runtime.json 的读写：目录 0700、文件 0600；权限过宽（组/其他人有任何权限）拒绝使用；写入先写临时文件再原子替换。
 * 不记录文件内容，日志里只出现路径和异常类型。
 */
public class RuntimeConfigStore {
    public enum State { OK, MISSING, INSECURE, CORRUPT }

    public record Loaded(State state, RuntimeConfig config) {}

    public static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .configure(SerializationFeature.INDENT_OUTPUT, true);

    private final Path file;

    public RuntimeConfigStore(Path home) {
        this.file = home.resolve("config").resolve("runtime.json");
    }

    public Path file() { return file; }

    /** 读取；除 OK 外 config 一律为标准模式默认值，调用方据 state 决定是否提示。绝不抛异常。 */
    public Loaded load() {
        if (!Files.isRegularFile(file)) return new Loaded(State.MISSING, new RuntimeConfig());
        if (!ownerOnly(file)) return new Loaded(State.INSECURE, new RuntimeConfig());
        try {
            RuntimeConfig c = MAPPER.readValue(Files.readString(file, StandardCharsets.UTF_8), RuntimeConfig.class);
            if (c == null) return new Loaded(State.CORRUPT, new RuntimeConfig());
            return new Loaded(State.OK, normalize(c));
        } catch (Exception e) {
            return new Loaded(State.CORRUPT, new RuntimeConfig());
        }
    }

    /** JSON 里缺少的段落补默认值，避免 NPE。 */
    static RuntimeConfig normalize(RuntimeConfig c) {
        if (c.cache == null) c.cache = new RuntimeConfig.Cache();
        if (c.job == null) c.job = new RuntimeConfig.Job();
        if (c.storage == null) c.storage = new RuntimeConfig.Storage();
        if (c.db == null) c.db = new RuntimeConfig.Db();
        if (c.db.dbNames == null) c.db.dbNames = RuntimeConfig.Db.defaultDbNames();
        if (c.cache.mode == null) c.cache.mode = "local";
        if (c.job.mode == null) c.job.mode = "local";
        if (c.storage.mode == null) c.storage.mode = "local";
        if (c.db.mode == null) c.db.mode = "sqlite";
        if (c.previous != null) { c.previous = normalize(c.previous); c.previous.previous = null; c.previous.lastApplied = null; }
        if (c.lastApplied != null) { c.lastApplied = normalize(c.lastApplied); c.lastApplied.previous = null; c.lastApplied.lastApplied = null; }
        return c;
    }

    /** 原子写入：临时文件（0600）写完后改名覆盖；失败抛 IOException，不会留下半截的 runtime.json。 */
    public void save(RuntimeConfig c) throws IOException {
        Path dir = file.getParent();
        if (!Files.isDirectory(dir)) {
            try {
                Files.createDirectories(dir, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
            } catch (UnsupportedOperationException e) {
                Files.createDirectories(dir);
            }
        }
        c.schemaVersion = RuntimeConfig.SCHEMA_VERSION;
        byte[] bytes = MAPPER.writeValueAsBytes(c);
        Path tmp = Files.createTempFile(dir, "runtime", ".tmp", tempAttrs());
        try {
            Files.write(tmp, bytes);
            restrict(tmp);
            try {
                Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
            restrict(file);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private static java.nio.file.attribute.FileAttribute<?>[] tempAttrs() {
        try {
            return new java.nio.file.attribute.FileAttribute<?>[]{PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"))};
        } catch (UnsupportedOperationException e) {
            return new java.nio.file.attribute.FileAttribute<?>[0];
        }
    }

    private static void restrict(Path p) {
        try {
            Files.setPosixFilePermissions(p, PosixFilePermissions.fromString("rw-------"));
        } catch (UnsupportedOperationException | IOException ignored) {
            // Windows：沿用用户目录的 ACL
        }
    }

    /** POSIX 系统上要求组和其他人没有任何权限；没有 POSIX 权限的系统（Windows）沿用用户目录的 ACL。 */
    static boolean ownerOnly(Path p) {
        try {
            Set<PosixFilePermission> perms = Files.getPosixFilePermissions(p);
            return perms.stream().noneMatch(x -> x.name().startsWith("GROUP_") || x.name().startsWith("OTHERS_"));
        } catch (UnsupportedOperationException e) {
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}

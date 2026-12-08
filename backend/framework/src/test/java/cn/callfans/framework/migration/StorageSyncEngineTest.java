package cn.callfans.framework.migration;

import cn.callfans.framework.migration.StorageSyncEngine.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** 存储同步引擎（内存对象存储，不依赖真实 MinIO；真实联调见 docs/MIGRATION-PLAN.md §13）。 */
class StorageSyncEngineTest {
    static class MemStore implements ObjectStore {
        final Map<String, Map<String, byte[]>> buckets = new TreeMap<>();
        final Map<String, String> sha = new HashMap<>();
        int puts, makes;
        @Override public boolean bucketExists(String b) { return buckets.containsKey(b); }
        @Override public void makeBucket(String b) { makes++; buckets.put(b, new TreeMap<>()); }
        @Override public Stat stat(String b, String k) {
            byte[] v = buckets.getOrDefault(b, Map.of()).get(k);
            return v == null ? null : new Stat(v.length, "x", sha.get(b + "/" + k));
        }
        @Override public void put(String b, String k, Path f, long size, String s) throws java.io.IOException {
            puts++; buckets.get(b).put(k, Files.readAllBytes(f)); sha.put(b + "/" + k, s);
        }
        @Override public InputStream get(String b, String k) { return new ByteArrayInputStream(buckets.get(b).get(k)); }
        @Override public Map<String, Long> list(String b) {
            Map<String, Long> m = new TreeMap<>();
            buckets.getOrDefault(b, Map.of()).forEach((k, v) -> m.put(k, (long) v.length));
            return m;
        }
    }

    @TempDir Path dir;
    MemStore store;
    Config cfg;

    @BeforeEach
    void setUp() throws Exception {
        store = new MemStore();
        cfg = new Config();
        cfg.source = dir;
        write("social-media", "social/oss/view/a.png", "AAAA");
        write("social-media", "b.txt", "bbbb");
        write("task-documents-bucket", "RPA_DOC_任务过程记录_1.md", "# 记录");
        write("task-documents-bucket", ".upload-123.tmp", "half");     // 应被忽略
        write("task-documents-bucket", ".DS_Store", "x");              // 应被忽略
    }

    private void write(String bucket, String key, String text) throws Exception {
        Path p = dir.resolve(bucket).resolve(key);
        Files.createDirectories(p.getParent());
        Files.writeString(p, text, StandardCharsets.UTF_8);
    }

    private StorageSyncEngine engine() { return new StorageSyncEngine(cfg, store, null); }

    @Test
    void precheckIsReadOnlyAndSkipsTempFiles() {
        Report r = engine().preCheck();
        assertTrue(r.ok(), r.errors.toString());
        assertEquals(0, store.makes, "预检不能建桶");
        assertEquals(0, store.puts);
        assertEquals(2L, r.localObjects.get("social-media"));
        assertEquals(1L, r.localObjects.get("task-documents-bucket"), ".upload-*.tmp 与 .DS_Store 不算对象");
    }

    @Test
    void syncUploadsAllWithSameNamesAndSecondRunSkipsEverything() {
        Report r1 = engine().sync();
        assertTrue(r1.ok(), r1.failed + "" + r1.errors);
        assertEquals(3, store.puts);
        assertArrayEquals("AAAA".getBytes(StandardCharsets.UTF_8), store.buckets.get("social-media").get("social/oss/view/a.png"));
        assertTrue(store.buckets.get("task-documents-bucket").containsKey("RPA_DOC_任务过程记录_1.md"), "对象名原样，不改名");

        Report r2 = engine().sync();
        assertTrue(r2.ok());
        assertEquals(3, store.puts, "第二次不应再上传");
        assertEquals(2L, r2.skipped.get("social-media"));
        assertEquals(0L, r2.transferred.get("social-media"));
    }

    @Test
    void incrementalSyncOnlyUploadsNewFiles() throws Exception {
        engine().sync();
        write("social-media", "new.png", "NEW");
        Report r = engine().sync();
        assertTrue(r.ok());
        assertEquals(4, store.puts);
        assertEquals(1L, r.transferred.get("social-media"));
    }

    @Test
    void differentExistingObjectIsConflictAndNotOverwrittenUnlessAsked() throws Exception {
        engine().sync();
        write("social-media", "b.txt", "BBBB");   // 本地改了（大小相同、内容不同）
        Report r = engine().sync();
        assertFalse(r.ok());
        assertEquals(1, r.conflicts.size());
        assertArrayEquals("bbbb".getBytes(StandardCharsets.UTF_8), store.buckets.get("social-media").get("b.txt"), "默认不覆盖");

        cfg.overwrite = true;
        Report r2 = engine().sync();
        assertTrue(r2.ok());
        assertArrayEquals("BBBB".getBytes(StandardCharsets.UTF_8), store.buckets.get("social-media").get("b.txt"));
    }

    @Test
    void bucketPrefixMapsBucketNames() {
        cfg.bucketPrefix = "cf";
        assertTrue(engine().sync().ok());
        assertTrue(store.buckets.containsKey("cf-social-media"));
        assertFalse(store.buckets.containsKey("social-media"));
        assertEquals("cf-x", StorageSyncEngine.remoteBucket("cf", "x"));
        assertEquals("x", StorageSyncEngine.remoteBucket("", "x"));
    }

    @Test
    void verifyPassesThenDetectsTamperedSameSizeContentAndMissingObject() {
        engine().sync();
        cfg.verifyAll = true;
        assertTrue(engine().verify().ok());

        store.buckets.get("social-media").put("b.txt", "XXXX".getBytes(StandardCharsets.UTF_8));   // 同样 4 字节，只有哈希能发现
        store.buckets.get("task-documents-bucket").remove("RPA_DOC_任务过程记录_1.md");
        Report r = engine().verify();
        assertFalse(r.ok());
        assertEquals("内容 SHA-256 不一致", r.mismatches.get("social-media/b.txt"));
        assertEquals("远端缺失", r.mismatches.get("task-documents-bucket/RPA_DOC_任务过程记录_1.md"));
    }

    @Test
    void pullRestoresMissingFilesAndRefusesPathTraversal() throws Exception {
        engine().sync();
        store.buckets.get("social-media").put("fromRemote.png", "R".getBytes(StandardCharsets.UTF_8));
        store.buckets.get("social-media").put("../escape.txt", "bad".getBytes(StandardCharsets.UTF_8));
        Files.delete(dir.resolve("social-media/b.txt"));

        Report r = engine().pull();
        assertEquals("R", Files.readString(dir.resolve("social-media/fromRemote.png")));
        assertEquals("bbbb", Files.readString(dir.resolve("social-media/b.txt")), "本地缺失的被拉回");
        assertFalse(Files.exists(dir.resolve("escape.txt")), "路径穿越对象不能写到桶外");
        assertEquals(1, r.failed.size());
    }

    @Test
    void errorCategoryNeverLeaksMessage() {
        String c = StorageSyncEngine.category(new RuntimeException("secret=abc http://user:pw@host"));
        assertFalse(c.contains("secret") || c.contains("pw@"));
    }
}

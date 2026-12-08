package com.gy.oss;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** MinIO 模式的 OssUtil（需要本机 MinIO，默认跳过；环境变量同 LiteMigrationServiceIT）。 */
class OssUtilMinioIT {
    @TempDir Path home;

    @Test
    void readWritePresignCopyRemove() throws Exception {
        String ak = System.getenv("CALLFANS_IT_MINIO_AK");
        assumeTrue(ak != null, "未配置联调环境，跳过");
        OssUtil oss = new OssUtil(home.toString(), "minio", System.getenv("CALLFANS_IT_MINIO"), ak, System.getenv("CALLFANS_IT_MINIO_SK"), "itoss");
        assertTrue(oss.isMinio());
        byte[] data = "内容-123".getBytes();
        oss.uploadFile("social-media", "social/oss/view/中文 a.txt", new ByteArrayInputStream(data));
        assertTrue(oss.isObjectExist("social-media", "social/oss/view/中文 a.txt"));
        assertFalse(oss.isObjectExist("social-media", "nope.txt"));
        assertArrayEquals(data, oss.getObject("social-media", "social/oss/view/中文 a.txt").readAllBytes());
        assertArrayEquals("123".getBytes(), oss.getObject("social-media", "social/oss/view/中文 a.txt", 7, 3).readAllBytes(), "按字节偏移读取（UTF-8 下「内容-」占 7 字节）");
        // 预签名地址能直接下载
        String url = oss.getPresignedObjectUrl("social-media", "social/oss/view/中文 a.txt", 60);
        try (var in = URI.create(url).toURL().openStream()) { assertArrayEquals(data, in.readAllBytes()); }
        oss.copyFile("social-media", "social/oss/view/中文 a.txt", "task-documents-bucket", "copy.txt");
        assertTrue(oss.isObjectExist("task-documents-bucket", "copy.txt"));
        assertEquals(1, oss.getAllObjectsByPrefix("social-media", "social/oss/view/", true).size());
        assertTrue(oss.isFolderExist("social-media", "social/oss/view"));
        oss.removeFiles("social-media", java.util.List.of("social/oss/view/中文 a.txt"));
        oss.removeFile("task-documents-bucket", "copy.txt");
        assertFalse(oss.isObjectExist("social-media", "social/oss/view/中文 a.txt"));
        assertTrue(java.nio.file.Files.notExists(home.resolve("storage")), "MinIO 模式不应创建本地存储目录");
    }
}

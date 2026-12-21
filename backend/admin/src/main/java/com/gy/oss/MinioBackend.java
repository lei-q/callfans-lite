package com.gy.oss;

import io.minio.*;
import io.minio.http.Method;
import io.minio.messages.Item;
import okhttp3.OkHttpClient;

import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * OssUtil 的 MinIO 后端（高性能模式 storage.mode=minio）。桶名映射与迁移引擎一致：前缀为空同名，否则 {@code <前缀>-<桶名>}。
 * 凭据只在内存里，不进日志；异常只带「桶/对象」不带地址和账号。写入时桶不存在会自动创建。
 */
final class MinioBackend {
    private final MinioClient mc;
    private final String prefix;
    private final Set<String> ensured = ConcurrentHashMap.newKeySet();

    MinioBackend(String endpoint, String accessKey, String secretKey, String prefix) {
        if (endpoint == null || endpoint.isBlank()) throw new IllegalStateException("存储模式为 minio，但未配置存储地址");
        OkHttpClient ok = new OkHttpClient.Builder().connectTimeout(Duration.ofSeconds(10)).readTimeout(Duration.ofMinutes(2))
                .writeTimeout(Duration.ofMinutes(2)).build();
        this.mc = MinioClient.builder().endpoint(endpoint.trim()).credentials(nz(accessKey), nz(secretKey)).httpClient(ok).build();
        this.prefix = prefix == null ? "" : prefix.trim();
    }

    private static String nz(String s) { return s == null ? "" : s; }

    String rb(String bucket) { return prefix.isEmpty() ? bucket : prefix + "-" + bucket; }

    private RuntimeException fail(String what, String bucket, String object, Exception e) {
        if (e instanceof RuntimeException re && re instanceof UncheckedIOException) return re;
        return new RuntimeException(what + "失败：" + bucket + (object == null ? "" : "/" + object) + "（" + e.getClass().getSimpleName() + "）");
    }

    private void ensureBucket(String bucket) throws Exception {
        String b = rb(bucket);
        if (ensured.contains(b)) return;
        if (!mc.bucketExists(BucketExistsArgs.builder().bucket(b).build())) mc.makeBucket(MakeBucketArgs.builder().bucket(b).build());
        ensured.add(b);
    }

    boolean bucketExists(String bucket) {
        try { return mc.bucketExists(BucketExistsArgs.builder().bucket(rb(bucket)).build()); }
        catch (Exception e) { throw fail("检查桶", bucket, null, e); }
    }

    boolean isObjectExist(String bucket, String object) {
        try { mc.statObject(StatObjectArgs.builder().bucket(rb(bucket)).object(object).build()); return true; }
        catch (io.minio.errors.ErrorResponseException e) { return false; }
        catch (Exception e) { throw fail("检查对象", bucket, object, e); }
    }

    boolean isFolderExist(String bucket, String folder) {
        try {
            String p = folder.endsWith("/") ? folder : folder + "/";
            for (Result<Item> r : mc.listObjects(ListObjectsArgs.builder().bucket(rb(bucket)).prefix(p).maxKeys(1).build())) { r.get(); return true; }
            return false;
        } catch (io.minio.errors.ErrorResponseException e) { return false; }
        catch (Exception e) { throw fail("检查目录", bucket, folder, e); }
    }

    InputStream get(String bucket, String object, long offset, long length) {
        try {
            GetObjectArgs.Builder b = GetObjectArgs.builder().bucket(rb(bucket)).object(object);
            if (offset > 0) b.offset(offset);
            if (length > 0) b.length(length);
            return mc.getObject(b.build());
        } catch (io.minio.errors.ErrorResponseException e) {
            throw new RuntimeException("对象不存在：" + bucket + "/" + object);
        } catch (Exception e) { throw fail("读取", bucket, object, e); }
    }

    ObjectWriteResponse put(String bucket, String object, InputStream in) {
        try (in) {
            ensureBucket(bucket);
            return mc.putObject(PutObjectArgs.builder().bucket(rb(bucket)).object(object).stream(in, -1, 10L * 1024 * 1024).build());
        } catch (Exception e) { throw fail("写入", bucket, object, e); }
    }

    ObjectWriteResponse copy(String sb, String so, String db, String dob) {
        try {
            ensureBucket(db);
            return mc.copyObject(CopyObjectArgs.builder().bucket(rb(db)).object(dob)
                    .source(CopySource.builder().bucket(rb(sb)).object(so).build()).build());
        } catch (Exception e) { throw fail("复制", sb, so, e); }
    }

    void remove(String bucket, String object) {
        try { mc.removeObject(RemoveObjectArgs.builder().bucket(rb(bucket)).object(object).build()); }
        catch (Exception e) { throw fail("删除", bucket, object, e); }
    }

    String statInfo(String bucket, String object) {
        try {
            StatObjectResponse s = mc.statObject(StatObjectArgs.builder().bucket(rb(bucket)).object(object).build());
            return "size=" + s.size() + ", lastModified=" + s.lastModified();
        } catch (Exception e) { return ""; }
    }

    OssUtil.ObjectStat stat(String bucket, String object) {
        try {
            StatObjectResponse s = mc.statObject(StatObjectArgs.builder().bucket(rb(bucket)).object(object).build());
            return new OssUtil.ObjectStat(s.size(), s.etag());
        } catch (io.minio.errors.ErrorResponseException e) {
            return null;
        } catch (Exception e) {
            throw fail("读取对象信息", bucket, object, e);
        }
    }

    String presign(String bucket, String object, int seconds) {
        try {
            return mc.getPresignedObjectUrl(GetPresignedObjectUrlArgs.builder().method(Method.GET).bucket(rb(bucket)).object(object).expiry(seconds).build());
        } catch (Exception e) { throw fail("生成下载地址", bucket, object, e); }
    }

    Iterable<Result<Item>> listRaw(String bucket, String prefixKey, boolean recursive) {
        return mc.listObjects(ListObjectsArgs.builder().bucket(rb(bucket)).prefix(prefixKey == null ? "" : prefixKey).recursive(recursive).build());
    }

    List<Item> list(String bucket, String prefixKey, boolean recursive) {
        List<Item> out = new ArrayList<>();
        try { for (Result<Item> r : listRaw(bucket, prefixKey, recursive)) out.add(r.get()); }
        catch (io.minio.errors.ErrorResponseException e) { return out; }
        catch (Exception e) { throw fail("列出对象", bucket, prefixKey, e); }
        return out;
    }
}

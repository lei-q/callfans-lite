package cn.callfans.framework.migration;

import io.minio.*;
import io.minio.errors.ErrorResponseException;
import io.minio.messages.Item;
import okhttp3.OkHttpClient;

import java.io.InputStream;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/** {@link StorageSyncEngine.ObjectStore} 的 MinIO 实现。对象上带 user metadata「sha256」，用于幂等判断。 */
public final class MinioObjectStore implements StorageSyncEngine.ObjectStore {
    private final MinioClient mc;

    public MinioObjectStore(String endpoint, String accessKey, String secretKey) {
        OkHttpClient ok = new OkHttpClient.Builder().connectTimeout(Duration.ofSeconds(10)).readTimeout(Duration.ofMinutes(5))
                .writeTimeout(Duration.ofMinutes(5)).callTimeout(Duration.ZERO).build();
        this.mc = MinioClient.builder().endpoint(endpoint).credentials(accessKey, secretKey).httpClient(ok).build();
    }

    @Override public boolean bucketExists(String bucket) throws Exception {
        return mc.bucketExists(BucketExistsArgs.builder().bucket(bucket).build());
    }

    @Override public void makeBucket(String bucket) throws Exception {
        mc.makeBucket(MakeBucketArgs.builder().bucket(bucket).build());
    }

    @Override public StorageSyncEngine.Stat stat(String bucket, String key) throws Exception {
        try {
            StatObjectResponse s = mc.statObject(StatObjectArgs.builder().bucket(bucket).object(key).build());
            String sha = null;
            for (Map.Entry<String, String> e : s.userMetadata().entrySet())
                if (e.getKey().equalsIgnoreCase("sha256") || e.getKey().equalsIgnoreCase("x-amz-meta-sha256")) sha = e.getValue();
            return new StorageSyncEngine.Stat(s.size(), s.etag(), sha);
        } catch (ErrorResponseException e) {
            String c = e.errorResponse() == null ? "" : e.errorResponse().code();
            if ("NoSuchKey".equals(c) || "NoSuchObject".equals(c) || "NotFound".equals(c)) return null;
            throw e;
        }
    }

    @Override public void put(String bucket, String key, Path file, long size, String sha256) throws Exception {
        mc.uploadObject(UploadObjectArgs.builder().bucket(bucket).object(key).filename(file.toString())
                .userMetadata(Map.of("sha256", sha256)).build());
    }

    @Override public InputStream get(String bucket, String key) throws Exception {
        return mc.getObject(GetObjectArgs.builder().bucket(bucket).object(key).build());
    }

    @Override public Map<String, Long> list(String bucket) throws Exception {
        Map<String, Long> out = new LinkedHashMap<>();
        for (Result<Item> r : mc.listObjects(ListObjectsArgs.builder().bucket(bucket).recursive(true).build())) {
            Item i = r.get();
            if (!i.isDir()) out.put(i.objectName(), i.size());
        }
        return out;
    }
}

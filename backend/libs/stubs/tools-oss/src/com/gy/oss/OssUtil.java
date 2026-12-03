package com.gy.oss;

import io.minio.ObjectWriteResponse;
import io.minio.Result;
import io.minio.messages.Bucket;
import io.minio.messages.Item;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.util.List;
import java.util.Optional;

/** 编译期桩：公开方法签名与 tools-oss 的 OssUtil 一致，方法体一律抛异常。运行时由 admin 模块里的 Lite 实现取代。 */
public class OssUtil {
    private static UnsupportedOperationException stub() { return new UnsupportedOperationException("tools-oss 编译期桩，运行时应由 admin 模块的 com.gy.oss.OssUtil 取代"); }
    public OssUtil(io.minio.MinioClient minioClient) { }
    public boolean bucketExists(String bucket) { throw stub(); }
    public String getBucketPolicy(String bucket) { throw stub(); }
    public List<Bucket> getAllBuckets() { throw stub(); }
    public Optional<Bucket> getBucket(String bucket) { throw stub(); }
    public void removeBucket(String bucket) { throw stub(); }
    public boolean isObjectExist(String bucket, String object) { throw stub(); }
    public boolean isFolderExist(String bucket, String prefix) { throw stub(); }
    public List<Item> getAllObjectsByPrefix(String bucket, String prefix, boolean recursive) { throw stub(); }
    public InputStream getObject(String bucket, String object) { throw stub(); }
    public InputStream getObject(String bucket, String object, long offset, long length) { throw stub(); }
    public Iterable<Result<Item>> listObjects(String bucket, String prefix, boolean recursive) { throw stub(); }
    public ObjectWriteResponse uploadFile(String bucket, MultipartFile file, String object, String contentType) { throw stub(); }
    public ObjectWriteResponse uploadImage(String bucket, String object, String base64) { throw stub(); }
    public static InputStream base64ToInputStream(String base64) { throw stub(); }
    public ObjectWriteResponse uploadFile(String bucket, String object, String filePath) { throw stub(); }
    public ObjectWriteResponse uploadFile(String bucket, String object, InputStream in) { throw stub(); }
    public ObjectWriteResponse createDir(String bucket, String dir) { throw stub(); }
    public String getFileStatusInfo(String bucket, String object) { throw stub(); }
    public ObjectWriteResponse copyFile(String srcBucket, String srcObject, String dstBucket, String dstObject) { throw stub(); }
    public void removeFile(String bucket, String object) { throw stub(); }
    public void removeFiles(String bucket, List<String> objects) { throw stub(); }
    public String getPresignedObjectUrl(String bucket, String object, Integer expirySeconds) { throw stub(); }
    public String getPresignedObjectUrl(String bucket, String object) { throw stub(); }
    public String getUtf8ByURLDecoder(String s) throws UnsupportedEncodingException { throw stub(); }
}

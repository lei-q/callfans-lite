package com.gy.oss;

import io.minio.ObjectWriteResponse;
import io.minio.messages.Bucket;
import io.minio.messages.Item;
import okhttp3.Headers;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.*;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.*;
import java.util.stream.Stream;

/**
 * Lite 版对象存储：把 MinIO 的「桶/对象」映射成本地目录 {@code <callfans.home>/storage/<桶>/<对象名>}。
 * 方法签名与 tools-oss 库里的 OssUtil 保持一致（调用方不用改）；本类在 admin 模块里，运行时优先于库里的同名类。
 * <ul>
 *   <li>路径穿越防护：桶名/对象名解析后必须仍在存储根目录内，否则抛 IllegalArgumentException。</li>
 *   <li>写入先写临时文件再原子改名，不会读到写了一半的文件。</li>
 *   <li>预签名地址是 HMAC 签名的本机地址（{@code /lite/storage/...}，见 LiteStorageController），密钥每次启动随机生成。</li>
 *   <li>桶列表、对象列表这类 MinIO 管理功能不提供（返回空）；当前代码里没有调用方用到。</li>
 * </ul>
 */
@Component
public class OssUtil {
    private final Path root;
    private final byte[] signKey = new byte[32];
    @Value("${server.port:13200}")
    private int port;

    /** 非空 = MinIO 模式（callfans.storage.mode=minio）：所有读写走对象存储，本地目录不再使用。 */
    private final MinioBackend minio;

    public OssUtil(String home) throws IOException { this(home, "local", null, null, null, null); }

    @org.springframework.beans.factory.annotation.Autowired
    public OssUtil(@Value("${callfans.home:${user.home}/.callfans}") String home,
                   @Value("${callfans.storage.mode:local}") String mode,
                   @Value("${callfans.storage.endpoint:}") String endpoint,
                   @Value("${callfans.storage.access-key:}") String accessKey,
                   @Value("${callfans.storage.secret-key:}") String secretKey,
                   @Value("${callfans.storage.bucket-prefix:}") String bucketPrefix) throws IOException {
        this.root = Paths.get(home, "storage").toAbsolutePath().normalize();
        new SecureRandom().nextBytes(signKey);
        if ("minio".equals(mode)) {
            this.minio = new MinioBackend(endpoint, accessKey, secretKey, bucketPrefix);
        } else {
            this.minio = null;
            Files.createDirectories(root);
        }
    }

    public boolean isMinio() { return minio != null; }

    // ------------------------------------------------------------------ 路径

    public Path resolve(String bucket, String object) {
        if (minio != null) throw new IllegalStateException("MinIO 模式没有本地路径");
        if (bucket == null || bucket.isBlank() || object == null || object.isBlank()) throw new IllegalArgumentException("桶名和对象名不能为空");
        if (bucket.indexOf('\0') >= 0 || object.indexOf('\0') >= 0) throw new IllegalArgumentException("非法字符");
        Path b = root.resolve(bucket).normalize();
        if (!b.startsWith(root) || b.equals(root)) throw new IllegalArgumentException("非法桶名");
        Path p = b.resolve(object).normalize();
        if (!p.startsWith(b) || p.equals(b)) throw new IllegalArgumentException("非法对象名");
        return p;
    }

    private ObjectWriteResponse written(String bucket, String object, Path file) throws IOException {
        String etag = Long.toHexString(Files.size(file)) + "-" + Long.toHexString(Files.getLastModifiedTime(file).toMillis());
        return new ObjectWriteResponse(Headers.of(), bucket, null, object, etag, null);
    }

    private ObjectWriteResponse store(String bucket, String object, InputStream in) {
        if (minio != null) return minio.put(bucket, object, in);
        try (in) {
            Path target = resolve(bucket, object);
            Files.createDirectories(target.getParent());
            Path tmp = Files.createTempFile(target.getParent(), ".upload-", ".tmp");
            try {
                Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } finally {
                Files.deleteIfExists(tmp);
            }
            return written(bucket, object, target);
        } catch (IOException e) {
            throw new UncheckedIOException("写入本地存储失败：" + e.getMessage(), e);
        }
    }

    // ------------------------------------------------------------------ 与 tools-oss 同签名的方法

    public boolean bucketExists(String bucket) { return minio != null ? minio.bucketExists(bucket) : Files.isDirectory(root.resolve(bucket).normalize()); }
    public String getBucketPolicy(String bucket) { return ""; }
    public List<Bucket> getAllBuckets() { return List.of(); }
    public Optional<Bucket> getBucket(String bucket) { return Optional.empty(); }
    public void removeBucket(String bucket) { /* 不支持：避免误删整个目录 */ }

    public boolean isObjectExist(String bucket, String object) {
        if (minio != null) return minio.isObjectExist(bucket, object);
        try { return Files.isRegularFile(resolve(bucket, object)); } catch (IllegalArgumentException e) { return false; }
    }

    /** 对象元信息（大小 + 版本标识）；对象不存在返回 null。 */
    public record ObjectStat(long size, String etag) {}

    public ObjectStat statObject(String bucket, String object) {
        if (minio != null) return minio.stat(bucket, object);
        try {
            Path p = resolve(bucket, object);
            if (!Files.isRegularFile(p)) return null;
            long size = Files.size(p);
            long modified = Files.getLastModifiedTime(p).toMillis();
            return new ObjectStat(size, Long.toHexString(size) + "-" + Long.toHexString(modified));
        } catch (IllegalArgumentException | IOException e) {
            return null;
        }
    }

    public boolean isFolderExist(String bucket, String folder) {
        if (minio != null) return minio.isFolderExist(bucket, folder);
        try { return Files.isDirectory(resolve(bucket, folder)); } catch (IllegalArgumentException e) { return false; }
    }

    public List<Item> getAllObjectsByPrefix(String bucket, String prefix, boolean recursive) { return minio != null ? minio.list(bucket, prefix, recursive) : List.of(); }

    public InputStream getObject(String bucket, String object) {
        if (minio != null) return minio.get(bucket, object, 0, 0);
        try {
            return Files.newInputStream(resolve(bucket, object));
        } catch (NoSuchFileException e) {
            throw new RuntimeException("对象不存在：" + bucket + "/" + object, e);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public InputStream getObject(String bucket, String object, long offset, long length) {
        if (minio != null) return minio.get(bucket, object, offset, length);
        try {
            InputStream in = getObject(bucket, object);
            in.skipNBytes(offset);
            return length > 0 ? new ByteArrayInputStream(in.readNBytes((int) Math.min(length, Integer.MAX_VALUE))) : in;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public Iterable<io.minio.Result<Item>> listObjects(String bucket, String prefix, boolean recursive) { return minio != null ? minio.listRaw(bucket, prefix, recursive) : List.of(); }

    public ObjectWriteResponse uploadFile(String bucket, MultipartFile file, String object, String contentType) {
        try { return store(bucket, object, file.getInputStream()); } catch (IOException e) { throw new UncheckedIOException(e); }
    }

    public ObjectWriteResponse uploadImage(String bucket, String object, String base64) {
        return store(bucket, object, base64ToInputStream(base64));
    }

    public static InputStream base64ToInputStream(String base64) {
        String s = base64 == null ? "" : base64;
        int comma = s.indexOf(',');
        if (s.startsWith("data:") && comma > 0) s = s.substring(comma + 1);
        return new ByteArrayInputStream(Base64.getMimeDecoder().decode(s));
    }

    /** 第三个参数是本地文件路径。 */
    public ObjectWriteResponse uploadFile(String bucket, String object, String localFilePath) {
        try { return store(bucket, object, Files.newInputStream(Paths.get(localFilePath))); } catch (IOException e) { throw new UncheckedIOException(e); }
    }

    public ObjectWriteResponse uploadFile(String bucket, String object, InputStream in) { return store(bucket, object, in); }

    public ObjectWriteResponse createDir(String bucket, String dir) {
        if (minio != null) return minio.put(bucket, dir.endsWith("/") ? dir : dir + "/", new ByteArrayInputStream(new byte[0]));
        try {
            Path p = resolve(bucket, dir);
            Files.createDirectories(p);
            return new ObjectWriteResponse(Headers.of(), bucket, null, dir.endsWith("/") ? dir : dir + "/", "", null);
        } catch (IOException e) { throw new UncheckedIOException(e); }
    }

    public String getFileStatusInfo(String bucket, String object) {
        if (minio != null) return minio.statInfo(bucket, object);
        try {
            Path p = resolve(bucket, object);
            return "size=" + Files.size(p) + ", lastModified=" + Files.getLastModifiedTime(p);
        } catch (IOException e) { return ""; }
    }

    public ObjectWriteResponse copyFile(String srcBucket, String srcObject, String dstBucket, String dstObject) {
        if (minio != null) return minio.copy(srcBucket, srcObject, dstBucket, dstObject);
        try {
            Path src = resolve(srcBucket, srcObject), dst = resolve(dstBucket, dstObject);
            Files.createDirectories(dst.getParent());
            Files.copy(src, dst, StandardCopyOption.REPLACE_EXISTING);
            return written(dstBucket, dstObject, dst);
        } catch (IOException e) { throw new UncheckedIOException(e); }
    }

    public void removeFile(String bucket, String object) {
        if (minio != null) { minio.remove(bucket, object); return; }
        try { Files.deleteIfExists(resolve(bucket, object)); } catch (IOException e) { throw new UncheckedIOException(e); }
    }

    public void removeFiles(String bucket, List<String> objects) {
        if (objects != null) objects.forEach(o -> removeFile(bucket, o));
    }

    // ------------------------------------------------------------------ 预签名地址

    public String getPresignedObjectUrl(String bucket, String object, Integer expirySeconds) {
        if (minio != null) return minio.presign(bucket, object, expirySeconds == null ? 3600 : expirySeconds);
        long exp = System.currentTimeMillis() / 1000 + (expirySeconds == null ? 3600 : expirySeconds);
        String path = "/lite/storage/" + enc(bucket) + "/" + encPath(object);
        return "http://127.0.0.1:" + port + path + "?exp=" + exp + "&sig=" + sign(bucket, object, exp);
    }

    public String getPresignedObjectUrl(String bucket, String object) { return getPresignedObjectUrl(bucket, object, 3600); }

    public String getUtf8ByURLDecoder(String s) throws UnsupportedEncodingException {
        return java.net.URLDecoder.decode(s, StandardCharsets.UTF_8);
    }

    /** 供 LiteStorageController 校验。 */
    public boolean verify(String bucket, String object, long exp, String sig) {
        if (sig == null || exp < System.currentTimeMillis() / 1000) return false;
        return MessageDigest.isEqual(sign(bucket, object, exp).getBytes(StandardCharsets.UTF_8), sig.getBytes(StandardCharsets.UTF_8));
    }

    private String sign(String bucket, String object, long exp) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(signKey, "HmacSHA256"));
            byte[] h = mac.doFinal((bucket + "\n" + object + "\n" + exp).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(h);
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    private static String enc(String s) { return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20"); }
    private static String encPath(String s) { return String.join("/", Arrays.stream(s.split("/")).map(OssUtil::enc).toList()); }
}

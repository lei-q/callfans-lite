package cn.callfans.framework.migration;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.*;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * 文件存储迁移引擎：本地 {@code <storage>/<桶>/<对象名>} ⇄ 对象存储（MinIO）。
 * <ul>
 *   <li><b>幂等、可续传</b>：已存在且「大小 + SHA-256」一致的对象跳过；MinIO 单次 PUT 是原子的，不会留下写了一半的对象，所以重跑就是续传。</li>
 *   <li><b>对象名原样</b>：不改名、不改大小写、不做 Unicode 归一化（数据库里存的就是这个名字）；非 NFC 的名字只给出提示。</li>
 *   <li><b>不覆盖不一致的已有对象</b>：同名但内容不同，默认记为冲突并失败；显式 overwrite 才覆盖。</li>
 *   <li><b>只读预检</b>：不创建桶、不写对象。</li>
 *   <li><b>报告不含密钥</b>：错误只给类别；失败项给「桶/对象名」（需要它来定位文件），不含文件内容。</li>
 * </ul>
 * 桶命名：远端桶 = {@code bucketPrefix} 为空时与本地同名，否则 {@code <前缀>-<本地桶名>}（见 {@link #remoteBucket}）。
 */
public final class StorageSyncEngine {

    /** 对象存储抽象（生产用 MinioObjectStore；测试用内存实现）。 */
    public interface ObjectStore {
        boolean bucketExists(String bucket) throws Exception;
        void makeBucket(String bucket) throws Exception;
        /** 不存在返回 null。 */
        Stat stat(String bucket, String key) throws Exception;
        void put(String bucket, String key, Path file, long size, String sha256) throws Exception;
        InputStream get(String bucket, String key) throws Exception;
        /** key → size（递归，不含目录占位）。 */
        Map<String, Long> list(String bucket) throws Exception;
    }

    public record Stat(long size, String etag, String sha256) { }

    public static final class Config {
        public Path source;
        public String bucketPrefix = "";
        public int concurrency = 4;
        public boolean overwrite = false;
        public boolean verifyAll = false;
        public int sampleSize = 0;           // 0 = 自动：max(20, 5%)
        public int retries = 3;
        /** 拉回/校验时要处理的桶；为空 = 本地 source 下已有目录 ∪ 默认三个。 */
        public List<String> buckets = new ArrayList<>();
    }

    public static final class Report {
        public final List<String> errors = new ArrayList<>();       // 阻塞项
        public final List<String> warnings = new ArrayList<>();
        public final Map<String, Long> localObjects = new LinkedHashMap<>();   // 桶 → 对象数
        public final Map<String, Long> localBytes = new LinkedHashMap<>();
        public final Map<String, Long> remoteObjects = new LinkedHashMap<>();
        public final Map<String, Long> transferred = new LinkedHashMap<>();    // 本次实际上传/下载的对象数
        public final Map<String, Long> skipped = new LinkedHashMap<>();        // 已一致而跳过
        public final List<String> failed = Collections.synchronizedList(new ArrayList<>());   // "桶/对象: 原因类别"
        public final List<String> conflicts = Collections.synchronizedList(new ArrayList<>());
        public final Map<String, String> mismatches = new LinkedHashMap<>();
        public long bytesTransferred;
        public int sampled;
        public long millis;

        public boolean ok() { return errors.isEmpty() && failed.isEmpty() && conflicts.isEmpty() && mismatches.isEmpty(); }
    }

    public static final List<String> DEFAULT_BUCKETS = List.of("social-media", "task-screenshot-bucket", "task-documents-bucket");
    private static final java.util.regex.Pattern BUCKET = java.util.regex.Pattern.compile("^[a-z0-9][a-z0-9.-]{1,61}[a-z0-9]$");

    private final Config cfg;
    private final ObjectStore store;
    private final Consumer<String> log;

    public StorageSyncEngine(Config cfg, ObjectStore store, Consumer<String> log) {
        this.cfg = cfg;
        this.store = store;
        this.log = log == null ? m -> { } : log;
    }

    public static String remoteBucket(String prefix, String local) {
        return prefix == null || prefix.isBlank() ? local : prefix.trim() + "-" + local;
    }

    // ------------------------------------------------------------------ 本地扫描

    record LocalObj(String bucket, String key, Path path, long size) { }

    List<String> localBuckets() throws IOException {
        Set<String> s = new TreeSet<>();
        if (Files.isDirectory(cfg.source)) {
            try (Stream<Path> st = Files.list(cfg.source)) {
                st.filter(Files::isDirectory).map(p -> p.getFileName().toString()).filter(n -> !n.startsWith(".")).forEach(s::add);
            }
        }
        return new ArrayList<>(s);
    }

    private List<String> targetBuckets() throws IOException {
        if (!cfg.buckets.isEmpty()) return cfg.buckets;
        Set<String> s = new TreeSet<>(localBuckets());
        s.addAll(DEFAULT_BUCKETS);
        return new ArrayList<>(s);
    }

    static boolean skippable(Path p) {
        String n = p.getFileName().toString();
        return n.equals(".DS_Store") || (n.startsWith(".upload-") && n.endsWith(".tmp")) || n.endsWith(".part");
    }

    List<LocalObj> scan(String bucket, Report r) throws IOException {
        List<LocalObj> out = new ArrayList<>();
        Path root = cfg.source.resolve(bucket);
        if (!Files.isDirectory(root)) return out;
        int[] nonNfc = {0};
        int[] links = {0};
        try (Stream<Path> st = Files.walk(root)) {
            st.forEach(p -> {
                if (Files.isSymbolicLink(p)) { links[0]++; return; }
                if (!Files.isRegularFile(p) || skippable(p)) return;
                String key = root.relativize(p).toString().replace('\\', '/');
                if (!Normalizer.isNormalized(key, Normalizer.Form.NFC)) nonNfc[0]++;
                try { out.add(new LocalObj(bucket, key, p, Files.size(p))); } catch (IOException e) { r.failed.add(bucket + "/" + key + ": 读取失败"); }
            });
        }
        if (nonNfc[0] > 0) r.warnings.add("桶 " + bucket + " 有 " + nonNfc[0] + " 个对象名不是 NFC 规范化形式；已按原样上传，若数据库里是 NFC 形式需要核对");
        if (links[0] > 0) r.warnings.add("桶 " + bucket + " 有 " + links[0] + " 个符号链接，已跳过（不会跟随）");
        out.sort(Comparator.comparing(LocalObj::key));
        return out;
    }

    // ------------------------------------------------------------------ 预检（只读）

    public Report preCheck() {
        long t0 = System.nanoTime();
        Report r = new Report();
        try {
            if (cfg.source == null || !Files.isDirectory(cfg.source)) { r.errors.add("本地存储目录不存在"); return done(r, t0); }
            if (!isBlankOrValidPrefix(cfg.bucketPrefix)) r.errors.add("桶前缀不合法");
            for (String b : targetBuckets()) {
                String rb = remoteBucket(cfg.bucketPrefix, b);
                if (!BUCKET.matcher(rb).matches()) r.errors.add("远端桶名不符合 S3 规则：" + rb);
            }
            if (!r.errors.isEmpty()) return done(r, t0);
            long total = 0;
            for (String b : localBuckets()) {
                List<LocalObj> objs = scan(b, r);
                r.localObjects.put(b, (long) objs.size());
                long bytes = objs.stream().mapToLong(LocalObj::size).sum();
                r.localBytes.put(b, bytes);
                total += bytes;
            }
            for (String b : targetBuckets()) {
                String rb = remoteBucket(cfg.bucketPrefix, b);
                try {
                    if (store.bucketExists(rb)) {
                        Map<String, Long> remote = store.list(rb);   // 同时验证了列表权限
                        r.remoteObjects.put(b, (long) remote.size());
                        if (!remote.isEmpty()) r.warnings.add("远端桶 " + rb + " 已有 " + remote.size() + " 个对象；同名且一致的会跳过，同名但不一致的会报冲突");
                    } else {
                        r.warnings.add("远端桶 " + rb + " 不存在，同步时会创建（需要建桶权限）");
                    }
                } catch (Exception e) {
                    r.errors.add("无法访问远端桶 " + rb + "：" + category(e));
                }
            }
            r.warnings.add("本地待同步共 " + total + " 字节；S3 接口无法查询 MinIO 剩余容量，请在 MinIO 侧确认空间充足");
        } catch (Exception e) {
            r.errors.add("预检失败：" + category(e));
        }
        return done(r, t0);
    }

    // ------------------------------------------------------------------ 本地 → 远端

    public Report sync() {
        long t0 = System.nanoTime();
        Report r = preCheck();
        if (!r.errors.isEmpty()) return done(r, t0);
        r.warnings.clear();   // 预检提示在同步里不重复
        ExecutorService pool = Executors.newFixedThreadPool(Math.max(1, cfg.concurrency));
        AtomicLong bytes = new AtomicLong();
        try {
            for (String b : localBuckets()) {
                String rb = remoteBucket(cfg.bucketPrefix, b);
                try {
                    if (!store.bucketExists(rb)) { store.makeBucket(rb); log.accept("已创建桶 " + rb); }
                } catch (Exception e) {
                    r.errors.add("无法创建远端桶 " + rb + "：" + category(e));
                    continue;
                }
                List<LocalObj> objs = scan(b, r);
                AtomicLong up = new AtomicLong(), skip = new AtomicLong();
                List<Future<?>> fs = new ArrayList<>();
                for (LocalObj o : objs) fs.add(pool.submit(() -> syncOne(rb, o, r, up, skip, bytes)));
                for (Future<?> f : fs) f.get();
                r.transferred.put(b, up.get());
                r.skipped.put(b, skip.get());
                log.accept("桶 " + b + "：上传 " + up + "，跳过 " + skip + "，共 " + objs.size());
            }
        } catch (Exception e) {
            r.errors.add("同步中断：" + category(e));
        } finally {
            pool.shutdownNow();
        }
        r.bytesTransferred = bytes.get();
        return done(r, t0);
    }

    private void syncOne(String rb, LocalObj o, Report r, AtomicLong up, AtomicLong skip, AtomicLong bytes) {
        String name = o.bucket() + "/" + o.key();
        try {
            Digests d = digests(o.path());
            if (d.size != o.size()) { r.failed.add(name + ": 同步期间文件被修改，请停写后重跑"); return; }
            Stat st = retry(() -> store.stat(rb, o.key()));
            if (st != null) {
                boolean same = st.size() == d.size && (d.sha256.equalsIgnoreCase(nz(st.sha256())) || (st.sha256() == null && d.md5.equalsIgnoreCase(nz(st.etag()))));
                if (same) { skip.incrementAndGet(); return; }
                if (!cfg.overwrite) { r.conflicts.add(name + ": 远端已有同名对象且内容不一致（未覆盖）"); return; }
            }
            retry(() -> { store.put(rb, o.key(), o.path(), d.size, d.sha256); return null; });
            Stat after = retry(() -> store.stat(rb, o.key()));
            if (after == null || after.size() != d.size) { r.failed.add(name + ": 上传后校验失败（大小不一致）"); return; }
            if (Files.size(o.path()) != d.size) { r.failed.add(name + ": 上传期间文件被修改，请停写后重跑"); return; }
            up.incrementAndGet();
            bytes.addAndGet(d.size);
        } catch (Exception e) {
            r.failed.add(name + ": " + category(e));
        }
    }

    // ------------------------------------------------------------------ 校验

    /** 逐个对象比对存在性与大小，并抽样（或全量）下载比对 SHA-256。 */
    public Report verify() {
        long t0 = System.nanoTime();
        Report r = new Report();
        try {
            List<LocalObj> all = new ArrayList<>();
            for (String b : localBuckets()) {
                String rb = remoteBucket(cfg.bucketPrefix, b);
                List<LocalObj> objs = scan(b, r);
                r.localObjects.put(b, (long) objs.size());
                Map<String, Long> remote;
                try { remote = store.bucketExists(rb) ? store.list(rb) : null; } catch (Exception e) { r.errors.add("无法列出远端桶 " + rb + "：" + category(e)); continue; }
                if (remote == null) { if (!objs.isEmpty()) r.mismatches.put(b, "远端桶 " + rb + " 不存在"); continue; }
                r.remoteObjects.put(b, (long) remote.size());
                Set<String> local = new HashSet<>();
                for (LocalObj o : objs) {
                    local.add(o.key());
                    Long sz = remote.get(o.key());
                    if (sz == null) r.mismatches.put(b + "/" + o.key(), "远端缺失");
                    else if (sz != o.size()) r.mismatches.put(b + "/" + o.key(), "大小不一致（本地 " + o.size() + "，远端 " + sz + "）");
                    else all.add(o);
                }
                long extra = remote.keySet().stream().filter(k -> !local.contains(k)).count();
                if (extra > 0) r.warnings.add("远端桶 " + rb + " 比本地多 " + extra + " 个对象（若切换后产生了新文件属正常，回滚前请先拉回）");
            }
            List<LocalObj> pick = new ArrayList<>(all);
            if (!cfg.verifyAll) {
                int n = cfg.sampleSize > 0 ? cfg.sampleSize : Math.max(20, all.size() / 20);
                Collections.shuffle(pick, new Random(42));
                if (pick.size() > n) pick = new ArrayList<>(pick.subList(0, n));
            }
            for (LocalObj o : pick) {
                String rb = remoteBucket(cfg.bucketPrefix, o.bucket());
                try {
                    String remoteSha = sha256(retry(() -> store.get(rb, o.key())));
                    if (!remoteSha.equalsIgnoreCase(digests(o.path()).sha256)) r.mismatches.put(o.bucket() + "/" + o.key(), "内容 SHA-256 不一致");
                } catch (Exception e) {
                    r.mismatches.put(o.bucket() + "/" + o.key(), "下载校验失败：" + category(e));
                }
            }
            r.sampled = pick.size();
        } catch (Exception e) {
            r.errors.add("校验失败：" + category(e));
        }
        return done(r, t0);
    }

    // ------------------------------------------------------------------ 远端 → 本地（回滚用）

    /** 把远端存在而本地缺失（或大小不同）的对象拉回本地。同名且不同的默认不覆盖。 */
    public Report pull() {
        long t0 = System.nanoTime();
        Report r = new Report();
        long bytes = 0;
        try {
            if (cfg.source == null) { r.errors.add("未指定本地存储目录"); return done(r, t0); }
            Files.createDirectories(cfg.source);
            Path root = cfg.source.toAbsolutePath().normalize();
            for (String b : targetBuckets()) {
                String rb = remoteBucket(cfg.bucketPrefix, b);
                Map<String, Long> remote;
                try { if (!store.bucketExists(rb)) continue; remote = store.list(rb); }
                catch (Exception e) { r.errors.add("无法列出远端桶 " + rb + "：" + category(e)); continue; }
                r.remoteObjects.put(b, (long) remote.size());
                long n = 0, sk = 0;
                for (Map.Entry<String, Long> e : remote.entrySet()) {
                    String key = e.getKey(), name = b + "/" + key;
                    Path bucketDir = root.resolve(b).normalize();
                    Path target = bucketDir.resolve(key).normalize();
                    if (!target.startsWith(bucketDir) || target.equals(bucketDir)) { r.failed.add(name + ": 对象名非法（路径穿越），已跳过"); continue; }
                    try {
                        if (Files.isRegularFile(target)) {
                            if (Files.size(target) == e.getValue()) { sk++; continue; }
                            if (!cfg.overwrite) { r.conflicts.add(name + ": 本地已有同名文件且大小不同（未覆盖）"); continue; }
                        }
                        Files.createDirectories(target.getParent());
                        Path tmp = Files.createTempFile(target.getParent(), ".upload-", ".tmp");
                        try (InputStream in = retry(() -> store.get(rb, key))) {
                            Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
                            if (Files.size(tmp) != e.getValue()) throw new IOException("size mismatch");
                            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                            n++;
                            bytes += e.getValue();
                        } finally { Files.deleteIfExists(tmp); }
                    } catch (Exception ex) {
                        r.failed.add(name + ": " + category(ex));
                    }
                }
                r.transferred.put(b, n);
                r.skipped.put(b, sk);
                log.accept("桶 " + b + "：拉回 " + n + "，跳过 " + sk);
            }
        } catch (Exception e) {
            r.errors.add("拉回中断：" + category(e));
        }
        r.bytesTransferred = bytes;
        return done(r, t0);
    }

    // ------------------------------------------------------------------ 工具

    private Report done(Report r, long t0) {
        r.millis = (System.nanoTime() - t0) / 1_000_000;
        return r;
    }

    private static boolean isBlankOrValidPrefix(String p) {
        return p == null || p.isBlank() || p.trim().matches("^[a-z0-9][a-z0-9.-]{0,40}$");
    }

    private static String nz(String s) { return s == null ? "" : s.replace("\"", ""); }

    private interface Call<T> { T run() throws Exception; }

    private <T> T retry(Call<T> c) throws Exception {
        Exception last = null;
        for (int i = 0; i <= cfg.retries; i++) {
            try { return c.run(); }
            catch (Exception e) {
                last = e;
                if (!transientError(e) || i == cfg.retries) break;
                Thread.sleep(200L << i);
            }
        }
        throw last;
    }

    private static boolean transientError(Exception e) {
        for (Throwable t = e; t != null; t = t.getCause() == t ? null : t.getCause())
            if (t instanceof java.net.SocketException || t instanceof java.net.SocketTimeoutException || t instanceof java.net.UnknownHostException) return true;
        return false;
    }

    record Digests(long size, String sha256, String md5) { }

    static Digests digests(Path p) throws Exception {
        MessageDigest s = MessageDigest.getInstance("SHA-256"), m = MessageDigest.getInstance("MD5");
        long n = 0;
        try (InputStream in = Files.newInputStream(p)) {
            byte[] buf = new byte[1 << 16];
            for (int k; (k = in.read(buf)) > 0; ) { s.update(buf, 0, k); m.update(buf, 0, k); n += k; }
        }
        return new Digests(n, HexFormat.of().formatHex(s.digest()), HexFormat.of().formatHex(m.digest()));
    }

    static String sha256(InputStream in) throws Exception {
        MessageDigest s = MessageDigest.getInstance("SHA-256");
        try (in) {
            byte[] buf = new byte[1 << 16];
            for (int k; (k = in.read(buf)) > 0; ) s.update(buf, 0, k);
        }
        return HexFormat.of().formatHex(s.digest());
    }

    /** 错误只给类别，不带原文（原文可能含地址、账号等）。 */
    static String category(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause() == t ? null : t.getCause()) {
            String n = t.getClass().getName();
            if (n.startsWith("io.minio.errors.ErrorResponseException")) {
                String code = codeOf(t);
                if (Set.of("InvalidAccessKeyId", "SignatureDoesNotMatch", "AccessDenied", "AllAccessDisabled", "InvalidToken").contains(code)) return "认证失败或无权限(" + code + ")";
                if (code.equals("NoSuchBucket")) return "桶不存在";
                return "服务端返回错误(" + code + ")";
            }
            if (t instanceof java.net.UnknownHostException) return "无法解析主机名";
            if (t instanceof java.net.ConnectException) return "连接被拒绝";
            if (t instanceof java.net.SocketTimeoutException) return "连接超时";
            if (t instanceof javax.net.ssl.SSLException) return "TLS/SSL 握手失败";
            if (t instanceof java.nio.file.NoSuchFileException) return "本地文件不存在";
            if (t instanceof java.nio.file.AccessDeniedException) return "本地文件无权限";
        }
        return "失败(" + e.getClass().getSimpleName() + ")";
    }

    private static String codeOf(Throwable t) {
        try {
            Object er = t.getClass().getMethod("errorResponse").invoke(t);
            return String.valueOf(er.getClass().getMethod("code").invoke(er));
        } catch (Exception ex) { return "?"; }
    }
}

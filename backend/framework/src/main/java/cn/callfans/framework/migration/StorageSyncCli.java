package cn.callfans.framework.migration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 文件存储迁移命令行（本地目录 ⇄ MinIO）。
 * <pre>
 * java -Dloader.main=cn.callfans.framework.migration.StorageSyncCli -cp callfans-lite.jar \
 *      org.springframework.boot.loader.launch.PropertiesLauncher \
 *      precheck|sync|verify|pull --source ~/.callfans/storage --endpoint http://host:9000 [--bucket-prefix p] \
 *      [--concurrency 4] [--overwrite] [--verify-all] [--sample N] [--report out.json]
 * </pre>
 * 凭据只走环境变量 {@code MIGRATION_MINIO_ACCESS_KEY} / {@code MIGRATION_MINIO_SECRET_KEY}（命令行参数会进 shell 历史和进程列表）。
 * 退出码：0 通过，1 有失败/冲突/不一致，2 参数或连接错误。
 */
public final class StorageSyncCli {
    private StorageSyncCli() { }

    public static void main(String[] args) throws Exception {
        if (args.length == 0) { usage(); System.exit(2); }
        String cmd = args[0];
        Map<String, String> a = new LinkedHashMap<>();
        boolean overwrite = false, verifyAll = false;
        for (int i = 1; i < args.length; i++) {
            if (args[i].equals("--overwrite")) overwrite = true;
            else if (args[i].equals("--verify-all")) verifyAll = true;
            else if (args[i].startsWith("--") && i + 1 < args.length) a.put(args[i].substring(2), args[++i]);
            else { usage(); System.exit(2); }
        }
        if (a.get("source") == null || a.get("endpoint") == null) { usage(); System.exit(2); }
        String ak = System.getenv().getOrDefault("MIGRATION_MINIO_ACCESS_KEY", ""), sk = System.getenv().getOrDefault("MIGRATION_MINIO_SECRET_KEY", "");
        if (ak.isEmpty() || sk.isEmpty()) { System.err.println("缺少环境变量 MIGRATION_MINIO_ACCESS_KEY / MIGRATION_MINIO_SECRET_KEY"); System.exit(2); }

        StorageSyncEngine.Config c = new StorageSyncEngine.Config();
        c.source = Path.of(a.get("source").replaceFirst("^~", System.getProperty("user.home")));
        c.bucketPrefix = a.getOrDefault("bucket-prefix", "");
        c.concurrency = Integer.parseInt(a.getOrDefault("concurrency", "4"));
        c.sampleSize = Integer.parseInt(a.getOrDefault("sample", "0"));
        c.overwrite = overwrite;
        c.verifyAll = verifyAll;

        String host = URI.create(a.get("endpoint")).getHost();
        boolean plain = a.get("endpoint").startsWith("http://") && host != null && !host.equals("127.0.0.1") && !host.equals("localhost") && !host.equals("::1");
        if (plain) System.out.println("  [提示] 存储地址是 http（明文）：访问密钥和文件内容会明文经过网络，生产环境建议改用 https");

        StorageSyncEngine e = new StorageSyncEngine(c, new MinioObjectStore(a.get("endpoint"), ak, sk), m -> System.out.println("  " + m));
        StorageSyncEngine.Report r = switch (cmd) {
            case "precheck" -> e.preCheck();
            case "sync" -> e.sync();
            case "verify" -> e.verify();
            case "pull" -> e.pull();
            default -> { usage(); System.exit(2); yield null; }
        };
        print(cmd, r);
        if (a.get("report") != null) writeReport(Path.of(a.get("report")), cmd, r, plain);
        System.exit(r.ok() ? 0 : 1);
    }

    private static void print(String cmd, StorageSyncEngine.Report r) {
        long n = r.localObjects.values().stream().mapToLong(Long::longValue).sum();
        System.out.println("== " + cmd + "：本地 " + n + " 个对象，用时 " + r.millis + " ms");
        if (!r.transferred.isEmpty()) System.out.println("   传输 " + r.transferred.values().stream().mapToLong(Long::longValue).sum() + " 个（" + r.bytesTransferred + " 字节），跳过 "
                + r.skipped.values().stream().mapToLong(Long::longValue).sum() + " 个");
        if (r.sampled > 0) System.out.println("   SHA-256 抽检 " + r.sampled + " 个");
        r.errors.forEach(x -> System.out.println("  [阻塞] " + x));
        r.failed.stream().limit(30).forEach(x -> System.out.println("  [失败] " + x));
        r.conflicts.stream().limit(30).forEach(x -> System.out.println("  [冲突] " + x));
        r.mismatches.entrySet().stream().limit(30).forEach(x -> System.out.println("  [不一致] " + x.getKey() + "：" + x.getValue()));
        r.warnings.stream().limit(25).forEach(x -> System.out.println("  [提示] " + x));
        System.out.println(r.ok() ? "结果：通过" : "结果：未通过");
    }

    private static void writeReport(Path p, String cmd, StorageSyncEngine.Report r, boolean plainHttp) throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("command", cmd); m.put("ok", r.ok()); m.put("millis", r.millis); m.put("plainHttp", plainHttp);
        m.put("errors", r.errors); m.put("warnings", r.warnings); m.put("failed", r.failed); m.put("conflicts", r.conflicts); m.put("mismatches", r.mismatches);
        m.put("localObjects", r.localObjects); m.put("localBytes", r.localBytes); m.put("remoteObjects", r.remoteObjects);
        m.put("transferred", r.transferred); m.put("skipped", r.skipped); m.put("bytesTransferred", r.bytesTransferred); m.put("sampled", r.sampled);
        if (!Files.exists(p)) {
            try { Files.createFile(p, java.nio.file.attribute.PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"))); }
            catch (UnsupportedOperationException ignored) { Files.createFile(p); }
        }
        Files.write(p, new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT).writeValueAsBytes(m));
    }

    private static void usage() {
        System.err.println("用法：<precheck|sync|verify|pull> --source <storage 目录> --endpoint <http(s)://host:port> [--bucket-prefix p] [--concurrency 4] [--overwrite] [--verify-all] [--sample N] [--report out.json]\n凭据用环境变量 MIGRATION_MINIO_ACCESS_KEY / MIGRATION_MINIO_SECRET_KEY");
    }
}

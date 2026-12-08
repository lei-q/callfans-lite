package cn.callfans.admin.lite;

import cn.callfans.framework.job.XxlLogin;
import cn.callfans.framework.runtime.RuntimeConfig;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.SocketOptions;
import io.lettuce.core.ClientOptions;
import io.lettuce.core.TimeoutOptions;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.resource.ClientResources;
import io.lettuce.core.resource.DefaultClientResources;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.*;
import java.time.Duration;
import java.util.*;
import java.util.regex.Pattern;

/**
 * 「测试连接」：超时 5 秒，只读，不写入任何数据，不影响应用自己的连接。
 * 返回 {ok, message, detail, elapsedMs}；message 是给用户看的概括，detail 过滤过口令。
 */
public class LiteConnectionTester {
    public static final Duration TIMEOUT = Duration.ofSeconds(5);
    private static final Pattern URI_CRED = Pattern.compile("(?i)([a-z][a-z0-9+.\\-]*://)[^/\\s@]*@");

    public record Result(boolean ok, String message, String detail, long elapsedMs) {
        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("ok", ok);
            m.put("message", message);
            m.put("detail", detail);
            m.put("elapsedMs", elapsedMs);
            return m;
        }
    }

    // ---------------- redis ----------------

    public Result redis(RuntimeConfig.Cache c) {
        long t0 = System.nanoTime();
        List<String> secrets = secrets(c.password);
        ClientResources res = null;
        RedisClient client = null;
        try {
            res = DefaultClientResources.builder().ioThreadPoolSize(1).computationThreadPoolSize(1).build();
            RedisURI.Builder b = RedisURI.builder().withHost(c.host).withPort(c.port == null ? 6379 : c.port)
                    .withDatabase(c.database == null ? 0 : c.database).withTimeout(TIMEOUT).withSsl(Boolean.TRUE.equals(c.ssl));
            if (c.password != null && !c.password.isEmpty()) b.withPassword(c.password.toCharArray());
            client = RedisClient.create(res, b.build());
            client.setOptions(ClientOptions.builder()
                    .socketOptions(SocketOptions.builder().connectTimeout(TIMEOUT).build())
                    .timeoutOptions(TimeoutOptions.enabled(TIMEOUT)).build());
            try (StatefulRedisConnection<String, String> conn = client.connect()) {
                String pong = conn.sync().ping();
                String info = conn.sync().info("server");
                String version = "";
                for (String line : info.split("\r?\n")) if (line.startsWith("redis_version:")) version = line.substring(14).trim();
                return new Result("PONG".equalsIgnoreCase(pong), "连接成功", "PING 正常，Redis 版本 " + version, ms(t0));
            }
        } catch (Throwable e) {
            return fail(e, secrets, t0);
        } finally {
            if (client != null) try { client.shutdown(0, 1, java.util.concurrent.TimeUnit.SECONDS); } catch (Throwable ignored) { }
            if (res != null) try { res.shutdown(0, 1, java.util.concurrent.TimeUnit.SECONDS); } catch (Throwable ignored) { }
        }
    }

    // ---------------- xxl ----------------

    public Result xxl(RuntimeConfig.Job j) {
        long t0 = System.nanoTime();
        List<String> secrets = secrets(j.adminPassword, j.accessToken);
        try {
            String first = j.adminAddresses.split(",")[0].trim();
            HttpClient http = HttpClient.newBuilder().connectTimeout(TIMEOUT).followRedirects(HttpClient.Redirect.NEVER).build();
            HttpResponse<Void> r = http.send(HttpRequest.newBuilder(URI.create(first)).timeout(TIMEOUT).GET().build(), HttpResponse.BodyHandlers.discarding());
            if (r.statusCode() >= 500 || r.statusCode() == 404) {
                return new Result(false, "调度中心返回异常（HTTP " + r.statusCode() + "）", "请确认地址包含正确的上下文路径，例如 http://主机:8080/xxl-job-admin", ms(t0));
            }
            boolean hasAccount = j.adminUser != null && !j.adminUser.isEmpty() && j.adminPassword != null && !j.adminPassword.isEmpty();
            if (!hasAccount) return new Result(true, "调度中心可访问", "未填写管理员账号，未验证登录（动态任务需要账号）", ms(t0));
            try {
                XxlLogin.login(first, j.adminUser, j.adminPassword, TIMEOUT);
            } catch (XxlLogin.LoginException e) {
                return new Result(false, e.authFailed ? "认证失败：管理员账号或密码错误" : e.getMessage(), "调度中心可访问，但登录未成功", ms(t0));
            }
            return new Result(true, "连接成功", "调度中心可访问，管理员登录成功", ms(t0));
        } catch (Throwable e) {
            return fail(e, secrets, t0);
        }
    }

    // ---------------- mysql ----------------

    public Result mysql(RuntimeConfig.Db d) {
        long t0 = System.nanoTime();
        List<String> secrets = secrets(d.password);
        String url = "jdbc:mysql://" + d.host + ":" + (d.port == null ? 3306 : d.port) + "/";
        Properties p = new Properties();
        p.setProperty("user", d.username == null ? "" : d.username);
        p.setProperty("password", d.password == null ? "" : d.password);
        p.setProperty("connectTimeout", String.valueOf(TIMEOUT.toMillis()));
        p.setProperty("socketTimeout", String.valueOf(TIMEOUT.toMillis()));
        p.setProperty("useSSL", "false");
        try (Connection conn = new com.mysql.cj.jdbc.Driver().connect(url, p)) {
            conn.setReadOnly(true);
            String version;
            try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery("SELECT 1")) { rs.next(); }
            try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery("SELECT VERSION()")) { rs.next(); version = rs.getString(1); }
            List<String> parts = new ArrayList<>();
            boolean allExist = true;
            Map<String, String> names = d.dbNames == null ? RuntimeConfig.Db.defaultDbNames() : d.dbNames;
            for (String name : new LinkedHashSet<>(names.values())) {
                int tables = -1;
                try (PreparedStatement ps = conn.prepareStatement("SELECT COUNT(*) FROM information_schema.schemata WHERE schema_name = ?")) {
                    ps.setString(1, name);
                    try (ResultSet rs = ps.executeQuery()) { rs.next(); if (rs.getInt(1) > 0) tables = 0; }
                }
                if (tables < 0) { parts.add(name + "：不存在"); allExist = false; continue; }
                try (PreparedStatement ps = conn.prepareStatement("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = ?")) {
                    ps.setString(1, name);
                    try (ResultSet rs = ps.executeQuery()) { rs.next(); tables = rs.getInt(1); }
                }
                parts.add(name + "：" + (tables == 0 ? "存在，为空" : "存在，已有 " + tables + " 张表"));
            }
            String detail = "MySQL " + version + "；" + String.join("；", parts);
            return new Result(true, allExist ? "连接成功" : "连接成功，但有库尚未创建", detail, ms(t0));
        } catch (Throwable e) {
            return fail(e, secrets, t0);
        }
    }

    // ---------------- minio ----------------

    public Result minio(RuntimeConfig.Storage s) {
        long t0 = System.nanoTime();
        List<String> secrets = secrets(s.secretKey, s.accessKey);
        try {
            okhttp3.OkHttpClient ok = new okhttp3.OkHttpClient.Builder()
                    .connectTimeout(TIMEOUT).readTimeout(TIMEOUT).writeTimeout(TIMEOUT).callTimeout(TIMEOUT).build();
            io.minio.MinioClient mc = io.minio.MinioClient.builder().endpoint(s.endpoint)
                    .credentials(s.accessKey == null ? "" : s.accessKey, s.secretKey == null ? "" : s.secretKey).httpClient(ok).build();
            String prefix = s.bucketPrefix;
            if (prefix != null && !prefix.isEmpty()) {
                // 桶名 = <前缀>-<桶名>（与迁移引擎、运行时一致）；测试只读，不创建
                java.util.List<String> have = new java.util.ArrayList<>(), missing = new java.util.ArrayList<>();
                for (String b : cn.callfans.framework.migration.StorageSyncEngine.DEFAULT_BUCKETS) {
                    String rb = cn.callfans.framework.migration.StorageSyncEngine.remoteBucket(prefix, b);
                    (mc.bucketExists(io.minio.BucketExistsArgs.builder().bucket(rb).build()) ? have : missing).add(rb);
                }
                return new Result(true, "连接成功", "已存在 " + have.size() + " 个桶" + (missing.isEmpty() ? "" : "，尚不存在 " + missing.size() + " 个（迁移时会创建，需要建桶权限；测试不会创建）"), ms(t0));
            }
            int n = mc.listBuckets().size();
            return new Result(true, "连接成功", "凭据有效，可见 " + n + " 个桶（未填写桶前缀）", ms(t0));
        } catch (Throwable e) {
            return fail(e, secrets, t0);
        }
    }

    // ---------------- 错误概括 ----------------

    private static Result fail(Throwable e, List<String> secrets, long t0) {
        return new Result(false, summarize(e), sanitize(rootMessage(e), secrets), ms(t0));
    }

    /** 只给用户可读的概括。 */
    public static String summarize(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause() == t ? null : t.getCause()) {
            String n = t.getClass().getName();
            String m = String.valueOf(t.getMessage()).toLowerCase(Locale.ROOT);
            if (t instanceof SQLException se) {
                if (se.getErrorCode() == 1045 || "28000".equals(se.getSQLState())) return "认证失败：账号或密码错误";
                if (se.getErrorCode() == 1049) return "库不存在";
                if (se.getErrorCode() == 1044 || se.getErrorCode() == 1142) return "权限不足";
            }
            if (t instanceof io.minio.errors.ErrorResponseException ere) {
                String code = ere.errorResponse() == null ? "" : String.valueOf(ere.errorResponse().code());
                if (Set.of("InvalidAccessKeyId", "SignatureDoesNotMatch", "AccessDenied", "AllAccessDisabled", "InvalidToken", "AuthorizationHeaderMalformed").contains(code)) return "认证失败：凭据无效或无权限";
                if (code.equals("NoSuchBucket")) return "桶不存在";
            }
            if (m.contains("wrongpass") || m.contains("noauth") || m.contains("invalid password") || m.contains("authentication required")
                    || m.contains("access denied") || m.contains("unauthorized")) return "认证失败：账号或密码错误";
            if (t instanceof java.net.UnknownHostException || m.contains("unknownhost") || m.contains("nodename nor servname") || m.contains("unknown host")) return "无法解析主机名";
            if (t instanceof java.net.ConnectException || m.contains("connection refused") || m.contains("connection reset")) return "连接被拒绝";
            if (t instanceof java.net.SocketTimeoutException || t instanceof java.net.http.HttpTimeoutException
                    || t instanceof java.util.concurrent.TimeoutException || n.contains("RedisCommandTimeout") || n.contains("RedisConnectionException") && m.contains("timed out")
                    || m.contains("timed out") || m.contains("timeout")) return "连接超时";
            if (m.contains("ssl") || m.contains("certificate") || m.contains("handshake")) return "TLS/SSL 握手失败（请检查是否应启用 SSL）";
        }
        return "测试失败（" + e.getClass().getSimpleName() + "）";
    }

    private static String rootMessage(Throwable e) {
        Throwable r = e;
        while (r.getCause() != null && r.getCause() != r) r = r.getCause();
        String m = r.getMessage() == null ? r.getClass().getSimpleName() : r.getMessage();
        return m;
    }

    /** 去掉口令、URL 里的 user:pass@，并限制长度与换行。 */
    public static String sanitize(String msg, List<String> secrets) {
        if (msg == null) return "";
        String s = URI_CRED.matcher(msg).replaceAll("$1***@");
        for (String sec : secrets) if (sec != null && !sec.isEmpty()) s = s.replace(sec, "***");
        s = s.replaceAll("(?i)(password|passwd|pwd|secret|token)=[^&\\s,;]*", "$1=***");
        s = s.replaceAll("[\\r\\n\\t]+", " ");
        return s.length() > 200 ? s.substring(0, 200) + "…" : s;
    }

    private static List<String> secrets(String... v) {
        List<String> l = new ArrayList<>();
        for (String x : v) if (x != null && x.length() >= 1) l.add(x);
        return l;
    }

    private static long ms(long t0) { return (System.nanoTime() - t0) / 1_000_000; }
}

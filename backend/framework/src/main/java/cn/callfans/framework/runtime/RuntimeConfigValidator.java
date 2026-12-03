package cn.callfans.framework.runtime;

import java.net.URI;
import java.util.Map;
import java.util.regex.Pattern;

/** 连接信息的格式校验：协议白名单、端口范围、拒绝换行/控制字符。消息面向用户，不含输入值（可能是口令）。 */
public final class RuntimeConfigValidator {
    private static final Pattern HOST = Pattern.compile("^(?:[A-Za-z0-9_](?:[A-Za-z0-9_.\\-]{0,252}))$");
    private static final Pattern IPV6 = Pattern.compile("^\\[[0-9A-Fa-f:.]{2,45}]$");
    private static final Pattern APPNAME = Pattern.compile("^[A-Za-z0-9_.\\-]{1,64}$");
    private static final Pattern DBNAME = Pattern.compile("^[A-Za-z0-9_\\-]{1,64}$");
    private static final Pattern BUCKET = Pattern.compile("^[a-z0-9][a-z0-9.\\-]{0,61}[a-z0-9]$|^[a-z0-9]$");

    private RuntimeConfigValidator() {}

    public static void validate(String section, RuntimeConfig c) {
        switch (section) {
            case "cache" -> cache(c.cache);
            case "job" -> job(c.job);
            case "storage" -> storage(c.storage);
            case "db" -> db(c.db);
            default -> throw new RuntimeConfigException("未知的配置项：" + section);
        }
    }

    public static void cache(RuntimeConfig.Cache c) {
        oneOf("缓存模式", c.mode, "local", "redis");
        noCtl("Redis 主机", c.host, 253);
        noCtl("Redis 密码", c.password, 256);
        if (c.port != null) port("Redis 端口", c.port);
        if (c.database != null && (c.database < 0 || c.database > 255)) throw new RuntimeConfigException("Redis 库编号需在 0–255 之间");
        if ("redis".equals(c.mode)) {
            if (isBlank(c.host)) throw new RuntimeConfigException("使用外部 Redis 时必须填写主机地址");
            if (c.port == null) throw new RuntimeConfigException("使用外部 Redis 时必须填写端口");
        }
        if (!isBlank(c.host)) host("Redis 主机", c.host);
    }

    public static void job(RuntimeConfig.Job j) {
        oneOf("定时模式", j.mode, "local", "xxl");
        noCtl("调度中心地址", j.adminAddresses, 1024);
        noCtl("管理员账号", j.adminUser, 128);
        noCtl("管理员密码", j.adminPassword, 256);
        noCtl("AccessToken", j.accessToken, 256);
        noCtl("执行器 IP", j.executorIp, 253);
        noCtl("执行器名称", j.appname, 64);
        if ("xxl".equals(j.mode) && isBlank(j.adminAddresses)) throw new RuntimeConfigException("使用 XXL-JOB 时必须填写调度中心地址");
        if (!isBlank(j.adminAddresses)) {
            String[] parts = j.adminAddresses.split(",");
            if (parts.length > 5) throw new RuntimeConfigException("调度中心地址最多 5 个");
            for (String p : parts) httpUrl("调度中心地址", p.trim());
        }
        if (!isBlank(j.executorIp)) host("执行器 IP", j.executorIp);
        if (j.executorPort != null) port("执行器端口", j.executorPort);
        if (j.groupId != null && (j.groupId < 1 || j.groupId > 1_000_000)) throw new RuntimeConfigException("执行器分组 ID 不合法");
        if (!isBlank(j.appname) && !APPNAME.matcher(j.appname).matches()) throw new RuntimeConfigException("执行器名称只能包含字母、数字、点、下划线和连字符（最长 64 位）");
    }

    public static void storage(RuntimeConfig.Storage s) {
        oneOf("存储模式", s.mode, "local", "minio");
        noCtl("存储地址", s.endpoint, 512);
        noCtl("accessKey", s.accessKey, 256);
        noCtl("secretKey", s.secretKey, 256);
        noCtl("桶前缀", s.bucketPrefix, 63);
        if (!isBlank(s.endpoint)) httpUrl("存储地址", s.endpoint.trim());
        if (!isBlank(s.bucketPrefix) && !BUCKET.matcher(s.bucketPrefix).matches()) throw new RuntimeConfigException("桶前缀只能包含小写字母、数字、点和连字符");
    }

    public static void db(RuntimeConfig.Db d) {
        oneOf("数据库模式", d.mode, "sqlite", "mysql");
        noCtl("数据库主机", d.host, 253);
        noCtl("数据库账号", d.username, 128);
        noCtl("数据库密码", d.password, 256);
        if (!isBlank(d.host)) host("数据库主机", d.host);
        if (d.port != null) port("数据库端口", d.port);
        if (d.dbNames != null) {
            for (Map.Entry<String, String> e : d.dbNames.entrySet()) {
                if (!e.getKey().matches("standard|gateway|rx")) throw new RuntimeConfigException("未知的库名项：" + e.getKey());
                if (isBlank(e.getValue()) || !DBNAME.matcher(e.getValue()).matches()) throw new RuntimeConfigException("库名只能包含字母、数字、下划线和连字符（最长 64 位）");
            }
        }
    }

    // ---------------- helpers ----------------

    public static boolean isBlank(String s) { return s == null || s.isBlank(); }

    private static void oneOf(String label, String v, String... allowed) {
        for (String a : allowed) if (a.equals(v)) return;
        throw new RuntimeConfigException(label + "不合法");
    }

    /** 拒绝换行、制表符等控制字符（防配置/属性注入）与超长内容。 */
    static void noCtl(String label, String v, int max) {
        if (v == null) return;
        if (v.length() > max) throw new RuntimeConfigException(label + "过长（最多 " + max + " 个字符）");
        for (int i = 0; i < v.length(); i++) {
            char ch = v.charAt(i);
            if (ch < 0x20 || ch == 0x7f) throw new RuntimeConfigException(label + "含有非法字符（换行或控制字符）");
        }
    }

    static void port(String label, int p) {
        if (p < 1 || p > 65535) throw new RuntimeConfigException(label + "需在 1–65535 之间");
    }

    static void host(String label, String h) {
        String v = h.trim();
        if (v.contains("://") || v.contains("/") || v.contains("@") || v.contains("?") || v.contains(" "))
            throw new RuntimeConfigException(label + "只需填写主机名或 IP，不要带协议、路径或账号");
        if (!HOST.matcher(v).matches() && !IPV6.matcher(v).matches())
            throw new RuntimeConfigException(label + "格式不正确（若要填端口请使用单独的端口栏）");
    }

    /** 只允许 http / https，必须有主机名，不允许把账号密码写进 URL。 */
    static void httpUrl(String label, String u) {
        if (isBlank(u)) throw new RuntimeConfigException(label + "不能为空");
        URI uri;
        try {
            uri = new URI(u);
        } catch (Exception e) {
            throw new RuntimeConfigException(label + "格式不正确");
        }
        String scheme = uri.getScheme();
        if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https")))
            throw new RuntimeConfigException(label + "只支持 http:// 或 https://");
        if (uri.getHost() == null || uri.getHost().isEmpty()) throw new RuntimeConfigException(label + "缺少主机名");
        if (uri.getUserInfo() != null) throw new RuntimeConfigException(label + "不要在地址里写账号密码");
        if (uri.getPort() != -1) port(label + "端口", uri.getPort());
    }
}

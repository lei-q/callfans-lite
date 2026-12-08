package cn.callfans.framework.runtime;

import com.fasterxml.jackson.core.type.TypeReference;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.util.*;

/**
 * runtime.json 的业务逻辑：合并保存、脱敏、应用 / 还原（维护 previous 与 lastApplied）、生效指纹。
 * 纯 Java，不依赖 Spring，便于单测；控制器与桌面壳启动保护都按同一份规则。
 * <p>
 * db / storage 只能保存连接信息：mode 固定 sqlite / local（切换生效待实施，需迁移向导）。
 */
public class RuntimeConfigService {
    public static final String PENDING_MSG = "待实施（需迁移向导）";
    private static final Map<String, Set<String>> SECRETS = Map.of(
            "cache", Set.of("password"),
            "job", Set.of("adminPassword", "accessToken"),
            "storage", Set.of("secretKey"),
            "db", Set.of("password"));

    private final RuntimeConfigStore store;

    public RuntimeConfigService(RuntimeConfigStore store) { this.store = store; }

    public RuntimeConfigStore store() { return store; }

    public record SaveResult(RuntimeConfig config, String warning) {}

    public RuntimeConfigStore.Loaded loadState() { return store.load(); }

    public RuntimeConfig current() { return store.load().config(); }

    // ---------------- 合并 / 保存 ----------------

    /** 把 body 合并到已保存的该段配置上（不落盘、不校验 mode 限制）；占位符 ****** 与缺省 = 不修改，空串 = 清空。 */
    public RuntimeConfig merged(String section, Map<String, Object> body) {
        RuntimeConfig base = copy(current());
        Object target = sectionObject(base, section);
        Map<String, Object> m = RuntimeConfigStore.MAPPER.convertValue(target, new TypeReference<LinkedHashMap<String, Object>>() {});
        Set<String> secrets = SECRETS.get(section);
        Set<String> known = new HashSet<>(m.keySet());
        known.addAll(fieldNames(target.getClass()));
        if (body != null) {
            for (Map.Entry<String, Object> e : body.entrySet()) {
                String k = e.getKey();
                Object v = e.getValue();
                if (!known.contains(k) || v == null) continue;
                if ("warning".equals(k)) continue; // 服务端计算
                if (secrets.contains(k) && RuntimeConfig.SECRET_MASK.equals(v)) continue;
                if ("dbNames".equals(k) && v instanceof Map<?, ?> in) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> cur = m.get("dbNames") instanceof Map<?, ?> c ? new LinkedHashMap<>((Map<String, Object>) c) : new LinkedHashMap<>();
                    for (Map.Entry<?, ?> x : in.entrySet()) if (x.getValue() != null) cur.put(String.valueOf(x.getKey()), String.valueOf(x.getValue()).trim());
                    m.put(k, cur);
                    continue;
                }
                if (v instanceof String s) {
                    String t = secrets.contains(k) || "password".equals(k) ? s : s.trim();
                    m.put(k, t.isEmpty() ? null : t);
                } else m.put(k, v);
            }
        }
        // 数字字段允许前端传数字字符串
        try {
            Object merged = RuntimeConfigStore.MAPPER.convertValue(m, target.getClass());
            setSection(base, section, merged);
        } catch (IllegalArgumentException ex) {
            throw new RuntimeConfigException("字段格式不正确（端口、编号等需为数字）");
        }
        return base;
    }

    private static Set<String> fieldNames(Class<?> c) {
        Set<String> s = new HashSet<>();
        for (var f : c.getFields()) s.add(f.getName());
        return s;
    }

    /** 校验并保存某一项的连接信息。 */
    public SaveResult save(String section, Map<String, Object> body, int localDynamicJobs) {
        RuntimeConfig cfg = merged(section, body);
        switch (section) {
            // 模式只能由迁移向导改（数据要跟着搬）；这里只允许保存连接信息，模式必须与已保存的一致
            case "db" -> { if (!current().db.mode.equals(cfg.db.mode)) throw new RuntimeConfigException("数据库模式只能通过「数据迁移向导」切换，这里只能保存连接信息"); }
            case "storage" -> { if (!current().storage.mode.equals(cfg.storage.mode)) throw new RuntimeConfigException("存储模式只能通过「数据迁移向导」切换，这里只能保存连接信息"); }
            default -> { }
        }
        RuntimeConfigValidator.validate(section, cfg);
        String warning = null;
        if ("job".equals(section)) {
            if ("xxl".equals(cfg.job.mode) && localDynamicJobs > 0) {
                warning = "当前有 " + localDynamicJobs + " 个本机动态任务（lite_job trigger_status=1）不会被带到调度中心，切换后需要重新创建";
            }
            cfg.job.warning = warning;
        }
        write(cfg);
        return new SaveResult(cfg, warning);
    }

    // ---------------- 应用 / 还原 ----------------

    /** 登记「应用」：previous = 切换前生效的配置，lastApplied = 现在要生效的配置。调用方随后触发后端重启。 */
    public RuntimeConfig apply(String appliedFingerprint) {
        RuntimeConfig cfg = current();
        RuntimeConfigValidator.cache(cfg.cache);
        RuntimeConfigValidator.job(cfg.job);
        if (fingerprint(cfg).equals(appliedFingerprint)) throw new RuntimeConfigException("没有待生效的更改");
        RuntimeConfig prev = snapshot(cfg);
        prev.cache = cfg.lastApplied != null ? copy(cfg.lastApplied).cache : new RuntimeConfig.Cache();
        prev.job = cfg.lastApplied != null ? copy(cfg.lastApplied).job : new RuntimeConfig.Job();
        cfg.previous = prev;
        cfg.lastApplied = snapshot(cfg);
        cfg.switchedAt = OffsetDateTime.now().toString();
        write(cfg);
        return cfg;
    }

    /**
     * 还原：to=previous 回到 previous 快照（没有则等同 standard）；to=standard 把缓存/定时切回标准、保留其余连接信息。
     */
    public RuntimeConfig rollback(String to, String appliedFingerprint) {
        RuntimeConfig cfg = current();
        RuntimeConfig target;
        if ("standard".equals(to) || cfg.previous == null) {
            target = copy(cfg);
            target.cache.mode = "local";
            target.job.mode = "local";
            target.job.warning = null;
            target.previous = snapshot(cfg);
        } else if ("previous".equals(to)) {
            target = copy(cfg.previous);
            target.previous = null;
            // 数据库 / 存储的模式只能由迁移向导切换（数据要跟着搬），不能被「还原上一份快照」悄悄改回去
            target.db = copy(cfg).db;
            target.storage = copy(cfg).storage;
        } else {
            throw new RuntimeConfigException("未知的还原目标：" + to);
        }
        if (fingerprint(target).equals(appliedFingerprint)) throw new RuntimeConfigException("当前运行的已经是该配置，无需还原");
        target.lastApplied = snapshot(target);
        target.switchedAt = OffsetDateTime.now().toString();
        write(target);
        return target;
    }

    /**
     * 迁移向导专用：把数据库 / 存储的运行模式切到 mysql / minio（连接信息须已保存）。数据必须已迁移并校验通过——这里不检查，由向导保证。
     * previous = 切换前的整份配置；调用方随后触发后端重启。
     */
    public RuntimeConfig cutover(boolean db, boolean storage) {
        RuntimeConfig cfg = current();
        RuntimeConfig prev = snapshot(cfg);
        if (db) { cfg.db.mode = "mysql"; RuntimeConfigValidator.db(cfg.db); if (RuntimeConfigValidator.isBlank(cfg.db.host)) throw new RuntimeConfigException("请先填写数据库主机地址"); }
        if (storage) { cfg.storage.mode = "minio"; RuntimeConfigValidator.storage(cfg.storage); if (RuntimeConfigValidator.isBlank(cfg.storage.endpoint)) throw new RuntimeConfigException("请先填写存储地址"); }
        cfg.previous = prev;
        cfg.lastApplied = snapshot(cfg);
        cfg.switchedAt = OffsetDateTime.now().toString();
        write(cfg);
        return cfg;
    }

    /** 迁移向导专用：数据已搬回本地后，把数据库 / 存储模式改回 sqlite / local（保留连接信息）。 */
    public RuntimeConfig revertData(boolean db, boolean storage) {
        RuntimeConfig cfg = current();
        RuntimeConfig prev = snapshot(cfg);
        if (db) cfg.db.mode = "sqlite";
        if (storage) cfg.storage.mode = "local";
        cfg.previous = prev;
        cfg.lastApplied = snapshot(cfg);
        cfg.switchedAt = OffsetDateTime.now().toString();
        write(cfg);
        return cfg;
    }

    private void write(RuntimeConfig cfg) {
        try {
            store.save(cfg);
        } catch (IOException e) {
            throw new RuntimeConfigException("保存配置文件失败（" + e.getClass().getSimpleName() + "），请检查数据目录权限");
        }
    }

    // ---------------- 脱敏 ----------------

    /** 给前端的视图：凭据一律 ******（未设置为空串），并带 configured 标记；不含 previous / lastApplied 内容。 */
    public Map<String, Object> masked(RuntimeConfig c) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("schemaVersion", c.schemaVersion);
        out.put("cache", maskSection("cache", c.cache));
        out.put("job", maskSection("job", c.job));
        out.put("storage", maskSection("storage", c.storage));
        out.put("db", maskSection("db", c.db));
        out.put("switchedAt", c.switchedAt);
        out.put("hasPrevious", c.previous != null);
        return out;
    }

    private Map<String, Object> maskSection(String section, Object obj) {
        Map<String, Object> m = RuntimeConfigStore.MAPPER.convertValue(obj, new TypeReference<LinkedHashMap<String, Object>>() {});
        Map<String, Boolean> configured = new LinkedHashMap<>();
        for (String k : SECRETS.get(section)) {
            Object v = m.get(k);
            boolean set = v instanceof String s && !s.isEmpty();
            configured.put(k, set);
            m.put(k, set ? RuntimeConfig.SECRET_MASK : "");
        }
        m.put("configured", configured);
        return m;
    }

    // ---------------- 指纹 ----------------

    /** 只覆盖会影响后端启动的内容（缓存 + 定时）；local 模式下忽略连接字段。 */
    public static String fingerprint(RuntimeConfig c) {
        StringBuilder sb = new StringBuilder();
        if ("redis".equals(c.cache.mode)) {
            sb.append("cache=redis|").append(c.cache.host).append('|').append(c.cache.port).append('|').append(c.cache.database)
                    .append('|').append(c.cache.password).append('|').append(Boolean.TRUE.equals(c.cache.ssl));
        } else sb.append("cache=local");
        sb.append('\n');
        if ("xxl".equals(c.job.mode)) {
            sb.append("job=xxl|").append(c.job.adminAddresses).append('|').append(c.job.adminUser).append('|').append(c.job.adminPassword)
                    .append('|').append(c.job.accessToken).append('|').append(c.job.executorIp).append('|').append(c.job.executorPort)
                    .append('|').append(c.job.groupId).append('|').append(c.job.appname);
        } else sb.append("job=local");
        // 数据库 / 存储：标准模式不参与指纹（与旧版本的指纹保持一致）
        if ("mysql".equals(c.db.mode)) {
            sb.append("\ndb=mysql|").append(c.db.host).append('|').append(c.db.port).append('|').append(c.db.username).append('|').append(c.db.password)
                    .append('|').append(c.db.dbNames == null ? null : c.db.dbNames.get("standard"));
        }
        if ("minio".equals(c.storage.mode)) {
            sb.append("\nstorage=minio|").append(c.storage.endpoint).append('|').append(c.storage.accessKey).append('|').append(c.storage.secretKey)
                    .append('|').append(c.storage.bucketPrefix);
        }
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(sb.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    // ---------------- 内部 ----------------

    public static RuntimeConfig copy(RuntimeConfig c) {
        return RuntimeConfigStore.MAPPER.convertValue(RuntimeConfigStore.MAPPER.convertValue(c, Map.class), RuntimeConfig.class);
    }

    static RuntimeConfig snapshot(RuntimeConfig c) {
        RuntimeConfig s = copy(c);
        s.previous = null;
        s.lastApplied = null;
        s.switchedAt = null;
        return RuntimeConfigStore.normalize(s);
    }

    private static Object sectionObject(RuntimeConfig c, String section) {
        return switch (section) {
            case "cache" -> c.cache;
            case "job" -> c.job;
            case "storage" -> c.storage;
            case "db" -> c.db;
            default -> throw new RuntimeConfigException("未知的配置项：" + section);
        };
    }

    private static void setSection(RuntimeConfig c, String section, Object v) {
        switch (section) {
            case "cache" -> c.cache = (RuntimeConfig.Cache) v;
            case "job" -> c.job = (RuntimeConfig.Job) v;
            case "storage" -> c.storage = (RuntimeConfig.Storage) v;
            case "db" -> c.db = (RuntimeConfig.Db) v;
            default -> throw new RuntimeConfigException("未知的配置项：" + section);
        }
    }
}

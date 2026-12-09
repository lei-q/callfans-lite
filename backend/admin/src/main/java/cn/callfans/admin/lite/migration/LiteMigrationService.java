package cn.callfans.admin.lite.migration;

import cn.callfans.framework.migration.*;
import cn.callfans.framework.runtime.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.sql.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;

/**
 * 「高性能模式」数据迁移向导的后台：预检 → 备份 → 试迁移 → 停写切换 → 回滚。
 * <ul>
 *   <li>同一时间只有一个任务；任务在后台线程跑，前端轮询 {@link #current()}。</li>
 *   <li>连接信息一律取自已保存的 runtime.json，接口不接收凭据；日志与报告只有表名、数量、类别，没有行内容和凭据。</li>
 *   <li>切换（cutover）：停写 → 快照 → 导入 → 校验 → 文件同步与校验 → 确认源库期间没有新写入 → 写配置。任一步失败都不改配置、自动解除停写。</li>
 *   <li>回滚（rollback）：停写 → 用切换前备份建新 SQLite → 从 MySQL 反向导出 → 校验 → 拉回文件 → 换上新文件 → 改回配置。旧文件改名保留，不删除。</li>
 *   <li>目标库只有在「是向导自己之前灌过的库」时才允许清空重导；其他非空库一律拒绝。</li>
 * </ul>
 */
@Service
public class LiteMigrationService {
    private static final Logger log = LoggerFactory.getLogger(LiteMigrationService.class);
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private static final int MAX_ATTEMPTS = 3;

    public static final class Step {
        public String name;
        public String status = "running";   // running | ok | failed | skipped
        public String detail = "";
        public long millis;
    }

    public static final class Job {
        public String id = UUID.randomUUID().toString().substring(0, 8);
        public String kind;
        public volatile String status = "running";   // running | ok | failed
        public volatile String message = "";
        public long startedAt = System.currentTimeMillis();
        public volatile long millis;
        public final List<Step> steps = new CopyOnWriteArrayList<>();
        public final List<String> log = new CopyOnWriteArrayList<>();
        public final Map<String, Object> summary = new ConcurrentHashMap<>();
        public volatile boolean restartRequired;
        public String reportFile;

        void log(String m) { log.add(m); if (log.size() > 400) log.remove(0); }
    }

    /** 向导自己的持久状态（切换前备份位置、「自己灌过」的目标库标记）。不含任何凭据。 */
    public static final class State {
        public String backupFile;          // 最近一次切换前的 SQLite 备份
        public String ownedDb;             // host:port/库名：向导灌过数据，可以清空重导
        public String cutoverAt;
        public boolean storageMigrated;
    }

    private final Environment env;
    private final MaintenanceGate gate;
    private final RuntimeConfigService cfgService;
    private final Path home;
    private final ExecutorService exec = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "lite-migration"); t.setDaemon(true); return t; });
    private volatile Job current;

    public LiteMigrationService(Environment env, MaintenanceGate gate) {
        this.env = env;
        this.gate = gate;
        this.home = Paths.get(env.getProperty("callfans.home", System.getProperty("user.home") + "/.callfans"));
        this.cfgService = new RuntimeConfigService(new RuntimeConfigStore(home));
    }

    public Job current() { return current; }

    public boolean gateOn() { return gate.isOn(); }

    public synchronized Job start(String kind) {
        if (current != null && "running".equals(current.status)) throw new RuntimeConfigException("已有迁移任务在运行，请等待完成");
        if (!Set.of("precheck", "backup", "trial", "cutover", "rollback").contains(kind)) throw new RuntimeConfigException("未知的迁移步骤：" + kind);
        String mode = env.getProperty("callfans.db.mode", "sqlite"), smode = env.getProperty("callfans.storage.mode", "local");
        boolean migrated = "mysql".equals(mode) || "minio".equals(smode);
        if (!"rollback".equals(kind) && migrated) throw new RuntimeConfigException("当前已经在高性能模式（数据库或存储已切换），请使用「回滚」");
        if ("rollback".equals(kind) && !migrated) throw new RuntimeConfigException("当前是标准模式，没有可回滚的内容");
        Job j = new Job();
        j.kind = kind;
        current = j;
        exec.submit(() -> run(j));
        return j;
    }

    // ------------------------------------------------------------------ 主流程

    private void run(Job j) {
        long t0 = System.nanoTime();
        try {
            switch (j.kind) {
                case "precheck" -> precheck(j);
                case "backup" -> backup(j);
                case "trial" -> trial(j);
                case "cutover" -> cutover(j);
                case "rollback" -> rollback(j);
                default -> throw new IllegalStateException();
            }
            j.status = "ok";
            if (j.message.isEmpty()) j.message = "完成";
        } catch (StepFailed e) {
            j.status = "failed";
            j.message = e.getMessage();
        } catch (Throwable e) {
            j.status = "failed";
            j.message = "失败（" + e.getClass().getSimpleName() + "）";
            log.warn("迁移任务 {} 失败：{}", j.kind, e.getClass().getSimpleName());
        } finally {
            if (!"cutover".equals(j.kind) && !"rollback".equals(j.kind) || !"ok".equals(j.status)) gate.off();
            j.millis = (System.nanoTime() - t0) / 1_000_000;
            writeReport(j);
        }
    }

    static final class StepFailed extends RuntimeException {
        StepFailed(String m) { super(m); }
    }

    private interface Body<T> { T run() throws Exception; }

    private <T> T step(Job j, String name, Body<T> b) {
        Step s = new Step();
        s.name = name;
        j.steps.add(s);
        long t0 = System.nanoTime();
        try {
            T r = b.run();
            s.status = "ok";
            return r;
        } catch (StepFailed e) {
            s.status = "failed";
            s.detail = e.getMessage();
            throw e;
        } catch (Throwable e) {
            s.status = "failed";
            s.detail = describe(e);
            throw new StepFailed(name + "失败：" + s.detail);
        } finally {
            s.millis = (System.nanoTime() - t0) / 1_000_000;
        }
    }

    /** 错误只给类别，不带原文（原文可能含地址、账号）。 */
    static String describe(Throwable e) {
        if (e instanceof SQLException se) {
            if (se.getErrorCode() == 1045) return "数据库认证失败：账号或密码错误";
            if (se.getErrorCode() == 1044 || se.getErrorCode() == 1142 || se.getErrorCode() == 1227) return "数据库权限不足";
            if (se.getErrorCode() == 1049) return "数据库不存在且无建库权限";
            return "数据库错误（code=" + se.getErrorCode() + "，state=" + se.getSQLState() + "）";
        }
        for (Throwable t = e; t != null; t = t.getCause() == t ? null : t.getCause()) {
            // 建表脚本失败：只给 SQL 错误码和建表语句里的错误说明（DDL，不含数据和凭据），限制长度
            if (t instanceof SQLException se && e instanceof org.springframework.jdbc.datasource.init.ScriptException)
                return "建表脚本执行失败（code=" + se.getErrorCode() + "：" + String.valueOf(se.getMessage()).replaceAll("\\s+", " ").substring(0, Math.min(160, String.valueOf(se.getMessage()).length())) + "）";
            if (t instanceof java.net.ConnectException) return "连接被拒绝";
            if (t instanceof java.net.UnknownHostException) return "无法解析主机名";
            if (t instanceof java.net.SocketTimeoutException) return "连接超时";
            if (t instanceof SQLException se && se.getErrorCode() == 1045) return "数据库认证失败：账号或密码错误";
        }
        String n = e.getClass().getSimpleName();
        if (n.contains("CommunicationsException")) return "无法连接数据库（请检查地址、端口、防火墙）";
        if (e instanceof IllegalStateException && e.getMessage() != null && e.getMessage().startsWith("目标库不是空库")) return e.getMessage();
        return n;
    }

    // ------------------------------------------------------------------ 连接

    private RuntimeConfig cfg() { return cfgService.current(); }

    private Path sqliteFile() {
        return Paths.get(env.getProperty("callfans.db.sqlite.path", home.resolve("db/app.sqlite").toString())).toAbsolutePath();
    }

    private static String mysqlUrl(RuntimeConfig.Db d, String db) {
        return "jdbc:mysql://" + d.host + ":" + (d.port == null ? 3306 : d.port) + "/" + (db == null ? "" : db)
                + "?useUnicode=true&characterEncoding=utf8&useSSL=false&allowPublicKeyRetrieval=true&rewriteBatchedStatements=true"
                + "&zeroDateTimeBehavior=convertToNull&connectTimeout=10000&serverTimezone=Asia/Shanghai";
    }

    private Connection mysql(RuntimeConfig.Db d, String db) throws SQLException {
        return DriverManager.getConnection(mysqlUrl(d, db), d.username == null ? "" : d.username, d.password == null ? "" : d.password);
    }

    private static String dbName(RuntimeConfig.Db d) {
        String n = d.dbNames == null ? null : d.dbNames.get("standard");
        return n == null || n.isBlank() ? "callfans-standard" : n;
    }

    private static String dbKey(RuntimeConfig.Db d) { return d.host + ":" + (d.port == null ? 3306 : d.port) + "/" + dbName(d); }

    private Connection sqliteRo(Path f) throws SQLException {
        org.sqlite.SQLiteConfig c = new org.sqlite.SQLiteConfig();
        c.setReadOnly(true);
        return DriverManager.getConnection("jdbc:sqlite:" + f, c.toProperties());
    }

    private StorageSyncEngine storageEngine(RuntimeConfig.Storage s, boolean overwrite, boolean verifyAll, Job j) {
        StorageSyncEngine.Config c = new StorageSyncEngine.Config();
        c.source = home.resolve("storage");
        c.bucketPrefix = s.bucketPrefix == null ? "" : s.bucketPrefix;
        c.overwrite = overwrite;
        c.verifyAll = verifyAll;
        return new StorageSyncEngine(c, new MinioObjectStore(s.endpoint, s.accessKey == null ? "" : s.accessKey, s.secretKey == null ? "" : s.secretKey), j::log);
    }

    private static boolean storageConfigured(RuntimeConfig c) { return !RuntimeConfigValidator.isBlank(c.storage.endpoint); }

    // ------------------------------------------------------------------ 状态文件

    private Path dir(String name) throws IOException {
        Path d = home.resolve(name);
        Files.createDirectories(d);
        try { Files.setPosixFilePermissions(d, PosixFilePermissions.fromString("rwx------")); } catch (UnsupportedOperationException ignored) { /* 非 POSIX */ }
        return d;
    }

    public State state() {
        try {
            Path f = home.resolve("migration/state.json");
            if (Files.isRegularFile(f)) return JSON.readValue(f.toFile(), State.class);
        } catch (Exception e) { log.warn("读取迁移状态失败：{}", e.getClass().getSimpleName()); }
        return new State();
    }

    private void saveState(State s) throws IOException {
        Path f = dir("migration").resolve("state.json");
        writeSecure(f, JSON.writeValueAsBytes(s));
    }

    private static void writeSecure(Path f, byte[] data) throws IOException {
        if (!Files.exists(f)) {
            try { Files.createFile(f, java.nio.file.attribute.PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"))); }
            catch (UnsupportedOperationException e) { Files.createFile(f); }
        }
        Files.write(f, data);
    }

    private void writeReport(Job j) {
        try {
            Path f = dir("migration").resolve(LocalDateTime.now().format(TS) + "-" + j.kind + ".json");
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("kind", j.kind); m.put("status", j.status); m.put("message", j.message); m.put("millis", j.millis);
            m.put("steps", j.steps); m.put("summary", j.summary); m.put("log", j.log);
            writeSecure(f, JSON.writeValueAsBytes(m));
            j.reportFile = f.getFileName().toString();
        } catch (Exception e) { log.warn("写迁移报告失败：{}", e.getClass().getSimpleName()); }
    }

    // ------------------------------------------------------------------ 快照

    /** 用 VACUUM INTO 取一致的 SQLite 快照（不阻塞应用的读写）。 */
    private Path snapshot(Path target) throws Exception {
        Files.createDirectories(target.getParent());
        Files.deleteIfExists(target);
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + sqliteFile()); Statement st = c.createStatement()) {
            st.execute("VACUUM INTO '" + target.toString().replace("'", "''") + "'");
        }
        try { Files.setPosixFilePermissions(target, PosixFilePermissions.fromString("rw-------")); } catch (UnsupportedOperationException ignored) { /* 非 POSIX */ }
        return target;
    }

    private static long dataVersion(Connection c) throws SQLException {
        try (Statement st = c.createStatement(); ResultSet r = st.executeQuery("PRAGMA data_version")) { r.next(); return r.getLong(1); }
    }

    // ------------------------------------------------------------------ 1. 预检

    private void precheck(Job j) {
        RuntimeConfig c = cfg();
        if (RuntimeConfigValidator.isBlank(c.db.host)) throw new StepFailed("请先在「数据库」里填写并保存 MySQL 连接信息");
        State st = state();
        String db = dbName(c.db);
        step(j, "数据库连接", () -> {
            try (Connection s = mysql(c.db, null); Statement x = s.createStatement(); ResultSet r = x.executeQuery("select version()")) {
                r.next();
                String v = r.getString(1);
                j.summary.put("mysqlVersion", v);
                if (!v.startsWith("8.") && !v.startsWith("9.")) throw new StepFailed("需要 MySQL 8 及以上（当前 " + v + "）");
                return null;
            }
        });
        step(j, "目标库状态", () -> {
            try (Connection s = mysql(c.db, null)) {
                boolean exists;
                try (PreparedStatement ps = s.prepareStatement("select count(*) from information_schema.schemata where schema_name=?")) {
                    ps.setString(1, db);
                    try (ResultSet r = ps.executeQuery()) { r.next(); exists = r.getInt(1) > 0; }
                }
                int tables = exists ? MysqlSchemaInstaller.tableCount(s, db) : 0;
                j.summary.put("targetDb", db);
                j.summary.put("targetTables", tables);
                if (!exists || tables == 0) { j.log(exists ? "目标库为空，试迁移时会自动建表" : "目标库不存在，试迁移时会自动创建并建表"); return null; }
                if (!dbKey(c.db).equals(st.ownedDb)) {
                    try (Connection d = mysql(c.db, db); Connection src = sqliteRo(sqliteFile())) {
                        DbMigrationEngine.Report r = new DbMigrationEngine(src, d, j::log).preCheck();
                        j.summary.put("schemaWarnings", r.warnings.size());
                        if (!r.ok()) throw new StepFailed("目标库已有数据且不是向导导入的，不会覆盖：" + r.errors.stream().limit(3).toList());
                    }
                } else j.log("目标库是向导之前导入过的库，试迁移会清空后重导");
                return null;
            }
        });
        if (storageConfigured(c)) {
            step(j, "存储预检", () -> {
                StorageSyncEngine.Report r = storageEngine(c.storage, false, false, j).preCheck();
                j.summary.put("storageObjects", r.localObjects.values().stream().mapToLong(Long::longValue).sum());
                j.summary.put("storageBytes", r.localBytes.values().stream().mapToLong(Long::longValue).sum());
                r.warnings.forEach(j::log);
                if (!r.ok()) throw new StepFailed("存储预检未通过：" + r.errors.stream().limit(3).toList());
                return null;
            });
        } else step(j, "存储预检", () -> { j.log("未配置对象存储：文件仍留在本机，只迁移数据库"); return null; });
        if (c.storage.endpoint != null && c.storage.endpoint.startsWith("http://")) j.log("提示：存储地址是 http（明文），访问密钥和文件内容会明文经过网络，生产环境建议用 https");
        j.message = "预检通过";
    }

    // ------------------------------------------------------------------ 2. 备份

    private void backup(Job j) {
        Path f = step(j, "生成 SQLite 快照", () -> snapshot(dir("backup").resolve("manual-" + LocalDateTime.now().format(TS) + ".sqlite")));
        step(j, "校验快照", () -> {
            try (Connection c = sqliteRo(f); Statement st = c.createStatement(); ResultSet r = st.executeQuery("PRAGMA integrity_check")) {
                r.next();
                if (!"ok".equals(r.getString(1))) throw new StepFailed("快照完整性检查未通过");
                return null;
            }
        });
        j.summary.put("file", f.getFileName().toString());
        j.summary.put("bytes", f.toFile().length());
        j.message = "备份已保存：" + f;
    }

    // ------------------------------------------------------------------ 3. 试迁移

    private void trial(Job j) {
        RuntimeConfig c = cfg();
        if (RuntimeConfigValidator.isBlank(c.db.host)) throw new StepFailed("请先在「数据库」里填写并保存 MySQL 连接信息");
        Path snap = null;
        try {
            snap = step(j, "取数据快照", () -> snapshot(dir("migration").resolve("trial-snapshot.sqlite")));
            dbTransfer(j, c, snap);
            if (storageConfigured(c)) storageTransfer(j, c, false);
            j.message = "试迁移通过：数据已导入并校验一致。正式切换时会停写后重新导入。";
        } finally {
            if (snap != null) try { Files.deleteIfExists(snap); } catch (IOException ignored) { /* 临时文件 */ }
        }
    }

    /** 建表（空库时）→ 导入 → 校验。snap 是 SQLite 快照。 */
    private void dbTransfer(Job j, RuntimeConfig c, Path snap) {
        String db = dbName(c.db);
        State st = state();
        boolean[] fresh = {false};
        step(j, "建表", () -> {
            try (Connection s = mysql(c.db, null)) {
                boolean exists;
                try (PreparedStatement ps = s.prepareStatement("select count(*) from information_schema.schemata where schema_name=?")) {
                    ps.setString(1, db);
                    try (ResultSet r = ps.executeQuery()) { r.next(); exists = r.getInt(1) > 0; }
                }
                if (exists && MysqlSchemaInstaller.tableCount(s, db) > 0) { j.log("目标库已有表结构，跳过建表"); return null; }
                int n = new MysqlSchemaInstaller(j::log).install(s, db);
                fresh[0] = true;   // 刚建出来的库（里面只有建表脚本带的少量种子数据）归向导所有，可以清空重导
                st.ownedDb = dbKey(c.db);
                saveState(st);
                j.summary.put("tablesCreated", n);
                return null;
            }
        });
        boolean owned = fresh[0] || dbKey(c.db).equals(state().ownedDb);
        try (Connection src = sqliteRo(snap); Connection dst = mysql(c.db, db)) {
            DbMigrationEngine e = new DbMigrationEngine(src, dst, m -> { });
            step(j, "数据库预检", () -> {
                DbMigrationEngine.Report r = e.preCheck();
                List<String> errs = r.errors.stream().filter(x -> !(owned && x.startsWith("目标表不是空的"))).toList();
                if (!owned && errs.stream().anyMatch(x -> x.startsWith("目标库缺表")))
                    throw new StepFailed("目标库里已有内容，且不是向导建的、结构也不完整，不会改动它。请换一个空库（或不存在的库名）");
                if (!errs.isEmpty()) throw new StepFailed("预检未通过：" + errs.stream().limit(3).toList() + (errs.size() > 3 ? " 等 " + errs.size() + " 项" : ""));
                if (!owned && r.targetRows.values().stream().anyMatch(n -> n > 0)) throw new StepFailed("目标库有数据且不是向导导入的，不会覆盖");
                return null;
            });
            DbMigrationEngine.Report mig = step(j, "导入数据", () -> {
                DbMigrationEngine.Report r = e.migrate(true);
                st.ownedDb = dbKey(c.db);
                saveState(st);                                   // 一旦开始灌数据就标记「这是向导的库」
                long rows = r.migratedRows.values().stream().mapToLong(Long::longValue).sum();
                j.summary.put("rowsMigrated", rows);
                j.summary.put("tables", r.migratedRows.size());
                j.summary.put("migrateMillis", r.millis);
                r.warnings.stream().limit(20).forEach(j::log);
                if (!r.ok()) throw new StepFailed("导入未通过：失败行 " + r.failedRows.size() + " 条（见报告）" + (r.errors.isEmpty() ? "" : "；" + r.errors.get(0)));
                return r;
            });
            step(j, "校验数据", () -> {
                DbMigrationEngine.Report v = e.verify();
                j.summary.put("verifyMillis", v.millis);
                if (!v.ok()) {
                    v.mismatches.entrySet().stream().limit(20).forEach(x -> j.log("不一致：" + x.getKey() + "：" + x.getValue()));
                    throw new StepFailed("校验未通过：" + v.mismatches.size() + " 处不一致");
                }
                return null;
            });
        } catch (SQLException ex) {
            throw new StepFailed("数据库错误：" + describe(ex));
        }
    }

    private void storageTransfer(Job j, RuntimeConfig c, boolean full) {
        step(j, "同步文件", () -> {
            StorageSyncEngine.Report r = storageEngine(c.storage, false, full, j).sync();
            j.summary.put("filesTransferred", r.transferred.values().stream().mapToLong(Long::longValue).sum());
            j.summary.put("filesSkipped", r.skipped.values().stream().mapToLong(Long::longValue).sum());
            if (!r.ok()) throw new StepFailed("文件同步未通过：" + summarize(r));
            return null;
        });
        step(j, "校验文件", () -> {
            StorageSyncEngine.Report r = storageEngine(c.storage, false, full, j).verify();
            j.summary.put("filesVerified", r.sampled);
            if (!r.ok()) throw new StepFailed("文件校验未通过：" + summarize(r));
            return null;
        });
    }

    private static String summarize(StorageSyncEngine.Report r) {
        List<String> all = new ArrayList<>(r.errors);
        all.addAll(r.failed);
        all.addAll(r.conflicts);
        r.mismatches.forEach((k, v) -> all.add(k + "：" + v));
        return all.size() + " 项（" + String.join("；", all.stream().limit(2).toList()) + (all.size() > 2 ? " …" : "") + "）";
    }

    // ------------------------------------------------------------------ 4. 切换

    private void cutover(Job j) {
        RuntimeConfig c = cfg();
        if (RuntimeConfigValidator.isBlank(c.db.host)) throw new StepFailed("请先在「数据库」里填写并保存 MySQL 连接信息");
        boolean withStorage = storageConfigured(c);
        step(j, "停写", () -> { gate.on(); return null; });
        try {
            Path snap = dir("migration").resolve("cutover-snapshot.sqlite");
            boolean stable = false;
            try (Connection watch = DriverManager.getConnection("jdbc:sqlite:" + sqliteFile())) {
                for (int attempt = 1; attempt <= MAX_ATTEMPTS && !stable; attempt++) {
                    if (attempt > 1) j.log("源库在迁移期间又有写入，第 " + attempt + " 次重新迁移");
                    long v0 = dataVersion(watch);
                    step(j, "取数据快照", () -> snapshot(snap));
                    dbTransfer(j, c, snap);
                    if (withStorage) storageTransfer(j, c, true);
                    stable = dataVersion(watch) == v0;
                }
            }
            if (!stable) throw new StepFailed("连续 " + MAX_ATTEMPTS + " 次迁移期间源库都有新写入（后台任务在写），未切换。可稍后重试");
            step(j, "保存切换前备份", () -> {
                Path keep = dir("backup").resolve("pre-cutover-" + LocalDateTime.now().format(TS) + ".sqlite");
                Files.move(snap, keep, StandardCopyOption.REPLACE_EXISTING);
                State st = state();
                st.backupFile = keep.toString();
                st.cutoverAt = LocalDateTime.now().toString();
                st.storageMigrated = withStorage;
                saveState(st);
                j.summary.put("backup", keep.getFileName().toString());
                return null;
            });
            step(j, "写入切换配置", () -> { cfgService.cutover(true, withStorage); return null; });
            j.restartRequired = true;
            j.message = "数据已迁移并校验通过，配置已切换。重启后端后生效；重启前系统保持只读（最长 15 分钟）。";
        } catch (RuntimeException e) {
            gate.off();
            try { Files.deleteIfExists(dir("migration").resolve("cutover-snapshot.sqlite")); } catch (IOException ignored) { /* 临时文件 */ }
            throw e;
        } catch (Exception e) {
            gate.off();
            throw new StepFailed("切换失败：" + describe(e));
        }
    }

    // ------------------------------------------------------------------ 5. 回滚

    private void rollback(Job j) {
        RuntimeConfig c = cfg();
        State st = state();
        boolean dbBack = "mysql".equals(env.getProperty("callfans.db.mode", "sqlite"));
        boolean storageBack = "minio".equals(env.getProperty("callfans.storage.mode", "local"));
        step(j, "停写", () -> { gate.on(); return null; });
        try {
            Path fresh = home.resolve("db").resolve("app.sqlite.rollback-new");
            if (dbBack) {
                if (st.backupFile == null || !Files.isRegularFile(Path.of(st.backupFile)))
                    throw new StepFailed("找不到切换前的备份文件，无法回滚数据库（备份应在 ~/.callfans/backup/）");
                step(j, "准备本机数据库文件", () -> {
                    Files.createDirectories(fresh.getParent());
                    Files.copy(Path.of(st.backupFile), fresh, StandardCopyOption.REPLACE_EXISTING);
                    return null;
                });
                step(j, "从 MySQL 反向导出", () -> {
                    try (Connection my = mysql(c.db, dbName(c.db)); Connection lite = DriverManager.getConnection("jdbc:sqlite:" + fresh)) {
                        DbMigrationEngine.Report r = new DbReverseExporter(my, lite, m -> { }).export();
                        j.summary.put("rowsExported", r.migratedRows.values().stream().mapToLong(Long::longValue).sum());
                        r.warnings.stream().limit(20).forEach(j::log);
                        if (!r.ok()) throw new StepFailed("反向导出未通过：" + (r.errors.isEmpty() ? r.failedRows.size() + " 张表失败" : r.errors.get(0)));
                        return null;
                    }
                });
                step(j, "校验导出结果", () -> {
                    try (Connection my = mysql(c.db, dbName(c.db)); Connection lite = sqliteRo(fresh)) {
                        DbMigrationEngine.Report v = new DbMigrationEngine(lite, my, m -> { }).verify();
                        if (!v.ok()) {
                            v.mismatches.entrySet().stream().limit(20).forEach(x -> j.log("不一致：" + x.getKey() + "：" + x.getValue()));
                            throw new StepFailed("校验未通过：" + v.mismatches.size() + " 处不一致，本机数据库文件未被替换");
                        }
                        return null;
                    }
                });
            }
            if (storageBack) {
                step(j, "拉回文件", () -> {
                    StorageSyncEngine.Config sc = new StorageSyncEngine.Config();
                    sc.source = home.resolve("storage");
                    sc.bucketPrefix = c.storage.bucketPrefix == null ? "" : c.storage.bucketPrefix;
                    StorageSyncEngine.Report r = new StorageSyncEngine(sc, new MinioObjectStore(c.storage.endpoint,
                            c.storage.accessKey == null ? "" : c.storage.accessKey, c.storage.secretKey == null ? "" : c.storage.secretKey), j::log).pull();
                    j.summary.put("filesPulled", r.transferred.values().stream().mapToLong(Long::longValue).sum());
                    if (!r.ok()) throw new StepFailed("文件拉回未通过：" + summarize(r));
                    return null;
                });
            }
            if (dbBack) {
                step(j, "换上本机数据库文件", () -> {
                    Path live = sqliteFile();
                    String stamp = LocalDateTime.now().format(TS);
                    for (String suf : new String[]{"", "-wal", "-shm"}) {
                        Path p = Paths.get(live + suf);
                        if (Files.exists(p)) Files.move(p, Paths.get(live + ".pre-rollback-" + stamp + suf), StandardCopyOption.REPLACE_EXISTING);
                    }
                    Files.move(fresh, live, StandardCopyOption.ATOMIC_MOVE);
                    j.summary.put("oldSqliteKeptAs", live.getFileName() + ".pre-rollback-" + stamp);
                    return null;
                });
            }
            step(j, "写入回滚配置", () -> { cfgService.revertData(dbBack, storageBack); return null; });
            j.restartRequired = true;
            j.message = "数据已回到本机并校验一致，配置已改回标准模式。重启后端后生效；MySQL 和 MinIO 里的数据没有删除。";
        } catch (RuntimeException e) {
            gate.off();
            throw e;
        }
    }
}

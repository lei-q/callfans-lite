package spike;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.mapping.SqlCommandType;
import org.apache.ibatis.session.Configuration;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.*;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 在 SQLite 上「预编译」backend 的全部 MyBatis 语句（XML + 注解），找出不兼容的 SQL。
 * 做法：用 MyBatis 自己加载 Mapper 并渲染动态 SQL（两种参数：A=所有参数都「非空」，B=空参数），
 * 然后对渲染结果做 prepareStatement（SQLite 在预编译时就检查语法、表、列、函数）。
 * 只预编译、不执行，所以不需要数据。
 * 用法：java -cp ... spike.SqliteMapperCheck <sqlite.db> <backend根目录> <报告输出.md>
 */
@SuppressWarnings({"rawtypes", "unchecked"})
public class SqliteMapperCheck {

    /** 一个「什么都有」的参数：任何属性都非空、可当集合遍历一次、toString 为 1。 */
    static class Perm extends AbstractMap<String, Object> {
        @Override public Object get(Object key) {
            if ("ew".equals(key)) return new QueryWrapper<>().eq("id", 1);
            if ("isShowAll".equals(key)) return Boolean.TRUE;   // 让 <when test="con.isShowAll == true"> 走到完整查询
            return new Perm();
        }
        @Override public boolean containsKey(Object key) { return true; }
        @Override public int size() { return 1; }
        @Override public boolean isEmpty() { return false; }
        @Override public Set<Entry<String, Object>> entrySet() { return Set.of(new SimpleImmutableEntry<>("k", new Perm())); }
        @Override public String toString() { return ""; }
    }

    record Result(String id, String variant, String sql, String error) { }

    public static void main(String[] args) throws Exception {
        Path db = Paths.get(args[0]);
        Path root = Paths.get(args[1]);
        Path report = Paths.get(args[2]);

        Configuration conf = new Configuration();
        if (System.getProperty("databaseId") != null) conf.setDatabaseId(System.getProperty("databaseId"));   // 选择 databaseId 对应的语句变体
        List<String> loadErrors = new ArrayList<>();

        // 1) 加载所有 Mapper XML
        List<Path> xmls;
        try (Stream<Path> s = Files.walk(root)) {
            xmls = s.filter(p -> p.toString().endsWith(".xml"))
                    .filter(p -> p.toString().contains("/src/main/resources/"))
                    .filter(p -> !p.getFileName().toString().equals("pom.xml"))
                    .filter(p -> { try { return Files.readString(p).contains("<mapper namespace"); } catch (IOException e) { return false; } })
                    .sorted().collect(Collectors.toList());
        }
        // 先尝试一遍，失败的（常见原因：include / resultMap 引用别的文件）再重试，直到不再有进展
        List<Path> pending = new ArrayList<>(xmls);
        for (int round = 0; round < 4 && !pending.isEmpty(); round++) {
            List<Path> next = new ArrayList<>();
            for (Path p : pending) {
                try (InputStream in = Files.newInputStream(p)) {
                    new XMLMapperBuilder(in, conf, p.toString(), conf.getSqlFragments()).parse();
                } catch (Throwable e) { next.add(p); if (round == 3) loadErrors.add(root.relativize(p) + " : " + rootMsg(e)); }
            }
            if (next.size() == pending.size() && round > 0) { for (Path p : next) loadErrors.add(root.relativize(p) + " : (重试无进展)"); break; }
            pending = next;
        }
        // 2) 注解式 Mapper：扫描 target/classes 里的 *Mapper.class
        int annotated = 0;
        try (Stream<Path> s = Files.walk(root)) {
            List<Path> classes = s.filter(p -> p.toString().endsWith("Mapper.class") && p.toString().contains("/target/classes/")).collect(Collectors.toList());
            for (Path c : classes) {
                String rel = c.toString().substring(c.toString().indexOf("/target/classes/") + "/target/classes/".length(), c.toString().length() - 6);
                try {
                    Class<?> cls = Class.forName(rel.replace('/', '.'), false, SqliteMapperCheck.class.getClassLoader());
                    if (cls.isInterface() && !conf.hasMapper(cls)) { conf.addMapper(cls); annotated++; }
                } catch (Throwable e) { loadErrors.add("接口 " + rel + " : " + rootMsg(e)); }
            }
        }
        try { conf.getMappedStatementNames(); } catch (Throwable e) { loadErrors.add("buildAllStatements : " + rootMsg(e)); }

        // 3) 渲染 + 预编译。DDL 里缺的表（sso / gy_gateway 的 sys_* 等）用「桩表」补上：
        //    每轮把报错里出现的新表 / 新列补进桩表，直到没有新增，这样才能继续检查这些语句里的语法与函数问题。
        conf.getTypeHandlerRegistry().register((Class) Perm.class, (org.apache.ibatis.type.TypeHandler) new org.apache.ibatis.type.StringTypeHandler());
        Set<MappedStatement> statements = new LinkedHashSet<>();
        for (Object o : conf.getMappedStatements()) if (o instanceof MappedStatement m) statements.add(m);

        Path stubDb = Files.createTempFile("lite-stub", ".db");
        Files.copy(db, stubDb, StandardCopyOption.REPLACE_EXISTING);
        Set<String> stubTables = new TreeSet<>(), stubCols = new TreeSet<>();
        Pattern noTable = Pattern.compile("no such table: ([A-Za-z0-9_.]+)");
        Pattern noCol = Pattern.compile("no such column: (?:[A-Za-z0-9_]+\\.)?([A-Za-z0-9_]+)");
        List<Result> results = new ArrayList<>();
        int total = 0;
        for (int round = 0; round < 40; round++) {
            results = new ArrayList<>();
            total = 0;
            Connection c = DriverManager.getConnection("jdbc:sqlite:" + stubDb);
            if (Boolean.getBoolean("udf")) {   // 注册 MySQL 兼容函数（backend 里的真实实现）
                try { Class.forName("cn.callfans.framework.db.sqlite.MysqlCompatFunctions").getMethod("register", Connection.class).invoke(null, c); }
                catch (Throwable e) { throw new IllegalStateException("注册兼容函数失败：" + rootMsg(e), e); }
            }
            try {
                for (MappedStatement ms : statements) {
                    if (ms.getSqlCommandType() == SqlCommandType.FLUSH || ms.getSqlCommandType() == SqlCommandType.UNKNOWN) continue;
                    total++;
                    Set<String> seenSql = new HashSet<>();
                    String[] names = {"A", "B"};
                    for (int v = 0; v < 2; v++) {
                        Object param = v == 0 ? new Perm() : new HashMap<String, Object>();
                        String sql;
                        try {
                            BoundSql bs = ms.getBoundSql(param);
                            sql = bs.getSql().trim();
                        } catch (Throwable e) {
                            results.add(new Result(ms.getId(), names[v], "", "RENDER: " + rootMsg(e)));
                            continue;
                        }
                        if (sql.isEmpty() || !seenSql.add(sql)) continue;
                        try (var ps = c.prepareStatement(sql)) {
                            results.add(new Result(ms.getId(), names[v], sql.replaceAll("\\s+", " "), null));
                        } catch (SQLException e) {
                            results.add(new Result(ms.getId(), names[v], sql.replaceAll("\\s+", " "), e.getMessage().replaceAll("\\s+", " ")));
                        }
                    }
                }
            } finally {
                try { c.close(); } catch (Throwable ignored) { /* sqlite-jdbc 在曾有预编译失败时 close 会抛异常，与本检查无关 */ }
            }
            // 找出新的缺表 / 缺列，补桩
            Set<String> newTables = new TreeSet<>(), newCols = new TreeSet<>();
            for (Result r : results) {
                if (r.error == null) continue;
                Matcher mt = noTable.matcher(r.error);
                if (mt.find() && !mt.group(1).contains(".")) newTables.add(mt.group(1));
                Matcher mc = noCol.matcher(r.error);
                if (mc.find()) newCols.add(mc.group(1));
            }
            newTables.removeAll(stubTables);
            // 只给桩表补列：真实表缺列的情况补了也没用，会继续报出来
            Set<String> addCols = new TreeSet<>(newCols); addCols.removeAll(stubCols);
            if (newTables.isEmpty() && (addCols.isEmpty() || stubTables.isEmpty())) break;
            try (Connection d = DriverManager.getConnection("jdbc:sqlite:" + stubDb); var st = d.createStatement()) {
                for (String t : newTables) { st.execute("CREATE TABLE IF NOT EXISTS `" + t + "` (id INTEGER)"); stubTables.add(t); }
                for (String t : stubTables) for (String col : addCols) {
                    try { st.execute("ALTER TABLE `" + t + "` ADD COLUMN `" + col + "` TEXT"); } catch (SQLException ignored) { }
                }
                stubCols.addAll(addCols);
            }
        }

        if (System.getProperty("dump") != null) {   // 把渲染出的 SQL 落盘，用于「改前 / 改后」对比
            Files.writeString(Paths.get(System.getProperty("dump")), results.stream()
                    .map(r -> r.id + "\t" + r.variant + "\t" + (r.sql == null ? "" : r.sql.replaceAll("\\s+", " ").replaceAll("\\s*([(),])\\s*", "$1")))
                    .sorted().collect(Collectors.joining("\n")));
        }

        // 4) 汇总
        Map<String, Set<String>> byId = new LinkedHashMap<>();       // id -> 通过/失败
        Set<String> okIds = new TreeSet<>(), badIds = new TreeSet<>(), renderOnly = new TreeSet<>();
        Map<String, List<Result>> errs = new TreeMap<>();
        Pattern near = Pattern.compile("near \"([^\"]*)\": syntax error");
        for (Result r : results) {
            if (r.error == null) { okIds.add(r.id); continue; }
            if (r.error.startsWith("RENDER:")) { renderOnly.add(r.id); continue; }
            badIds.add(r.id);
            String k = r.error;
            Matcher m = near.matcher(k);
            if (m.find()) k = "语法错误 near \"" + m.group(1) + "\"";
            else if (k.contains("no such table")) k = "no such table: " + k.substring(k.indexOf("no such table:") + 14).trim().replaceAll("[ )].*", "");
            else if (k.contains("no such column")) k = "no such column";
            else if (k.contains("no such function")) k = k.substring(k.indexOf("no such function"));
            else k = k.length() > 100 ? k.substring(0, 100) : k;
            errs.computeIfAbsent(k, x -> new ArrayList<>()).add(r);
        }
        renderOnly.removeAll(okIds); renderOnly.removeAll(badIds);
        okIds.removeAll(badIds);

        StringBuilder sb = new StringBuilder();
        sb.append("# SQLite 预编译结果\n\n");
        sb.append("- 配置：udf=").append(Boolean.getBoolean("udf")).append("，databaseId=").append(System.getProperty("databaseId")).append("\n");
        sb.append("- Mapper XML：").append(xmls.size()).append(" 个；另扫描注解式 Mapper 接口并加入 ").append(annotated).append(" 个\n");
        sb.append("- 加载到的语句：**").append(total).append("** 条\n");
        sb.append("- 全部变体都通过预编译：**").append(okIds.size()).append("**；至少一个变体失败：**").append(badIds.size()).append("**；只有渲染失败（无法判断）：**").append(renderOnly.size()).append("**\n");
        sb.append("- XML 加载失败：").append(loadErrors.size()).append(" 个\n");
        sb.append("- 为检查而补的桩表（DDL 里没有）：").append(stubTables.size()).append(" 张 —— ").append(String.join(", ", stubTables)).append("\n\n");
        sb.append("## 失败原因（按出现语句数排序）\n\n");
        errs.entrySet().stream().sorted((a, b) -> b.getValue().size() - a.getValue().size()).forEach(e -> {
            Set<String> ids = e.getValue().stream().map(r -> r.id).collect(Collectors.toCollection(TreeSet::new));
            sb.append("### ").append(e.getKey()).append("（").append(ids.size()).append(" 条语句）\n");
            e.getValue().stream().collect(Collectors.toMap(r -> r.id, r -> r, (a, b) -> a, TreeMap::new)).values().stream().limit(12).forEach(r -> {
                String sql = r.sql.length() > 220 ? r.sql.substring(0, 220) + "…" : r.sql;
                sb.append("- `").append(r.id).append("`（变体 ").append(errs.get(e.getKey()).stream().filter(x -> x.id.equals(r.id)).map(x -> x.variant).distinct().sorted().collect(Collectors.joining("+"))).append("）  \n  ").append("`").append(sql.replace("`", "'")).append("`\n  → ").append(r.error).append("\n");
            });
            if (ids.size() > 12) sb.append("- … 还有 ").append(ids.size() - 12).append(" 条\n");
            sb.append("\n");
        });
        sb.append("## 渲染失败（无法判断是否兼容，需要人工看）\n\n");
        Map<String, List<Result>> rf = results.stream().filter(r -> r.error != null && r.error.startsWith("RENDER:") && renderOnly.contains(r.id))
                .collect(Collectors.groupingBy(r -> r.error.length() > 110 ? r.error.substring(0, 110) : r.error, TreeMap::new, Collectors.toList()));
        rf.forEach((k, v) -> sb.append("- ").append(k).append("：").append(v.stream().map(r -> r.id).distinct().count()).append(" 条，例如 `").append(v.get(0).id).append("`\n"));
        sb.append("\n## XML 加载失败\n\n");
        loadErrors.stream().limit(40).forEach(e -> sb.append("- ").append(e.length() > 260 ? e.substring(0, 260) : e).append("\n"));
        Files.writeString(report, sb.toString());
        System.out.println(sb.substring(0, Math.min(sb.length(), 6000)));
    }

    static String rootMsg(Throwable e) {
        Throwable r = e; while (r.getCause() != null && r.getCause() != r) r = r.getCause();
        return r.getClass().getSimpleName() + ": " + String.valueOf(r.getMessage()).replaceAll("\\s+", " ");
    }
}

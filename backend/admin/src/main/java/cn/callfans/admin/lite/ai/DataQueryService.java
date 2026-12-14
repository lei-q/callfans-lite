package cn.callfans.admin.lite.ai;

import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 数据中心的只读问数服务：给 AI 机器人提供「看表结构 + 跑一条 SELECT」的能力。
 * <p>
 * 安全约束（都是硬限制，模型绕不过去）：
 * <ul>
 *   <li>只允许 {@code SELECT} 单条语句，禁止分号、注释、WITH、PRAGMA 和任何写/DDL 关键字；</li>
 *   <li>只允许查询白名单内的业务表（{@code FROM}/{@code JOIN} 里出现的表必须全部命中）；</li>
 *   <li>敏感列（密码、令牌、密钥、会话等）不出现在结果里（按列名过滤）；</li>
 *   <li>结果最多 {@value #MAX_ROWS} 行、每格最多 {@value #MAX_CELL} 字，查询超时 {@value #TIMEOUT_SECONDS} 秒；</li>
 *   <li>语句整体包一层 {@code LIMIT}，避免模型写全表扫描把界面卡住。</li>
 * </ul>
 * 表结构在运行时从数据库元数据读取，SQLite 与 MySQL 两种模式都能用。
 * <p>
 * 数据范围：Lite 是单用户桌面库（本机只绑定一个平台账号），这里直接查本机库、不再按用户过滤；
 * 如果将来支持多用户共用一台机器，需要在 SQL 层加上 creator_id / 部门维度，不能只靠接口鉴权。
 */
@Service
public class DataQueryService {
    static final int MAX_ROWS = 200;
    static final int MAX_CELL = 300;
    static final int MAX_SQL = 2000;
    static final int TIMEOUT_SECONDS = 10;

    /** 允许查询的业务表（只读；与数据中心常用口径一致）。 */
    static final Set<String> TABLES = Set.of(
            "social_account", "social_account_suite_org", "social_account_tag", "social_account_tag_org",
            "social_account_active", "social_account_overview_total", "social_account_post_spread",
            "social_account_post_spread_det", "social_account_profile", "social_account_user_info",
            "social_system_task", "social_system_task_log", "social_system_task_schedule",
            "social_system_plan", "social_system_plan_rel", "social_system_notify",
            "social_application_management", "social_app_form", "social_post_metrics", "social_analysis_report",
            "social_dispatch_comment_record", "social_dispatch_job_task", "social_dispatch_event",
            "social_compliance_feedback", "social_clue_record",
            "mobile_device", "mobile_device_org", "mobile_device_account_org", "mobile_arm_server",
            "mobile_notice", "mobile_notice_recipient");

    /** 结果里必须过滤掉的敏感列（不区分大小写，包含即命中）。 */
    private static final Pattern SENSITIVE_COLUMN = Pattern.compile(
            "(?i).*(password|passwd|pwd|secret|token|api_?key|access_?key|private_?key|session|cookie|sign_?key|credential).*");

    private static final Pattern TABLE_REF = Pattern.compile(
            "(?is)\\b(?:from|join)\\s+([`\"\\[]?[a-zA-Z0-9_.]+[`\"\\]]?)");

    private static final Pattern FORBIDDEN_WORD = Pattern.compile(
            "(?i)\\b(insert|update|delete|replace|merge|drop|alter|create|truncate|rename|attach|detach|pragma|vacuum|reindex|analyze|load_extension|readfile|writefile|outfile|into)\\b");

    public record Result(List<String> columns, List<List<String>> rows, boolean truncated) { }

    private final DataSource dataSource;

    public DataQueryService(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /** 白名单表 → 列名（过滤敏感列），给模型看结构用。 */
    public Map<String, List<String>> schema() {
        Map<String, List<String>> out = new LinkedHashMap<>();
        try (Connection c = dataSource.getConnection()) {
            DatabaseMetaData md = c.getMetaData();
            for (String table : TABLES.stream().sorted().toList()) {
                List<String> cols = new ArrayList<>();
                try (ResultSet rs = md.getColumns(c.getCatalog(), null, table, "%")) {
                    while (rs.next()) {
                        String name = rs.getString("COLUMN_NAME");
                        if (name != null && !SENSITIVE_COLUMN.matcher(name).matches()) cols.add(name);
                    }
                }
                if (!cols.isEmpty()) out.put(table, cols);
            }
            return out;
        } catch (Exception e) {
            throw new IllegalStateException("读取数据表结构失败：" + e.getMessage(), e);
        }
    }

    /** 校验并执行一条只读 SELECT。参数不合法时抛 {@link IllegalArgumentException}（给模型看的中文原因）。 */
    public Result query(String sql) {
        String clean = validate(sql);
        String wrapped = "SELECT * FROM (" + clean + ") lite_q LIMIT " + (MAX_ROWS + 1);
        try (Connection c = dataSource.getConnection(); Statement st = c.createStatement()) {
            st.setQueryTimeout(TIMEOUT_SECONDS);
            try (ResultSet rs = st.executeQuery(wrapped)) {
                var meta = rs.getMetaData();
                int n = meta.getColumnCount();
                List<Integer> keep = new ArrayList<>();
                List<String> columns = new ArrayList<>();
                for (int i = 1; i <= n; i++) {
                    String label = meta.getColumnLabel(i);
                    if (label == null || SENSITIVE_COLUMN.matcher(label).matches()) continue;
                    keep.add(i);
                    columns.add(label);
                }
                List<List<String>> rows = new ArrayList<>();
                boolean truncated = false;
                while (rs.next()) {
                    if (rows.size() >= MAX_ROWS) { truncated = true; break; }
                    List<String> row = new ArrayList<>(keep.size());
                    for (int i : keep) row.add(cell(rs.getObject(i)));
                    rows.add(row);
                }
                return new Result(columns, rows, truncated);
            }
        } catch (Exception e) {
            throw new IllegalArgumentException("查询失败：" + trim(e.getMessage()));
        }
    }

    /** 校验 SQL：只读、单条、白名单表、无敏感列。返回去掉结尾分号后的 SQL。 */
    static String validate(String sql) {
        if (sql == null || sql.isBlank()) throw new IllegalArgumentException("SQL 不能为空");
        String s = sql.strip();
        if (s.length() > MAX_SQL) throw new IllegalArgumentException("SQL 太长（最多 " + MAX_SQL + " 字符）");
        String t = s.endsWith(";") ? s.substring(0, s.length() - 1).strip() : s;
        if (t.contains(";")) throw new IllegalArgumentException("只允许一条语句");
        if (t.contains("--") || t.contains("/*") || t.contains("*/")) throw new IllegalArgumentException("不允许 SQL 注释");
        String lower = t.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("select")) throw new IllegalArgumentException("只允许 SELECT 查询");
        Matcher bad = FORBIDDEN_WORD.matcher(t);
        if (bad.find()) throw new IllegalArgumentException("只允许只读查询，不能包含 " + bad.group(1).toUpperCase(Locale.ROOT));
        Matcher ref = TABLE_REF.matcher(t);
        boolean any = false;
        while (ref.find()) {
            String table = ref.group(1).replace("`", "").replace("\"", "").replace("[", "").replace("]", "");
            int dot = table.lastIndexOf('.');
            if (dot >= 0) table = table.substring(dot + 1);
            if (!TABLES.contains(table.toLowerCase(Locale.ROOT))) {
                throw new IllegalArgumentException("表 " + trim(table) + " 不在可查询清单里（可用表见 get_data_schema）");
            }
            any = true;
        }
        if (!any) throw new IllegalArgumentException("SQL 里没有 FROM 表（可用表见 get_data_schema）");
        return t;
    }

    private static String cell(Object v) {
        if (v == null) return null;
        String s = String.valueOf(v);
        return s.length() > MAX_CELL ? s.substring(0, MAX_CELL) + "…" : s;
    }

    private static String trim(String s) { return s == null ? "" : (s.length() > 200 ? s.substring(0, 200) + "…" : s); }
}

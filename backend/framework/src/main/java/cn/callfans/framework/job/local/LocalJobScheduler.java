package cn.callfans.framework.job.local;

import com.xxl.job.core.context.XxlJobContext;
import com.xxl.job.core.handler.annotation.XxlJob;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationContext;
import org.springframework.core.MethodIntrospector;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.scheduling.support.CronTrigger;
import org.springframework.stereotype.Component;
import org.springframework.util.ReflectionUtils;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Lite 的本地定时器，替代 XXL-JOB 调度中心 + 执行器（{@code callfans.job.mode=local}）。
 * <ul>
 *   <li>处理器：启动时扫描所有 Bean 上的 {@code @XxlJob} 方法，按名字登记，业务代码不用改。</li>
 *   <li>动态任务：业务代码通过 CallfansJobService 的 add/update/start/stop/remove 增删（原来调 XXL-JOB 管理端 HTTP 接口），
 *       这里改为写 SQLite 表 lite_job 并用 Spring 的 CronTrigger 调度；重启后按 trigger_status=1 恢复。</li>
 *   <li>静态任务：来自配置 callfans.job.local.static-jobs（原先是运维在调度中心里手工建的，现网 cron 未知，默认值是估计值）。</li>
 *   <li>同一任务上一次还没跑完时，下一次触发直接跳过（相当于 XXL 的「丢弃后续调度」）。</li>
 *   <li>执行期间会设置 XxlJobContext，所以 {@code XxlJobHelper.getJobParam()} 等照常可用。</li>
 * </ul>
 */
@Component
@ConditionalOnProperty(name = "callfans.job.mode", havingValue = "local")
@EnableConfigurationProperties(LocalJobProperties.class)
public class LocalJobScheduler implements SmartInitializingSingleton {
    private static final Log log = LogFactory.getLog(LocalJobScheduler.class);

    private record Handler(Object bean, Method method) { }
    private final Map<String, Handler> handlers = new ConcurrentHashMap<>();
    private final Map<Integer, ScheduledFuture<?>> futures = new ConcurrentHashMap<>();
    private final Map<Integer, AtomicBoolean> running = new ConcurrentHashMap<>();
    private final Map<Integer, JobDef> defs = new ConcurrentHashMap<>();

    private final ApplicationContext ctx;
    private final JdbcTemplate jdbc;
    private final LocalJobProperties props;
    private final ThreadPoolTaskScheduler scheduler;

    public record JobDef(int id, String handler, String param, String cron, String desc) { }

    public LocalJobScheduler(ApplicationContext ctx, JdbcTemplate jdbc, LocalJobProperties props) {
        this.ctx = ctx;
        this.jdbc = jdbc;
        this.props = props;
        this.scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(Math.max(2, props.getPoolSize()));
        scheduler.setThreadNamePrefix("lite-job-");
        scheduler.setRemoveOnCancelPolicy(true);
        scheduler.setWaitForTasksToCompleteOnShutdown(false);
        scheduler.setErrorHandler(t -> log.error("本地定时任务调度异常", t));
        scheduler.initialize();
    }

    // ------------------------------------------------------------------ 启动

    @Override
    public void afterSingletonsInstantiated() {
        discoverHandlers();
        int restored = 0;
        for (Map<String, Object> r : jdbc.queryForList("SELECT id, handler, param, cron, job_desc FROM lite_job WHERE trigger_status = 1")) {
            JobDef d = new JobDef(((Number) r.get("id")).intValue(), (String) r.get("handler"), (String) r.get("param"), (String) r.get("cron"), (String) r.get("job_desc"));
            try { schedule(d); restored++; } catch (RuntimeException e) { log.warn("恢复本地任务 " + d.id() + "（" + d.handler() + "）失败：" + e.getMessage()); }
        }
        int fixed = 0;
        int sid = -1;
        for (LocalJobProperties.StaticJob s : props.getStaticJobs()) {
            if (!s.isEnabled()) continue;
            if (!handlers.containsKey(s.getHandler())) { log.warn("静态任务的处理器不存在，跳过：" + s.getHandler()); continue; }
            try { schedule(new JobDef(sid--, s.getHandler(), s.getParam(), s.getCron(), "static")); fixed++; }
            catch (RuntimeException e) { log.warn("静态任务 " + s.getHandler() + " 的 cron 无效，跳过：" + e.getMessage()); }
        }
        log.info("本地定时器已启动：处理器 " + handlers.size() + " 个，恢复动态任务 " + restored + " 个，静态任务 " + fixed + " 个");
    }

    private void discoverHandlers() {
        for (String name : ctx.getBeanNamesForType(Object.class, false, false)) {
            Class<?> type = ctx.getType(name, false);
            if (type == null) continue;
            Class<?> user = org.springframework.util.ClassUtils.getUserClass(type);
            Map<Method, XxlJob> methods;
            try {
                methods = MethodIntrospector.selectMethods(user,
                        (MethodIntrospector.MetadataLookup<XxlJob>) m -> AnnotatedElementUtils.findMergedAnnotation(m, XxlJob.class));
            } catch (Throwable t) { continue; }
            if (methods.isEmpty()) continue;
            Object bean = ctx.getBean(name);
            methods.forEach((m, a) -> {
                ReflectionUtils.makeAccessible(m);
                Handler old = handlers.put(a.value(), new Handler(bean, m));
                if (old != null) log.warn("重复的 @XxlJob 名称：" + a.value() + "，后者覆盖前者");
            });
        }
    }


    public Set<String> handlerNames() { return new TreeSet<>(handlers.keySet()); }

    // ------------------------------------------------------------------ 与 XXL 管理端接口对应的操作

    /** 对应 /jobinfo/add：返回新任务 id（任务初始为停止状态，和 XXL 一致，需要再 start）。 */
    public int add(String handler, String param, String cron, String desc) {
        String c = validate(handler, cron);
        KeyHolderId k = new KeyHolderId();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO lite_job (handler, param, cron, job_desc, trigger_status) VALUES (?,?,?,?,0)", Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, handler); ps.setString(2, param); ps.setString(3, c); ps.setString(4, desc);
            return ps;
        }, k.holder);
        return k.id();
    }

    /** 对应 /jobinfo/update：只更新非空字段；任务在运行中则按新配置重新调度。 */
    public void update(int id, String handler, String param, String cron, String desc) {
        Map<String, Object> cur = row(id);
        String h = handler != null ? handler : (String) cur.get("handler");
        String raw = cron != null ? cron : (String) cur.get("cron");
        String c = validate(h, raw);
        jdbc.update("UPDATE lite_job SET handler=?, param=?, cron=?, job_desc=? WHERE id=?",
                h, param != null ? param : cur.get("param"), c, desc != null ? desc : cur.get("job_desc"), id);
        if (futures.containsKey(id)) start(id);
    }

    public void start(int id) {
        Map<String, Object> r = row(id);
        JobDef d = new JobDef(id, (String) r.get("handler"), (String) r.get("param"), (String) r.get("cron"), (String) r.get("job_desc"));
        String c = validate(d.handler(), d.cron());
        schedule(new JobDef(id, d.handler(), d.param(), c, d.desc()));
        jdbc.update("UPDATE lite_job SET trigger_status=1 WHERE id=?", id);
    }

    public void stop(int id) {
        cancel(id);
        jdbc.update("UPDATE lite_job SET trigger_status=0 WHERE id=?", id);
    }

    public void remove(int id) {
        cancel(id);
        jdbc.update("DELETE FROM lite_job WHERE id=?", id);
    }

    // ------------------------------------------------------------------ 内部

    /** 校验并返回适用于 Spring CronExpression 的 cron（兼容 XXL/Quartz 常见写法）。 */
    private String validate(String handler, String cron) {
        if (handler == null || !handlers.containsKey(handler)) throw new IllegalArgumentException("找不到任务处理器：" + handler);
        String normalized = normalizeCron(cron);
        if (normalized == null || !CronExpression.isValidExpression(normalized))
            throw new IllegalArgumentException("cron 表达式无效：" + cron);
        return normalized;
    }

    /**
     * 把 XXL/Quartz 风格 cron 归一成 Spring CronExpression 能解析的 6 段表达式：
     * 星期全名 MONDAY..SUNDAY 转成 MON..SUN（CronUtils 旧数据/外部接口常见）、去掉末段年份（* / ?）。
     * 其他不兼容写法原样返回，由 CronExpression 校验报错。
     */
    public static String normalizeCron(String cron) {
        if (cron == null) return null;
        String c = cron.trim().replaceAll("\\s+", " ");
        if (c.isEmpty()) return c;
        String[] fields = c.split(" ");
        if (fields.length == 7 && ("*".equals(fields[6]) || "?".equals(fields[6]))) {
            c = String.join(" ", Arrays.copyOf(fields, 6));
        }
        c = c.replaceAll("(?i)\\bMONDAY\\b", "MON")
                .replaceAll("(?i)\\bTUESDAY\\b", "TUE")
                .replaceAll("(?i)\\bWEDNESDAY\\b", "WED")
                .replaceAll("(?i)\\bTHURSDAY\\b", "THU")
                .replaceAll("(?i)\\bFRIDAY\\b", "FRI")
                .replaceAll("(?i)\\bSATURDAY\\b", "SAT")
                .replaceAll("(?i)\\bSUNDAY\\b", "SUN");
        return c;
    }

    private Map<String, Object> row(int id) {
        try { return jdbc.queryForMap("SELECT id, handler, param, cron, job_desc FROM lite_job WHERE id=?", id); }
        catch (EmptyResultDataAccessException e) { throw new IllegalArgumentException("任务不存在：" + id); }
    }

    private void schedule(JobDef d) {
        String c = normalizeCron(d.cron());
        if (c == null || !CronExpression.isValidExpression(c)) throw new IllegalArgumentException("cron 表达式无效：" + d.cron());
        JobDef nd = new JobDef(d.id(), d.handler(), d.param(), c, d.desc());
        cancel(d.id());
        defs.put(d.id(), nd);
        futures.put(d.id(), scheduler.schedule(() -> fire(nd), new CronTrigger(c)));
    }

    private void cancel(int id) {
        ScheduledFuture<?> f = futures.remove(id);
        if (f != null) f.cancel(false);
        defs.remove(id);
    }

    private void fire(JobDef d) {
        Handler h = handlers.get(d.handler());
        if (h == null) return;
        AtomicBoolean flag = running.computeIfAbsent(d.id(), k -> new AtomicBoolean());
        if (!flag.compareAndSet(false, true)) {
            log.warn("本地任务 " + d.id() + "（" + d.handler() + "）上一次还没跑完，本次跳过");
            return;
        }
        long t0 = System.currentTimeMillis();
        String result = "ok";
        try {
            XxlJobContext.setXxlJobContext(new XxlJobContext(Math.abs((long) d.id()), d.param(), "", 0, 1));
            h.method().invoke(h.bean());
            XxlJobContext c = XxlJobContext.getXxlJobContext();
            if (c != null && c.getHandleCode() == XxlJobContext.HANDLE_CODE_FAIL) result = "fail: " + c.getHandleMsg();
        } catch (InvocationTargetException e) {
            result = "error: " + e.getCause();
            log.error("本地任务 " + d.id() + "（" + d.handler() + "）执行出错", e.getCause());
        } catch (Throwable e) {
            result = "error: " + e;
            log.error("本地任务 " + d.id() + "（" + d.handler() + "）执行出错", e);
        } finally {
            XxlJobContext.setXxlJobContext(null);
            flag.set(false);
            if (d.id() > 0) {
                try { jdbc.update("UPDATE lite_job SET last_trigger_time=?, last_result=? WHERE id=?", t0, result.length() > 200 ? result.substring(0, 200) : result, d.id()); }
                catch (RuntimeException ignored) { /* 应用正在关闭 */ }
            }
        }
    }

    public List<JobDef> snapshot() { return new ArrayList<>(defs.values()); }

    @jakarta.annotation.PreDestroy
    void shutdown() { scheduler.shutdown(); }

    /** 取自增主键的小工具。 */
    private static final class KeyHolderId {
        final org.springframework.jdbc.support.GeneratedKeyHolder holder = new org.springframework.jdbc.support.GeneratedKeyHolder();
        int id() {
            Map<String, Object> k = holder.getKeys();
            if (k == null || k.isEmpty()) throw new IllegalStateException("没有拿到新任务的 id");
            return ((Number) k.values().iterator().next()).intValue();
        }
    }
}

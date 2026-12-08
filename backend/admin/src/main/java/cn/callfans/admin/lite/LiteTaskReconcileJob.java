package cn.callfans.admin.lite;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 兜底：父任务（social_system_task）停在「执行中」，但它名下的子任务日志（social_system_task_log）已经全部是终态，且超过 60 秒——
 * 说明正常的「执行器回调 → SyncTaskStatusListen」链路没走成（回调失败、应用中途重启、扫描任务抢先改了子任务日志等）。
 * 这里按子任务汇总一个终态写回父任务：任一 FAIL → FAIL；任一 TIMEOUT → TIMEOUT；全部 CANCEL → CANCEL；否则 SUCCESS。
 * 只改父任务状态，不触发设备池/风控/通知这些终态副作用（那是回调链路的事）。
 */
@Component
@ConditionalOnProperty(name = "callfans.lite.script.enabled", havingValue = "true")
public class LiteTaskReconcileJob {
    private static final Log log = LogFactory.getLog(LiteTaskReconcileJob.class);
    private final JdbcTemplate jdbc;

    public LiteTaskReconcileJob(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Scheduled(fixedDelay = 20_000, initialDelay = 45_000)
    public void reconcile() {
        try {
            List<Map<String, Object>> stuck = jdbc.queryForList(
                    "SELECT t.id AS id FROM social_system_task t WHERE t.task_status = 'IN_EXECUTION' AND t.deleted = 0 "
                            + "AND EXISTS (SELECT 1 FROM social_system_task_log l WHERE l.system_task_id = t.id AND l.deleted = 0) "
                            + "AND NOT EXISTS (SELECT 1 FROM social_system_task_log l WHERE l.system_task_id = t.id AND l.deleted = 0 AND l.task_status IN ('IN_EXECUTION','IN_QUEUE','BE_EXECUTED')) "
                            + "AND t.update_time < ?",
                    java.time.LocalDateTime.now().minusSeconds(60).format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
            for (Map<String, Object> r : stuck) {
                Object id = r.get("id");
                List<String> st = jdbc.queryForList("SELECT task_status FROM social_system_task_log WHERE system_task_id = ? AND deleted = 0", String.class, id);
                String result = st.contains("FAIL") ? "FAIL" : st.contains("TIMEOUT") ? "TIMEOUT" : st.stream().allMatch("CANCEL"::equals) ? "CANCEL" : "SUCCESS";
                int n = jdbc.update("UPDATE social_system_task SET task_status = ?, update_time = now() WHERE id = ? AND task_status = 'IN_EXECUTION'", result, id);
                if (n > 0) log.info("兜底：父任务 " + id + " 的子任务已全部结束，置为 " + result);
            }
        } catch (Exception e) {
            log.warn("任务状态兜底出错：" + e.getMessage());
        }
    }
}

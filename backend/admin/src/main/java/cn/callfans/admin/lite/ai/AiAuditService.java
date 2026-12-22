package cn.callfans.admin.lite.ai;

import cn.callfans.commons.utils.SecurityUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** 把 AI 的写操作（直接执行、确认执行、拒绝/过期）落到本机 SQLite 的 ai_audit_log，便于事后审计回溯。 */
@Service
public class AiAuditService implements AiAuditSink {
    private static final Logger log = LoggerFactory.getLogger(AiAuditService.class);
    private final JdbcTemplate jdbc;

    public AiAuditService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override
    public void record(Event e) {
        try {
            String opId = e.operatorId(), opName = e.operatorName();
            if (opId == null || opId.isEmpty()) {
                try { Long uid = SecurityUtils.getUserId(); opId = uid == null ? "" : String.valueOf(uid); } catch (Exception ignored) { }
            }
            if (opName == null || opName.isEmpty()) {
                try { opName = SecurityUtils.getUsername(); } catch (Exception ignored) { }
            }
            jdbc.update("INSERT INTO ai_audit_log (conversation_id, tool_name, operation_id, risk, approved, success, args_json, result_summary, operator_id, operator_name) "
                            + "VALUES (?,?,?,?,?,?,?,?,?,?)",
                    cut(e.conversationId(), 64), cut(e.tool(), 64), cut(e.operationId(), 128), cut(e.risk(), 16),
                    e.approved() == null ? null : (e.approved() ? 1 : 0), e.success() ? 1 : 0,
                    cut(e.argsJson(), 4000), cut(e.result(), 2000), cut(opId, 64), cut(opName, 64));
        } catch (Exception ex) {
            // 审计失败不能影响用户操作，但要留下服务端日志
            log.warn("写入 AI 审计日志失败：{}", ex.getClass().getSimpleName());
        }
    }

    private static String cut(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) : s;
    }
}

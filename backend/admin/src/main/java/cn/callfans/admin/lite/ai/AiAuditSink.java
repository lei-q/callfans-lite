package cn.callfans.admin.lite.ai;

/** AI 写操作审计出口（生产写 ai_audit_log，测试可用 NOOP 或内存实现）。 */
public interface AiAuditSink {
    record Event(String conversationId, String tool, String operationId, String risk, Boolean approved,
                 boolean success, String argsJson, String result, String operatorId, String operatorName) { }

    void record(Event event);

    AiAuditSink NOOP = event -> { };
}

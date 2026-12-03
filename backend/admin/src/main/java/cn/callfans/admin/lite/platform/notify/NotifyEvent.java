package cn.callfans.admin.lite.platform.notify;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * 内置事件字典（{@code GET /config/notify/events} 的数据源）。
 * 与 platform 相比去掉了依赖客户/授权额度的事件（额度不足、License 临期），字段里也不含「客户」。
 */
public enum NotifyEvent {
    AI_CALL_FAILED("AI_CALL_FAILED", "AI 调用失败", "P0", "AI 网关调用失败",
            f("脚本", "scriptName"), f("错误", "errorCode"), f("时间", "occurredAt")),
    CONFIG_MISSING("CONFIG_MISSING", "配置缺失", "P1", "脚本启动前配置校验未通过",
            f("脚本", "scriptName"), f("缺失项", "missingItem"), f("时间", "occurredAt")),
    TASK_FAILED("TASK_FAILED", "任务失败", "P0", "任务重试次数耗尽",
            f("任务", "taskId"), f("设备", "deviceNo"), f("原因", "reason"), f("时间", "occurredAt")),
    DAILY_DIGEST("DAILY_DIGEST", "每日日报", "P2", "每日 09:30 汇总前一日运行情况",
            f("任务量", "taskCount"), f("成功率", "successRate"), f("消耗", "cost"), f("日期", "digestDate")),
    /** 测试发送专用，不开放订阅。 */
    TEST("TEST", "测试消息", "P2", "渠道连通性测试",
            f("渠道", "channelName"), f("操作人", "operator"), f("时间", "occurredAt"));

    public record Field(String label, String key) { }

    private final String code;
    private final String label;
    private final String level;
    private final String description;
    private final List<Field> fields;

    NotifyEvent(String code, String label, String level, String description, Field... fields) {
        this.code = code;
        this.label = label;
        this.level = level;
        this.description = description;
        this.fields = List.of(fields);
    }

    private static Field f(String label, String key) { return new Field(label, key); }

    public String code() { return code; }
    public String label() { return label; }
    public String level() { return level; }
    public String description() { return description; }
    public List<Field> fields() { return fields; }
    public boolean isP0() { return "P0".equals(level); }

    public static Optional<NotifyEvent> ofCode(String code) {
        return Arrays.stream(values()).filter(v -> v.code.equals(code)).findFirst();
    }

    public static String labelOf(String code) { return ofCode(code).map(NotifyEvent::label).orElse(code); }

    public static List<NotifyEvent> subscribable() {
        return Arrays.stream(values()).filter(v -> v != TEST).toList();
    }
}

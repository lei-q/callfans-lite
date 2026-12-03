package cn.callfans.social.api.config.api.enums.workstation;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 设备运行时状态(矩阵总览设备卡 · 右上角运行状态)。
 *
 * <p>派生口径(详见 MatrixQueryServiceImpl#resolveRuntime):
 * <ul>
 *   <li>{@link #ERROR}    —— 风险/封禁(risk_status ∈ {高风险, HIGH_RISK} 或 relation_status = BANNED)</li>
 *   <li>{@link #OFFLINE}  —— device_status = OFFLINE / SHUTDOWN</li>
 *   <li>{@link #ONLINE}   —— device_status = ONLINE 且无以上异常</li>
 *   <li>{@link #STARTING} —— 本轮不查,留占位;后续接 Redis 设备操作锁(deviceOp:{id}_lock=POWER_ON)再启用</li>
 * </ul>
 *
 * <p>每个枚举项带 {@code reasonI18nKey},用于翻译"为什么是这个状态"(例如
 * "账号高风险 / 账号被封禁 / 心跳丢失 / 设备关机")。reason 由 service 在判定具体子原因时
 * 选择正确的枚举调用,避免写死中文/英文。
 *
 * @author lja
 * @since 2026-09-07
 */
@Getter
@AllArgsConstructor
public enum RuntimeStatusEnum implements BaseEnum<String> {
    ONLINE("runtime.status.online", null),
    OFFLINE("runtime.status.offline", "runtime.status.reason.offline"),
    ERROR("runtime.status.error", "runtime.status.reason.error"),
    STARTING("runtime.status.starting", null)
    ;

    private final String i18nKey;

    /**
     * 子原因 i18n key,可为 null(没有原因,例如 ONLINE / STARTING)。
     * service 在判定具体原因时调 {@link #getReasonI18nKey()} 拼上自己的子原因 key。
     */
    private final String reasonI18nKey;

    /**
     * 返回子原因的 i18n key 前缀({@code runtime.status.reason.offline} 等),
     * service 拼上具体子原因后缀({@code .heartbeat_lost} 等)即可。
     */
    public String getReasonI18nKey() {
        return reasonI18nKey;
    }

    @Override
    public String getValue() {
        return this.name();
    }

    @Override
    public String getContent() {
        return i18nKey;
    }

    @Override
    public String getName() {
        return this.name();
    }

    @Override
    public String group() {
        return "RUNTIME_STATUS";
    }

    @Override
    public String getGroupContent() {
        return "runtime.status";
    }
}
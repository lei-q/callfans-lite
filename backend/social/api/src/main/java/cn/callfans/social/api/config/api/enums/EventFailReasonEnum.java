package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 事件失败原因枚举（仅覆盖风控熔断）。
 * <p>
 * 写入时机：风控熔断（GLOBAL_PAUSE / GLOBAL_EXIT）触发的 PAUSED / FAILED 状态时。
 * 非风控失败（任务过半、设备分配空、catch 异常等）保持 {@code null}。
 * <p>
 * 读时机：
 * <ul>
 *     <li>{@code DispatchCoreServiceImpl.queryEventList} → {@code DispatchEventVO.failReasonKey/Name}</li>
 *     <li>{@code DispatchEventWebSocketHandler.sendEventData} → WS payload</li>
 * </ul>
 *
 * @see ProjectEventStatusEnum
 */
@Getter
@AllArgsConstructor
public enum EventFailReasonEnum implements BaseEnum<String> {
    /**
     * 风控熔断 - 全局暂停
     */
    RISK_CONTROL_PAUSE("dispatch.project.event.fail.reason.risk_control_pause"),
    /**
     * 风控熔断 - 全局退出
     */
    RISK_CONTROL_EXIT("dispatch.project.event.fail.reason.risk_control_exit"),
    /**
     * 可用设备不足：到事件结束时间仍凑不够计划台数。落库格式 {@code key|计划台数|实际台数}，
     * 用 {@link #baseKey(String)} / {@link #args(String)} 拆出 i18n key 与占位参数 {0} {1}。
     */
    DEVICE_SHORTAGE("dispatch.project.event.fail.reason.device_shortage"),
    ;

    /** 落库的参数分隔符 */
    private static final String ARG_SEP = "|";

    /** 生成「可用设备不足：计划 N 台，实际 M 台」的落库值。 */
    public static String deviceShortage(int planned, int actual) {
        return DEVICE_SHORTAGE.i18nKey + ARG_SEP + planned + ARG_SEP + actual;
    }

    /** 落库值中的 i18n key（去掉参数后缀；无后缀原样返回，null 返回 null）。 */
    public static String baseKey(String stored) {
        if (stored == null) return null;
        int i = stored.indexOf(ARG_SEP);
        return i < 0 ? stored : stored.substring(0, i);
    }

    /** 落库值中的 i18n 占位参数；无参数返回 null。 */
    public static Object[] args(String stored) {
        if (stored == null) return null;
        int i = stored.indexOf(ARG_SEP);
        if (i < 0) return null;
        return stored.substring(i + 1).split("\\" + ARG_SEP);
    }

    private final String i18nKey;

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
        return "EVENT_FAIL_REASON";
    }

    @Override
    public String getGroupContent() {
        return "event.fail.reason";
    }
}

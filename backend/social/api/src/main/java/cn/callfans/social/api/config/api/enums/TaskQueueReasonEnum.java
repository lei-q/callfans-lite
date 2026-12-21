package cn.callfans.social.api.config.api.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 任务排队原因枚举。
 * <p>
 * 当任务无法立即执行时，{@code SlotAdmissionService} 据此给出排队原因，
 * 写入 {@code taskQueueMeta:{logId}}，供前端展示与排障。
 *
 * @author everyBody
 */
@Getter
@AllArgsConstructor
public enum TaskQueueReasonEnum {

    BOARD_SLOT_FULL("BOARD_SLOT_FULL", "所在板卡槽位已满"),
    BOARD_SWAP_PENDING("BOARD_SWAP_PENDING", "正在换机等待开机"),
    /** 盒子单任务模型：正在跑别的开机指令 / 盒子级互斥锁等待超时，与容量无关 */
    BOX_BUSY("BOX_BUSY", "所在板卡正在执行其它开机操作"),
    /** 板卡还有空闲槽位，但本次开机被盒子拒绝 / 槽位探测超时 / 残留容器，等待重试 */
    SLOT_START_FAILED("SLOT_START_FAILED", "空闲槽位本次开机未成功，正在自动重试"),
    DEVICE_BUSY("DEVICE_BUSY", "目标设备正在执行其他任务"),
    /** 设备空闲时的短派发窗口：同批任务先收集再按优先级派发，通常只有几百毫秒 */
    PRIORITY_WINDOW("PRIORITY_WINDOW", "等待同批任务按优先级统一派发"),
    GLOBAL_LIMIT("GLOBAL_LIMIT", "平台并发任务已达上限"),
    BOARD_UNREACHABLE("BOARD_UNREACHABLE", "所在板卡连接异常"),
    ;

    private final String code;
    private final String desc;

    public static TaskQueueReasonEnum of(String code) {
        if (code == null) return null;
        for (TaskQueueReasonEnum r : values()) {
            if (r.code.equals(code)) return r;
        }
        return null;
    }
}

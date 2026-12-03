package cn.callfans.mobile.api.service.device.dto;

import lombok.Data;

/**
 * 设备开关机实时状态（只读）。
 * <p>
 * 用于解决"AIBOX 开机慢、前端只能一直显示投屏加载中"的问题：
 * 接口把 Redis 里的开关机中间态（STARTING/STOPPING）与 DB 状态合并后返回，
 * 前端据此展示"开机中 12s"，而不是无法区分"正在开"和"开不起来"。
 * <p>
 * 语义：
 * <ul>
 *     <li>{@code inProgress=true} 时 {@code powerState} 为 STARTING/STOPPING，</li>
 *     <li>{@code inProgress=false} 时 {@code powerState} 回落为 DB 状态（ONLINE/OFFLINE）。</li>
 * </ul>
 */
@Data
public class DevicePowerStatusVO {

    private String deviceId;

    /** STARTING / STOPPING / ONLINE / OFFLINE */
    private String powerState;

    /** 是否有开关机操作正在进行 */
    private Boolean inProgress;

    /** 进行中已耗时秒数；非进行中为 null */
    private Long elapsedSeconds;

    /** 进行中但已超过预期耗时（提示"启动较慢，请稍候"，避免用户误判失败后反复点击） */
    private Boolean overtime;

    /** DB 中 mobile_device.device_status 原值，便于前端兼容既有逻辑 */
    private String deviceStatus;
}

package cn.callfans.social.api.config.api.dto.dispatch;

import lombok.Data;

import java.util.List;

/**
 * 设备调度禁用/启用请求 DTO。
 * <p>
 * 用于 {@code /social/dispatch/device/disable} 和 {@code /device/enable} 接口。
 *
 * @author lay
 * @since 2026-09-09
 */
@Data
public class DeviceDisableDTO {

    /**
     * 项目 ID（可选，决定禁用作用域）。
     * <ul>
     *   <li>非空：项目级禁用，设备仅在该项目不可调度；</li>
     *   <li>为空：全局禁用，设备在所有项目都不可调度（扇出全部项目池行 + 全局标记）。</li>
     * </ul>
     */
    private Long projectId;

    /**
     * 设备 ID 列表（必填，支持批量）
     */
    private List<String> deviceIds;

    /**
     * 禁用/启用原因（可选，用于日志记录）
     */
    private String reason;
}

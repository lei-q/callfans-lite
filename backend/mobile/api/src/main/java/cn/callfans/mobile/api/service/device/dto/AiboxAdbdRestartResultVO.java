package cn.callfans.mobile.api.service.device.dto;

import lombok.Data;

/**
 * AIBOX 容器 adbd（5555 端口）重启结果。
 * <p>
 * 每台设备一条：AIBOX 的 adbd 跑在 LXC 容器里，<b>不是</b>进程内的服务，
 * 因此只能 SSH 到盒子后执行 {@code lxc-attach -n {conIdx} -- stop/start adbd}，
 * 再回到平台侧探测 {@code deviceIp:5555} 是否恢复监听。
 */
@Data
public class AiboxAdbdRestartResultVO {

    private String deviceId;

    /** 是否重启成功且 5555 端口探测可达 */
    private Boolean success;

    /** 成功/失败原因（失败时给出具体阶段） */
    private String message;

    /** 盒子（节点）IP */
    private String nodeIp;

    /** 容器序号（0~4），即 lxc-attach -n 的编号 */
    private Integer containerIndex;

    /** 探测 5555 时使用的设备 IP（优先取盒子实况，取不到回落库内 deviceIp） */
    private String deviceIp;

    /** 本次操作耗时（毫秒） */
    private Long costMs;
}

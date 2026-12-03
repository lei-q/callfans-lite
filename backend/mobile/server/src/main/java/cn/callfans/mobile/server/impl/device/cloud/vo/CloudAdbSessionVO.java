package cn.callfans.mobile.server.impl.device.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 云平台 ADB 会话视图。
 * <p>
 * 对应平台 {@code POST /open-api/adb-sessions/query} 返回的会话，
 * 用来回答两个问题：**租户的并发额度被谁占着**、**哪条会话是没人用的残留**。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudAdbSessionVO {

    /**
     * 会话编号
     */
    private String id;

    /**
     * 云机业务编号；未关联云机时为空
     */
    private String phoneCode;

    /**
     * 会话状态：0 待连接、1 连接中（含重连等待）、2 中断、3 取消
     */
    private Integer status;

    /**
     * 会话状态名称
     */
    private String statusLabel;

    /**
     * 传输状态：0 离线、1 在线、2 等待重连
     */
    private Integer transportState;

    /**
     * 传输状态名称
     */
    private String transportLabel;

    /**
     * 控制状态：0 准备中、1 可连接、2 停止处理中、3 已关闭确认
     */
    private Integer controlState;

    /**
     * 首次连接截止时间
     */
    private String connectExpiresAt;

    /**
     * 通道截止时间
     */
    private String channelExpiresAt;

    /**
     * 绝对授权截止时间
     */
    private String hardExpiresAt;

    /**
     * 首次 ADB 成功时间；尚未成功时为空
     */
    private String firstConnectedAt;

    /**
     * 业务终态时间；未进入终态时为空
     */
    private String terminatedAt;

    /**
     * 是否已经完成过首次 ADB 连接
     */
    private Boolean connected;

    /**
     * 是否还占着租户的并发额度
     */
    private Boolean occupyingQuota;

    /**
     * 是否可以安全回收（传输离线、没有别人在用）
     */
    private Boolean reclaimable;
}

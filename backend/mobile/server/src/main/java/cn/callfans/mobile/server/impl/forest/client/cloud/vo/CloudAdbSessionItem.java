package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * ADB 会话业务视图（OpenAPI schema: AdbSessionItem）。
 * <p>
 * 不返回密码摘要、私有通道凭据、内部地址或创建者身份；所有键固定存在，缺失关联时为 null。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudAdbSessionItem {

    /**
     * ADB 会话 ID，必填；1～9223372036854775807 的正整数十进制字符串，
     * 不接受 JSON 数字、前导零、符号或空白
     */
    private String id;

    /**
     * 所属租户的内部标识
     */
    private String tenantId;

    /**
     * 云机业务编号；未关联云机时为 null
     */
    private String phoneCode;

    /**
     * 会话状态：0 待连接、1 连接中（含重连等待）、2 中断、3 取消
     */
    private Integer status;

    /**
     * 传输状态：0 离线、1 在线、2 等待重连
     */
    private Integer transportState;

    /**
     * 控制状态：0 准备中、1 可连接、2 停止处理中、3 已关闭确认
     */
    private Integer controlState;

    /**
     * 是否允许有效活动续期
     */
    private Boolean slidingEnabled;

    /**
     * 首次连接截止，RFC 3339 格式；成功首连后的重连不受此期限限制，无值时为 null
     */
    private String connectExpiresAt;

    /**
     * 当前通道 B 截止，RFC 3339 格式；无值时为 null
     */
    private String channelExpiresAt;

    /**
     * 绝对授权截止，RFC 3339 格式；无值时为 null
     */
    private String hardExpiresAt;

    /**
     * 首次 ADB 成功时间，RFC 3339 格式；尚未成功时为 null
     */
    private String firstConnectedAt;

    /**
     * 最后客户端业务活动时间，RFC 3339 格式；无活动时为 null
     */
    private String lastClientActivityAt;

    /**
     * 业务终态时间，RFC 3339 格式；未进入终态时为 null
     */
    private String terminatedAt;

    /**
     * 终态原因整数编码；未终态为 null
     */
    private Integer terminalReason;

    /**
     * SSH 会话用户名，形如 {@code adb_<会话号>}
     */
    private String sshUsername;

    /**
     * 当前会话的 SSH 密码。
     * <p>
     * 文档写的是「密码只在创建 / 重签时返回」，但实测 {@code /open-api/adb-sessions/info}
     * 会把当前密码一起带回来。有了它，本进程重启后可以直接接管平台上还活着的会话，
     * 不必依赖重签（从没首连过的会话平台不给重签，那正是「旧的用不了、新的建不了」的来源）。
     * 只用于内存里拼 SSH 凭据，不落库、不打日志。
     */
    private String password;

    /**
     * SSH 网关（host / port / hostKey）
     */
    private CloudAdbGateway gateway;
}

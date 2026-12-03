package cn.callfans.mobile.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.time.LocalDateTime;

/**
 * 云机 ADB 隧道建立记录。
 * <p>
 * 每在平台上创建一条 ADB 会话（即建立一条隧道）就落一行，记录本次申请的时长、
 * 平台实际下发的截止时间以及可用性校验的结果。保活重建会新增一行，历史记录不会被覆盖，
 * 可以完整回溯「这台云机的通道是什么时候建的、什么时候到期、当时能不能用」。
 *
 * @author everyBody
 * @since 2026-11-03
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("mobile_cloud_adb_tunnel_log")
public class CloudAdbTunnelLog extends BaseProfile {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 建立原因
     */
    public static final String REASON_INITIAL = "INITIAL";

    /**
     * 保活重建
     */
    public static final String REASON_KEEP_ALIVE = "KEEP_ALIVE";

    /**
     * 会话失效重建
     */
    public static final String REASON_SESSION_INVALID = "SESSION_INVALID";

    /**
     * 监听地址变更重建
     */
    public static final String REASON_ADDRESS_CHANGED = "ADDRESS_CHANGED";

    /**
     * 主键
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 云机业务编号（{@code mobile_device.device_code}）
     */
    private String phoneCode;

    /**
     * 云机容器在平台内网的 IP
     */
    private String deviceIp;

    /**
     * 本地 ADB 监听地址，形如 {@code 10.128.58.14:5555}
     */
    private String localAddress;

    /**
     * 平台 ADB 会话编号
     */
    private String sessionId;

    /**
     * 建立原因：{@code INITIAL} / {@code KEEP_ALIVE} / {@code SESSION_INVALID} / {@code ADDRESS_CHANGED}
     */
    private String buildReason;

    /**
     * 该云机第几次建立会话
     */
    private Integer attemptNo;

    /**
     * 本次申请的首连时长（毫秒）
     */
    private Long connectDurationMs;

    /**
     * 本次申请的通道时长（毫秒）
     */
    private Long channelDurationMs;

    /**
     * 平台实际下发的首连时长（毫秒）
     */
    private Long actualConnectDurationMs;

    /**
     * 平台实际下发的通道时长（毫秒）
     */
    private Long actualChannelDurationMs;

    /**
     * 是否因平台拒绝最大时长而降级使用配置时长
     */
    private Boolean durationFallback;

    /**
     * 首次连接截止时间
     */
    private LocalDateTime connectExpiresAt;

    /**
     * 通道截止时间
     */
    private LocalDateTime channelExpiresAt;

    /**
     * 绝对授权截止时间
     */
    private LocalDateTime hardExpiresAt;

    /**
     * 首次 ADB 成功时间
     */
    private LocalDateTime firstConnectedAt;

    /**
     * 平台会话状态：0 待连接、1 连接中、2 中断、3 取消
     */
    private Integer sessionStatus;

    /**
     * ADB 可用性校验是否通过
     */
    private Boolean adbUsable;

    /**
     * 失败原因
     */
    private String errorMsg;
}

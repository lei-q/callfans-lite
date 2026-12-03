package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbCredentials;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbGateway;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbSessionItem;
import cn.hutool.core.util.StrUtil;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 单台云机的 ADB 隧道状态。
 * <p>
 * 一个隧道 = 一个平台 ADB 会话 + 一条 SSH 端口转发。隧道跑在后端主机上，
 * 每台云机占一个独立的本地端口（5555、5556 …），监听地址是 {@code 0.0.0.0}，
 * 这样不管后端是直接跑在服务器上还是跑在容器里，
 * 在服务器上执行 {@code adb connect 127.0.0.1:5555} 都能连上云机。
 *
 * @author everyBody
 */
@Getter
@Setter
public class CloudAdbTunnel {

    /**
     * 隧道状态
     */
    public enum State {
        /**
         * 刚创建，还没有建立连接
         */
        INIT,
        /**
         * 正在建立连接
         */
        CONNECTING,
        /**
         * 连接可用
         */
        ACTIVE,
        /**
         * 连接异常，等待续期重建
         */
        FAILED,
        /**
         * 已关闭
         */
        CLOSED
    }

    /**
     * 云机业务编号
     */
    private final String phoneCode;

    /**
     * 云机所在板卡的编码。
     * <p>
     * 平台的 ADB 并发额度是按板卡算的（同一张板卡上的云机共用一份额度），
     * 所以要按板卡分组统计已占用的会话数，就靠这个字段分组。
     */
    private volatile String boardCode;

    /**
     * 云机容器在平台内网的 IP（平台下发，隧道直接监听它时就是本地地址）
     */
    private volatile String deviceIp;

    /**
     * 本地监听地址（回环地址）
     */
    private final String localHost;

    /**
     * 本地监听端口。
     * <p>
     * 对外发布方案下端口是「真正建通道时才」分配的（0 表示还没分配），
     * 因为端口区间要留给真正跑着通道的那几台云机，云机再多人也占不满。
     */
    private volatile int localPort;

    /**
     * 真正 bind 的地址。
     * <p>
     * 默认与 {@link #localHost} 一样；对外发布模式下监听 {@code 0.0.0.0}，
     * 这样容器里发布出去的端口、宿主机上直连的端口都能落到这条隧道上。
     */
    private volatile String bindHost;

    /**
     * 平台 ADB 会话编号
     */
    private volatile String sessionId;

    /**
     * SSH 用户名
     */
    private volatile String username;

    /**
     * SSH 密码，只在内存里保留，不落库、不写日志
     */
    private volatile String password;

    /**
     * SSH 网关地址
     */
    private volatile String gatewayHost;

    /**
     * SSH 网关端口
     */
    private volatile Integer gatewayPort;

    /**
     * SSH 网关主机公钥
     */
    private volatile String gatewayHostKey;

    /**
     * 首次连接截止时间
     */
    private volatile Instant connectExpiresAt;

    /**
     * 当前通道截止时间
     */
    private volatile Instant channelExpiresAt;

    /**
     * 绝对授权截止时间
     */
    private volatile Instant hardExpiresAt;

    /**
     * 是否允许凭业务活动续期
     */
    private volatile boolean slidingEnabled;

    /**
     * 是否已经完成过首次连接
     */
    private volatile boolean firstConnected;

    /**
     * 首次 ADB 成功时间
     */
    private volatile Instant firstConnectedAt;

    /**
     * 平台的滑动续期是否已确认不生效。
     * <p>
     * 实测在滑动窗口内产生 ADB 流量后通道截止时间没有后移，一旦确认就不再试，
     * 直接改成通道到期前重建会话。
     */
    private volatile boolean slideUnsupported;

    /**
     * 平台侧会话是否已进入终态。
     * <p>
     * 通道截止时间一到，平台会把会话置为终态（状态 2 中断 / 3 取消），
     * 这种会话重签凭据也救不回来，只能作废后重建。
     */
    private volatile boolean sessionTerminated;

    /**
     * 通道窗口的起点。
     * <p>
     * 平台的滑动续期规则是「在通道最后 10% 窗口内产生业务活动才续期」，
     * 这个 10% 是相对平台自己给的那个通道窗口算的，不是相对我们配置的时长。
     * 所以这里记录通道窗口的实际起点，续期窗口按实际窗口长度换算，避免
     * 实际窗口比配置短时提前续期（提前产生的活动平台不认，通道照样过期）。
     */
    private volatile Instant channelStartAt;

    /**
     * 隧道状态
     */
    private volatile State state = State.INIT;

    /**
     * 最近一次刷新时间
     */
    private volatile Instant lastRefreshAt;

    /**
     * 最近一次 ADB 可用性校验时间
     */
    private volatile Instant lastVerifyAt;

    /**
     * 最近一次 ADB 可用性校验的结论。
     * <p>
     * 通道建起来不等于设备能用：同一台云机被另一个实例占着通道时，
     * 隧道是通的、adb 里那台设备却是 offline。
     * 这个标记为 false 时不对外公布连接地址，免得表里记下一个连不通的地址。
     */
    private volatile boolean adbUsable;

    /**
     * 最近一次尝试建立隧道的时间。
     * <p>
     * 失败后按这个时间做退避，避免网关不通时每隔一轮保活就作废一个平台会话再建一个，
     * 把租户的并发额度白白消耗掉。
     */
    private volatile Instant lastAttemptAt;

    /**
     * 最近一次异常信息
     */
    private volatile String lastError;

    /**
     * 当前生效的 SSH 连接
     */
    private volatile CloudAdbSshGateway gateway;

    /**
     * 会话创建尝试次数，作废重建时递增，用于生成新的幂等标识
     */
    private volatile int attempt;

    /**
     * 平台会话状态：0 待连接、1 连接中、2 中断、3 取消
     */
    private volatile Integer sessionStatus;

    /**
     * 最近一次建立通道的原因，写进建立记录表
     */
    private volatile String lastBuildReason;

    /**
     * 最近一次建立通道时申请的首连时长（毫秒）
     */
    private volatile int requestedConnectDurationMs;

    /**
     * 最近一次建立通道时申请的通道时长（毫秒）
     */
    private volatile int requestedChannelDurationMs;

    /**
     * 最近一次建立通道是否因为平台拒绝最大时长而降级使用了配置时长
     */
    private volatile boolean durationFallback;

    /**
     * 最近一次建立通道对应的记录编号，用于回填可用性校验结果
     */
    private volatile Long lastLogId;

    /**
     * 同一台云机的刷新动作串行执行
     */
    private final ReentrantLock lock = new ReentrantLock();

    public CloudAdbTunnel(String phoneCode, String localHost, int localPort) {
        this.phoneCode = phoneCode;
        this.localHost = localHost;
        this.localPort = localPort;
        this.bindHost = localHost;
    }

    /**
     * 本地 ADB 地址，形如 {@code 127.0.0.2:5555}。
     *
     * @return 本地 ADB 地址
     */
    public String getLocalAddress() {
        return localHost + ":" + localPort;
    }

    /**
     * 真正 bind 的地址。
     *
     * @return 监听地址
     */
    public String getBindHost() {
        return bindHost == null ? localHost : bindHost;
    }

    /**
     * 作废旧会话重建时，递增创建尝试次数。
     */
    public void nextAttempt() {
        this.attempt++;
    }

    /**
     * 用平台下发的会话凭据覆盖隧道上的会话信息。
     *
     * @param credentials 会话凭据
     * @param sessionTime 会话服务，用于解析时间
     */
    public void applyCredentials(CloudAdbCredentials credentials, CloudAdbSessionService sessionTime) {
        boolean sessionChanged = !Objects.equals(this.sessionId, credentials.getId());
        this.sessionId = credentials.getId();
        // 换了新会话，之前那个的终态标记不再适用
        this.sessionTerminated = false;
        if (credentials.getStatus() != null) {
            this.sessionStatus = credentials.getStatus();
        }
        // SSH 用户名是平台按会话下发的（形如 adb_<会话号>），一次会话一个。
        // 平台偶尔不返回这个字段，这时不能把已有用户名清成 null：
        // 用户名带空值去连，网关会直接拒掉，表现为「Auth fail for methods 'password'」。
        if (StrUtil.isNotBlank(credentials.getUsername())) {
            this.username = credentials.getUsername();
        } else if (sessionChanged) {
            // 换了会话就必须换用户名，旧用户名配新会话的密码一定过不去
            throw new BusinessException("平台未下发 ADB 会话[" + credentials.getId() + "]的 SSH 用户名");
        }
        // 幂等重试时平台不返回密码，此时沿用已有密码
        if (credentials.getPassword() != null) {
            this.password = credentials.getPassword();
        }
        CloudAdbGateway gateway = credentials.getGateway();
        if (gateway != null) {
            this.gatewayHost = gateway.getHost();
            this.gatewayPort = gateway.getPort();
            this.gatewayHostKey = gateway.getHostKey();
        }
        Instant connect = sessionTime.parseTime(credentials.getConnectExpiresAt());
        if (connect != null) {
            this.connectExpiresAt = connect;
        }
        Instant channel = sessionTime.parseTime(credentials.getChannelExpiresAt());
        if (channel != null) {
            this.channelExpiresAt = channel;
        }
        Instant hard = sessionTime.parseTime(credentials.getHardExpiresAt());
        if (hard != null) {
            this.hardExpiresAt = hard;
        }
    }

    /**
     * 用平台返回的会话视图刷新隧道上的截止时间与状态。
     *
     * @param item  会话信息
     * @param times 会话服务，用于解析时间
     */
    public void applySessionItem(CloudAdbSessionItem item, CloudAdbSessionService times) {
        Instant connect = times.parseTime(item.getConnectExpiresAt());
        if (connect != null) {
            this.connectExpiresAt = connect;
        }
        Instant channel = times.parseTime(item.getChannelExpiresAt());
        if (channel != null) {
            this.channelExpiresAt = channel;
        }
        Instant hard = times.parseTime(item.getHardExpiresAt());
        if (hard != null) {
            this.hardExpiresAt = hard;
        }
        if (item.getSlidingEnabled() != null) {
            this.slidingEnabled = item.getSlidingEnabled();
        }
        if (item.getStatus() != null) {
            this.sessionStatus = item.getStatus();
        }
        // 状态 2 中断、3 取消，以及写了终态时间的会话都不可再用
        this.sessionTerminated = item.getTerminatedAt() != null
                || (item.getStatus() != null && item.getStatus() >= 2);
        Instant connected = times.parseTime(item.getFirstConnectedAt());
        if (connected != null) {
            this.firstConnectedAt = connected;
            this.firstConnected = true;
        }
    }
}

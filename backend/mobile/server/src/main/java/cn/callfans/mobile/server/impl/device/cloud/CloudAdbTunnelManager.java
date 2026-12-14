package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.api.entities.CloudAdbTunnelLog;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.server.impl.device.mapper.MobileDeviceMapper;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbCredentials;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbSessionItem;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.crypto.digest.DigestUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 云机 ADB 隧道管理器。
 * <p>
 * 云机跑在云平台容器里，容器内网地址（10.128.x）后端直连不通，必须经由平台的公开 SSH 网关
 * 建立端口转发才能操作容器内的 ADB 服务。隧道与平台 ADB 会话的对应关系是：
 * <ol>
 *     <li>调用 {@code POST /open-api/adb-sessions} 按云机业务编号创建会话，
 *     拿到一次性密码与网关地址；</li>
 *     <li>用密码连网关，把本地端口转发到网关侧的 {@code adb.target:4444}；</li>
 *     <li>隧道在后端所在机器上监听一个独立的端口（5555、5556 …），监听地址是 {@code 0.0.0.0}，
 *     于是不管后端是直接跑在服务器上还是跑在容器里（容器把端口发布出来），
 *     在那台服务器上执行 {@code adb connect 127.0.0.1:5555} 都能连上云机。</li>
 * </ol>
 * <p>
 * 对外地址有两种方案：
 * <ul>
 *     <li>{@code publish}（默认）：每台云机占一个独立端口（5555、5556 …），隧道监听 {@code 0.0.0.0}，
 *     对外公布的是这台服务器自己的 IP；</li>
 *     <li>{@code device-ip}：把云机的平台内网 IP（10.128.x.x）以 /32 挂到本机回环网卡上，
 *     隧道直接监听这个 IP，端口固定 5555 —— 对外地址就是「云机 IP:5555」，跟实体设备一个口径。
 *     这个地址只有在后端进程所在的网络命名空间里才存在，所以**后端要跟宿主机共享网络命名空间**
 *     （compose 里用 {@code network_mode: host}），宿主机上 {@code adb connect <云机IP>:5555} 才连得上。
 *     容器默认是独立的网络命名空间，宿主机看不见容器里挂的地址，这个方案在桥接网络下不成立。</li>
 * </ul>
 * <p>
 * 保活策略（平台侧「首次连接截止 / 通道截止 / 绝对截止」三个时间点）：
 * <ul>
 *     <li>通道进入最后 10% 窗口时产生一次真实 ADB 业务流量，凭活动让平台滑动续期；</li>
 *     <li>通道还没过期、SSH 断了时重签凭据拿新密码并重连（重签不会重置已有的截止时间），
 *     <b>不新建会话</b>：平台一个云机只允许一条通道生效，提前重建等于把还能用的通道作废掉、
 *     再占一条租户并发额度，ADB 也会跟着断一次；</li>
 *     <li>通道真的过期、绝对截止到期、或首次连接期限内没能连上时，才作废旧会话重建一个新的会话；
 *     重建之前先查平台上有没有别的可用且未过期的会话，有就复用。</li>
 * </ul>
 *
 * @author everyBody
 */
@Slf4j
@Service
public class CloudAdbTunnelManager implements DisposableBean {

    /**
     * 回环地址分配起点，127.0.0.1 留给本机，127.0.0.2 起给云机分配
     */
    private static final int LOOPBACK_START_INDEX = 2;

    /**
     * 单个回环网段可分配的地址数（127.0.0.2 ~ 127.0.0.254）
     */
    private static final int LOOPBACK_SEGMENT_SIZE = 253;

    /**
     * 幂等标识前缀
     */
    private static final String IDEMPOTENCY_PREFIX = "adb-";

    /**
     * 扫本机 adb 设备列表的超时（毫秒）
     */
    private static final int LOCAL_ADB_SCAN_TIMEOUT_MS = 5_000;

    /**
     * 「刚建出来但没收到响应」的会话的找回窗口（毫秒）
     * <p>
     * 创建请求超时之后，平台那边建出来的会话就是这个时间点前后创建的。
     * 窗口太大可能把别的会话也捞进来，太小则漏掉。
     */
    private static final long ADOPT_WINDOW_MS = 300_000L;

    /**
     * 拿不到板卡编码时的分组名，按一块板卡的额度算
     */
    private static final String UNKNOWN_BOARD_GROUP = "未知板卡";

    /**
     * 轮询会话控制状态的间隔（毫秒）
     */
    private static final long SESSION_READY_POLL_MS = 1000L;

    /**
     * 轮询会话终态的间隔（毫秒）
     */
    private static final long SESSION_TERMINATE_POLL_MS = 500L;

    /**
     * 等平台确认会话已关闭的最长时间（毫秒）
     */
    @Value("${callfans.cloud.adb.session-terminate-timeout-ms:60000}")
    private long sessionTerminateTimeoutMs = 60000L;

    /**
     * 进程级随机盐。
     * <p>
     * 幂等标识由「业务编号 + 创建尝试次数」拼出来，但应用重启后尝试次数会归零，
     * 标识就又和上一次进程用的一样了：平台会当成幂等重试返回那个旧会话，
     * 而旧会话的密码平台只保存摘要、不会重发（password 返回 null），
     * 于是拿不到密码、SSH 认证直接失败。加一个进程级随机盐就能保证每次进程启动都是新会话。
     */
    private final String processSalt = DigestUtil.sha1Hex(UUID.randomUUID().toString()).substring(0, 12);

    /**
     * 刷新动作
     */
    public enum RefreshAction {
        /**
         * 无需处理
         */
        NONE,
        /**
         * 通道进入续期窗口，产生一次业务活动让平台滑动续期
         */
        ACTIVITY,
        /**
         * 重签凭据并重建 SSH 连接
         */
        RENEW_CREDENTIALS,
        /**
         * 作废旧会话，重新创建一个会话
         */
        REBUILD_SESSION
    }

    /**
     * 云机 ADB 隧道总开关
     */
    @Value("${callfans.cloud.adb.enabled:true}")
    private boolean enabled;

    /**
     * 首次连接截止时长（毫秒）。
     * <p>
     * 平台上限 1 小时，但真正能申请到多少由租户的 ADB 策略决定 ——
     * 实测本租户上限是 600000（10 分钟），多 1 毫秒平台就返回 422「ADB 参数不合法」。
     */
    @Value("${callfans.cloud.adb.connect-duration-ms:600000}")
    private int connectDurationMs;

    /**
     * 通道时长（毫秒）。
     * <p>
     * 平台上限 2 天，但实测本租户上限是 28800000（8 小时，租户最长授权有效期也是 8 小时）。
     */
    @Value("${callfans.cloud.adb.channel-duration-ms:28800000}")
    private int channelDurationMs;

    /**
     * 是否按租户允许的最大时长申请会话时长。
     * <p>
     * 平台对首连时长、通道时长都有上限（分别是 1 小时、2 天），同时还受租户当前 ADB 策略约束，
     * 实测本租户只能申请到首连 10 分钟、通道 8 小时。
     * 打开这个开关就按最大值申请：通道活得久，定时任务扫描时不需要频繁重建。
     * 万一平台按租户策略拒绝了这个时长，会自动降级用下面的配置时长再试一次。
     */
    @Value("${callfans.cloud.adb.use-max-duration:true}")
    private boolean useMaxDuration;

    /**
     * 申请的最大首连时长（毫秒）
     */
    @Value("${callfans.cloud.adb.max-connect-duration-ms:600000}")
    private int maxConnectDurationMs;

    /**
     * 相同的失败原因在多长时间内不重复落库（毫秒）。
     * <p>
     * 保活任务每 60 秒跑一轮，一旦建会话持续失败（比如租户并发额度被占满），
     * 每轮都会往 {@code mobile_cloud_adb_tunnel_log} 里插一行，内容却完全一样。
     * 这里给失败记录加一个去重窗口，同一个错误在窗口内只记一次。
     */
    @Value("${callfans.cloud.adb.failure-log-dedup-ms:60000}")
    private long failureLogDedupMs;

    /**
     * 每台云机最近一次失败落库的时间与原因，用于去重
     */
    private final Map<String, FailureStamp> lastFailureLog = new ConcurrentHashMap<>();

    /**
     * 本进程作废过的会话编号，短时间内不再复用。
     * <p>
     * 作废请求发出去之后，平台上的状态不会立刻变成「已取消」，
     * 这一小段时间里如果把它当成可复用的会话，就会复用一条正在作废的会话，
     * 刚建好的通道马上又被打断。
     */
    private final Map<String, Instant> revokedSessions = new ConcurrentHashMap<>();

    /**
     * 作废过的会话在多长时间内不再被复用（毫秒）
     */
    @Value("${callfans.cloud.adb.revoked-session-grace-ms:120000}")
    private long revokedSessionGraceMs = 120000L;

    /**
     * 同云机会话去重的巡检间隔（毫秒）
     */
    @Value("${callfans.cloud.adb.dedup-check-interval-ms:300000}")
    private long dedupCheckIntervalMs = 300000L;

    /**
     * ADB 握手等待超时（毫秒）。
     * <p>
     * 建好会话后如果一直完不成 ADB 握手（通道被同一台云机的另一条会话占着），
     * 超过这个时间就认为自己是那条废会话：作废掉、把并发额度还回去，
     * 把云机让给已经连上的那个实例，免得一台云机挂两条会话把额度占满。
     */
    @Value("${callfans.cloud.adb.handshake-timeout-ms:120000}")
    private long handshakeTimeoutMs = 120000L;

    /**
     * 每台云机最近一次去重巡检的时间（毫秒时间戳）
     */
    private final Map<String, Long> lastDedupCheck = new ConcurrentHashMap<>();

    /**
     * 申请的最大通道时长（毫秒）
     */
    @Value("${callfans.cloud.adb.max-channel-duration-ms:28800000}")
    private int maxChannelDurationMs;

    /**
     * 是否允许凭通道最后 10% 窗口内的业务活动续期
     */
    @Value("${callfans.cloud.adb.sliding-enabled:true}")
    private boolean slidingEnabled;

    /**
     * 本地监听端口，保持 5555 与实体设备一致
     */
    @Value("${callfans.cloud.adb.local-port:5555}")
    private int localPort;

    /**
     * 续期窗口占通道时长的比例，0.1 表示通道剩余 10% 时开始续期
     */
    @Value("${callfans.cloud.adb.renew-ratio:0.1}")
    private double renewRatio;

    /**
     * 续期策略。
     * <ul>
     *     <li>{@code rebuild}：不依赖平台滑动，通道还剩一段时就主动重建会话（默认）；</li>
     *     <li>{@code sliding}：先在滑动窗口内用业务活动让平台续期，
     *     一旦发现活动没能推动通道截止时间，自动降级为 {@code rebuild}。</li>
     * </ul>
     * <p>
     * 之所以默认不信任平台的滑动续期：实测在通道最后 10% 窗口内持续产生 ADB 流量
     * （含强制断开重连产生全新连接），平台的 {@code lastClientActivityAt} 始终为空、
     * {@code channelExpiresAt} 也没有后移，说明这个租户下活动并不被计为「客户端业务活动」。
     */
    @Value("${callfans.cloud.adb.renew-mode:rebuild}")
    private String renewMode;

    /**
     * 主动重建窗口占通道窗口的比例，0 表示不提前重建。
     * <p>
     * 通道还没过期、设备还能用的时候不需要重建会话：平台一个云机同时只允许一条通道生效，
     * 提前重建等于把好端端的通道作废掉、再占一条租户并发额度，ADB 也会跟着断一次
     * （重建期间设备是不可用的，跟到期重建并没有区别）。
     * 所以默认 0 —— 通道一直用到平台给的截止时间，等平台把它置为终态了才作废重建。
     * <p>
     * 想留一点提前量（比如通道还剩 5% 时就换新会话，给重建失败留出重试时间）把它调成大于 0。
     */
    @Value("${callfans.cloud.adb.rebuild-ratio:0}")
    private double rebuildRatio;

    /**
     * 续期窗口保底时长（毫秒）。
     * <p>
     * 平台实际给的通道窗口可能比配置短（例如只给 2 分钟），按比例算出来的窗口会窄到
     * 一次保活扫描都塞不下，这里兜一个下限，保证窗口内至少有一次产生活动的机会。
     */
    @Value("${callfans.cloud.adb.min-renew-window-ms:60000}")
    private long minRenewWindowMs;

    /**
     * SSH 连接超时（毫秒）
     */
    @Value("${callfans.cloud.adb.ssh-connect-timeout-ms:15000}")
    private int sshConnectTimeoutMs;

    /**
     * SSH 保活间隔（毫秒），0 表示不启用。
     * <p>
     * 平台网关不回应 JSch 的 server-alive 全局请求时，JSch 会把「无应答」累计起来
     * 主动断开连接（30 秒 × 3 次 ≈ 90 秒固定掉一次），隧道看起来就是「连上没多久
     * 就变成等待重连」。断链检测交给保活任务（isConnected + 可用性校验）即可，
     * 所以默认关闭；确认网关会应答再打开。
     */
    @Value("${callfans.cloud.adb.ssh-keep-alive-ms:0}")
    private int sshKeepAliveMs;

    /**
     * 建好会话后，等平台把目标端准备好（会话变成「可连接」）的最长时间（毫秒）。
     * <p>
     * 平台建会话只是发了授权，云机里的 ADB 目标端还要平台自己打通，这段时间会话是
     * 「准备中」（controlState=0），好了才是「可连接」（controlState=1）。
     * 目标端没准备好就连 SSH，网关不认这条会话的密码，报出来的却是
     * {@code Auth fail for methods 'password'}，跟密码真错一个样。
     */
    @Value("${callfans.cloud.adb.session-ready-timeout-ms:20000}")
    private long sessionReadyTimeoutMs;

    /**
     * 创建 ADB 会话用哪个平台接口。
     * <p>
     * {@code async}=平台任务化接口 {@code POST /open-api/phone/adb/create}（任务类型 34001）：
     * 受理即返回任务号与会话号，凭据等任务终态后从 {@code task/info} 的
     * {@code result.connection} 取。
     * <p>
     * {@code sync}=老的 {@code POST /open-api/adb-sessions}：创建响应里直接带凭据。
     * 留着是为了平台改协议时能一键回退，不用重新发版。
     */
    @Value("${callfans.cloud.adb.create-api:async}")
    private String createApi;

    /**
     * 等创建任务终态的最长时长（毫秒）
     */
    @Value("${callfans.cloud.adb.create-task-timeout-ms:90000}")
    private long createTaskTimeoutMs;

    /**
     * 轮询创建任务状态的间隔（毫秒）
     */
    @Value("${callfans.cloud.adb.create-task-poll-ms:3000}")
    private long createTaskPollMs;

    /**
     * 触发 ADB 业务活动的命令超时（毫秒）
     */
    @Value("${callfans.cloud.adb.adb-command-timeout-ms:15000}")
    private int adbCommandTimeoutMs;

    /**
     * 是否在续期窗口内用 adb 命令产生业务活动
     */
    @Value("${callfans.cloud.adb.activity-trigger-enabled:true}")
    private boolean activityTriggerEnabled;

    /**
     * 校验 / 保活用完 ADB 后是否主动断开。
     * <p>
     * 云机里的 adbd 只接一条 TCP 传输（见 {@link #disconnectLocalAlias} 的说明），
     * 应用这边校验完不断开，就会一直占着这条唯一的传输：同一台云机换成别的 adb 服务
     * 再连（例如 RPA 容器直接 {@code adb connect 执行IP:隧道端口}），只能得到 {@code offline}。
     * 默认用完就断开，把这条传输让出去；后台真要跑设备命令时会按需重新连上。
     */
    @Value("${callfans.cloud.adb.release-after-use:true}")
    private boolean releaseAfterUse;

    /**
     * 是否只建通道、不对云机执行任何 adb 指令。
     * <p>
     * 云机里的 adbd 只接一条 TCP 传输：谁先连上谁用，后来的人只能拿到 {@code offline}。
     * 应用侧再 {@code adb connect} 一次，就会把真正要用这条通道的客户端（RPA）的传输顶掉，
     * 表现为「通道每隔一分钟断一次」「RPA 那边的设备一直是 offline」。
     * <p>
     * 所以默认打开这个开关：应用只负责把 SSH 通道建好（本地监听 {@code 0.0.0.0:5555}），
     * 建好之后 {@code adb disconnect} 一次把传输让出去，之后不再对云机跑任何 adb 指令
     * （不 connect、不 shell、不 getprop）。通道是否还活着改成看
     * 「SSH 会话 + 本地监听」这两个通道自身的状态。
     * <p>
     * 关掉这个开关就退回老口径：应用自己 connect 云机跑 adb 校验、必要时产生业务活动。
     */
    @Value("${callfans.cloud.adb.channel-only:true}")
    private boolean channelOnly;

    /**
     * RPA / 外部 adb 访问云机隧道时用的执行机 IP（隧道就建在这台机器上）。
     * <p>
     * 留空（默认）表示<b>直接用隧道对外公布的地址</b>（{@code publish-host} + 隧道端口）：
     * 这是单一事实来源，不会出现「公布的是 A 机器、下发给 RPA 的是 B 机器」这种配错的情况。
     * 只有在隧道前面还有 NAT、对外公布的地址不是 RPA 能直接拨号的地址时，才需要显式填一个 IP。
     * <p>
     * 填了之后，下发给 RPA 的云机地址就是「这个 IP + 这台云机的隧道端口」，
     * 跟 {@code CloudDeviceRpaAddressResolver} 拼地址的口径一致。
     * 通道建好之后要断开的也是这个地址（见 {@link #releaseAdbAfterEstablish}）：
     * 断的正是 RPA 待会儿要连的那一个。
     */
    @Value("${callfans.cloud.adb.task-execute-ip:}")
    private String taskExecuteIp;

    /**
     * 是否定期清掉本机 adb 服务里挂在云机隧道端口上的传输。
     * <p>
     * 云机里的 adbd <b>只接一条 TCP 客户端</b>：本机 adb 服务上只要还挂着一条
     * 「连到某台云机隧道端口」的传输（有人手工 {@code adb connect} 过、或者别的工具连过），
     * 云机唯一的那个名额就被占住了，RPA 那边再连只能是 {@code offline}。
     * <p>
     * 所以只建通道模式下，每轮保活都会扫一遍本机 adb 的设备列表，
     * 把落在自家隧道端口上的传输全部断掉（断的都是别人占着名额的连接，不是隧道本身）。
     * 隧道自己只是本地监听端口，不在 adb 的设备列表里，断它没有副作用。
     * <p>
     * 关掉这个开关就退回到老行为：只在通道刚建好时断一次，之后本机 adb 上残留的连接就一直留着。
     */
    @Value("${callfans.cloud.adb.clear-local-adb-transport:true}")
    private boolean clearLocalAdbTransport;

    /**
     * 是否在客户端断开后预热 SSH 会话。
     * <p>
     * 平台在 ADB 客户端断开之后会把 SSH 断掉，下一个客户端连进来就得自己承担
     * 「重建 SSH 会话」的两三秒（TCP + 认证 + 平台建通道），
     * 这几秒正好压在 ADB 的握手预算上：握手超时就判成 {@code offline}。
     * 预热就是把这笔开销挪到客户端不在的时候。
     * <p>
     * 预热只重建 SSH 连接，不建转发通道、不碰云机里的 adbd，
     * 也不额外占用租户的并发额度（同一个平台会话、原凭据重连）。
     * <p>
     * 关掉它就退回到老行为：会话断了就等下一个客户端连进来时再按需重建。
     */
    @Value("${callfans.cloud.adb.warm-up-session:true}")
    private boolean warmUpSessionEnabled;

    /**
     * 停机时中断本实例持有的 ADB 会话的总超时（毫秒）。
     * <p>
     * 容器 stop 默认只给 10 秒宽限，这里必须并发中断、且不等平台把它关到终态，
     * 否则进程被 SIGKILL 时中断请求没发全，会话会被平台留在「等待重连」，
     * 继续占着租户的 ADB 并发额度（额度是按活着的会话算的，等待重连也算）。
     */
    @Value("${callfans.cloud.adb.shutdown-interrupt-timeout-ms:3000}")
    private long shutdownInterruptTimeoutMs;

    /**
     * 单张板卡上允许同时存在的 ADB 会话数上限。
     * <p>
     * 平台的 ADB 并发额度是<strong>按板卡</strong>算的：板卡多的时候额度是每张板卡各算各的，
     * 实测一张开数 4 的板卡能同时建 5 个会话，第 6 个就被拒（{@code ADB 并发额度已用完}）。
     * <p>
     * 这里默认取 4（一块板卡上的云机数量），板卡自己的开数已知时会用开数覆盖这个默认值
     * （见 {@link #updateBoardQuotas}）。
     */
    @Value("${callfans.cloud.adb.max-concurrent-per-board:4}")
    private int maxConcurrentPerBoard;

    /**
     * 全部板卡加起来允许同时存在的 ADB 会话数上限，0 表示不限制。
     * <p>
     * 单板额度已经由平台把着，这个只是兜底，防止板卡数特别多时把本进程的连接数撑爆。
     */
    @Value("${callfans.cloud.adb.max-concurrent-total:0}")
    private int maxConcurrentTotal;

    /**
     * 隧道建立失败后的重试间隔（毫秒）。
     * <p>
     * 失败退避是为了别把平台并发额度白烧掉：网关不通时，每轮保活都作废一个会话再建一个，
     * 很快就把租户额度占满，真正的正常设备反而建不上。
     */
    @Value("${callfans.cloud.adb.retry-interval-ms:300000}")
    private long retryIntervalMs;

    /**
     * 残留会话清理的宽限期（毫秒）。
     * <p>
     * 同一台云机可能被两个应用实例同时保活（多副本、灰度、测试环境忘了停），
     * 另一个实例刚建好的会话可能还在 SSH 握手中，这时把它当残留清理掉就是互相拆台：
     * 双方的隧道每隔一分钟断一次，ADB 永远连不上。
     * 因此只清理「离线且超过宽限期」的会话。
     */
    @Value("${callfans.cloud.adb.cleanup-grace-ms:120000}")
    private long cleanupGraceMs;

    /**
     * ADB 可用性校验的间隔（毫秒）。
     * <p>
     * 隧道通了不代表设备真的能用（ADB 服务挂掉、设备 offline 都可能），所以每隔一段时间
     * 跑一次真实探测，并在日志里留下一条可以核对的记录。
     */
    @Value("${callfans.cloud.adb.verify-interval-ms:300000}")
    private long verifyIntervalMs;

    /**
     * adb connect 失败后，断开重连的重试次数。
     * <p>
     * 云机/gateway 在客户端断开后不会马上释放那条唯一的 ADB 传输，
     * 紧接着重连会被拒（实测 disconnect 后 40ms 内 connect 就失败）。
     * 所以失败后断开、等一会儿再连，而不是立刻连。
     */
    @Value("${callfans.cloud.adb.connect-retry-attempts:2}")
    private int connectRetryAttempts;

    /**
     * 断开重连前等待的时间（毫秒），给云机侧释放传输留出时间。
     */
    @Value("${callfans.cloud.adb.connect-retry-delay-ms:1500}")
    private long connectRetryDelayMs;

    /**
     * 本地监听地址方案。
     * <ul>
     *     <li>{@code publish}（默认，也是唯一推荐）：每台云机占一个独立端口（5555、5556 …），
     *     隧道监听本机所有网卡，对外公布的地址是 {@code 127.0.0.1:端口}。
     *     在部署后端的那台服务器上直接 {@code adb connect 127.0.0.1:5555} 就能连上云机，
     *     和开放平台控制台给的 {@code -L 127.0.0.1:5555:adb.target:4444} + {@code adb connect 127.0.0.1:5555}
     *     是同一套用法；容器部署时把这批端口发布出来即可；</li>
     *     <li>{@code auto}：优先把云机的平台内网 IP 挂到本机回环网卡上，
     *     隧道直接绑这个 IP，本机 adb 里的设备名就是「平台 IP:5555」；
     *     挂不上时退回回环地址方案；</li>
     *     <li>{@code device-ip}：同 auto，但不允许退回，平台 IP 用不了就直接失败；</li>
     *     <li>{@code loopback}：一律用回环地址（127.0.0.N:5555，macOS 上退成 127.0.0.1 递增端口）。</li>
     * </ul>
     * <p>
     * auto / device-ip / loopback 三个方案里的地址只在本进程的网络命名空间里有效，
     * 宿主机上连不上（除非后端跟宿主机共享网络命名空间，即 compose 里的
     * {@code network_mode: host}），容器里还经常挂不上地址，因此默认用 publish。
     */
    @Value("${callfans.cloud.adb.local-address-mode:publish}")
    private String localAddressMode;

    /**
     * 对外公布的服务器地址。
     * <p>
     * 就是「在部署后端的那台机器上用 adb 连云机时填的地址」：
     * 默认 {@code 0.0.0.0} —— 表示「监听所有网卡」，每台云机占一个端口（5555、5556 …），
     * 跟开放平台控制台给的 {@code -L 0.0.0.0:5555:adb.target:4444} 同一个口径。
     * <p>
     * {@code 0.0.0.0} 本身不是能拨号的地址，所以对外真正公布、下发给 RPA 的地址会把它换成
     * 本机探测到的 IP（见 {@link #dialablePublishHost()}），
     * 也就是说设备行里的 {@code conn_ip} 是「172.25.0.30」这种能直接连的地址，而不是 0.0.0.0。
     * <p>
     * 隧道监听 {@code 0.0.0.0}，所以容器部署时把端口区间发布到宿主机（或者直接用
     * {@code network_mode: host}）就能从宿主机连上。
     * <p>
     * 也可以填 {@code auto}（自动探测本机对外可达的地址：容器里是容器 IP、裸机上是主机 IP），
     * 或某个具体 IP（要让局域网里其它机器连时用）。
     */
    @Value("${callfans.cloud.adb.publish-host:0.0.0.0}")
    private String publishHost;

    /**
     * 探测出来的对外地址，{@link #publishHost} 配成 {@code auto} 时用它
     */
    private volatile String detectedPublishHost;

    /**
     * 本机网卡地址的缓存（网卡地址 + 回环地址 + 对外公布的地址）
     */
    private volatile Set<String> localHostAddressCache;

    /**
     * 对外发布的端口数量。
     * <p>
     * 端口区间是 {@code local-port} ~ {@code local-port + publish-port-count - 1}，
     * 部署时要把这批端口原样发布出来，容器里的端口才能被宿主机访问到。
     */
    @Value("${callfans.cloud.adb.publish-port-count:20}")
    private int publishPortCount;

    /**
     * 本地监听的绑定地址。
     * <p>
     * 默认 {@code 0.0.0.0}：容器发布端口时，宿主机转发进来的目标是容器的网卡地址，
     * 隧道只绑回环地址是收不到的。
     * <p>
     * 如果后端跟宿主机共享网络命名空间（compose 里的 {@code network_mode: host}），
     * 而这台服务器不是只有运维自己用，可以改成 {@code 127.0.0.1}，
     * 这样 ADB 通道只在本机可达，不会暴露到局域网。
     */
    @Value("${callfans.cloud.adb.bind-address:0.0.0.0}")
    private String bindAddress;

    /**
     * 应用执行 adb 命令时使用的 adb 服务地址（{@code host:port}）。
     * <p>
     * 默认空：用本进程自己那套 adb 服务（adb 默认连 {@code 127.0.0.1:5037}）。
     * 后端跑在容器里、又需要宿主机上的 {@code adb} 能操作同一批云机时，把这里指到宿主机那套
     * adb 服务（宿主机要先执行 {@code adb -a -P 5037 nodaemon server}，让它监听 {@code 0.0.0.0}），
     * 容器内外就共用同一个 adb 服务、同一份设备列表，不会再出现「容器里 device、宿主机 offline」。
     * <p>
     * 云机里的 adbd 只接一条 TCP 客户端，两套 adb 服务各连一次必然互踢，所以这个配置是
     * 「容器部署 + 宿主机也要用 adb」场景下的必要项。
     */
    @Value("${callfans.cloud.adb.client-server:}")
    private String clientServer;

    /**
     * 挂载回环地址的命令超时（毫秒）
     */
    @Value("${callfans.cloud.adb.alias-timeout-ms:5000}")
    private int aliasTimeoutMs;

    /**
     * 是否允许服务自动申请管理员权限，把云机平台 IP 挂到本机回环网卡上。
     * <p>
     * Linux 容器里 {@code ip} 已经有 {@code cap_net_admin}，不需要管理员权限；
     * macOS 往回环网卡加地址必须 root，服务进程自己是普通用户，只能调系统的授权对话框
     * 申请一次（弹窗输入密码，不用手敲命令）。关掉这个开关就完全不碰系统网络配置。
     */
    @Value("${callfans.cloud.adb.auto-alias:true}")
    private boolean autoAlias;

    /**
     * 申请管理员权限（macOS 授权对话框）的等待超时（毫秒）
     */
    @Value("${callfans.cloud.adb.alias-admin-timeout-ms:180000}")
    private int aliasAdminTimeoutMs;

    /**
     * 当前系统是否支持绑定 127.0.0.0/8 里的其它回环地址。
     * <p>
     * Linux 的 lo 挂着整个 127.0.0.0/8，可以；macOS/BSD 的 lo 只有 127.0.0.1，不可以。
     */
    private volatile boolean segmentAddressSupported;

    /**
     * 当前托管的隧道
     */
    private final ConcurrentMap<String, CloudAdbTunnel> tunnels = new ConcurrentHashMap<>();

    /**
     * 回环地址分配游标
     */
    private final AtomicInteger loopbackCursor = new AtomicInteger();

    /**
     * 云机编号 → 对外发布端口。
     * <p>
     * 端口一旦分配就不再变，应用重启后同一台云机还是同一个端口，
     * 运维在服务器上要用的 {@code adb connect} 地址是稳定的。
     */
    private final ConcurrentMap<String, Integer> publishPorts = new ConcurrentHashMap<>();

    /**
     * 端口 → 占用它的云机编号，用于端口冲突时往后找。
     */
    private final ConcurrentMap<Integer, String> publishPortOwners = new ConcurrentHashMap<>();

    /**
     * 上次分配出去的端口（云机编号 → 端口），启动时从建立记录里读回来。
     * <p>
     * 端口是运维在服务器上要敲的 {@code adb connect} 地址的一部分，
     * 重启之后必须还是同一个，否则记下来的地址就失效了。
     */
    private final ConcurrentMap<String, Integer> restoredPublishPorts = new ConcurrentHashMap<>();

    /**
     * 板卡编码 → 这张板卡能同时容纳的云机数量（开数）。
     * <p>
     * 平台的 ADB 并发额度按板卡给，这张板卡上最多能有几个云机、就该有几个并发通道，
     * 所以额度直接按板卡的开数来定，而不是全平台共用一个数。
     */
    private final ConcurrentMap<String, Integer> boardQuotas = new ConcurrentHashMap<>();

    /**
     * 「隧道由另一个实例维护」告警的去重记录：云机编号 → 上次打印时间（毫秒）。
     * <p>
     * 保活每轮都会对每台运行中云机调一次 {@link #ensureTunnel}，非归属实例每轮都会
     * 被拒一次；不去重就是每分钟每台云机一条一模一样的 WARN。
     */
    private final ConcurrentMap<String, Long> lastOwnershipLog = new ConcurrentHashMap<>();

    /**
     * 归属不在本实例时，同一台云机的告警间隔（毫秒）
     */
    private static final long OWNERSHIP_LOG_INTERVAL_MS = 600_000L;

    @Resource
    private CloudAdbSessionService sessionService;

    @Resource
    private CloudAdbTunnelLogService tunnelLogService;

    @Resource
    private MobileDeviceMapper mobileDeviceMapper;

    /**
     * 隧道归属租约，保证同一台云机只由一个实例维护
     */
    @Resource
    private CloudAdbTunnelOwnership ownership;

    /**
     * 启动时自检：当前系统能不能绑定 127.0.0.2，并据此决定本地监听地址方案。
     * <p>
     * 每台云机各占一个回环地址、端口统一 5555，端口本身不冲突（地址不同就是不同的 TCP 端点）。
     * 但能不能绑定 127.0.0.2 取决于操作系统的回环网卡：
     * <ul>
     *     <li>Linux 的 lo 挂着整个 127.0.0.0/8，127.0.0.2 ~ 127.0.0.254 都能绑定，
     *     生产后端（Linux 容器）就是这种情况；</li>
     *     <li>macOS/BSD 的 lo 只有 127.0.0.1，绑定 127.0.0.2 直接报
     *     「Cannot assign requested address」，本机开发时只能退回 127.0.0.1 并递增端口。</li>
     * </ul>
     */
    @PostConstruct
    public void checkLoopbackSupport() {
        if (publishMode()) {
            restorePublishPorts();
            String advertisedHost = dialablePublishHost();
            log.info("云机 ADB 隧道本地地址方案：对外发布，每台云机占一个独立端口，"
                            + "端口区间 {} ~ {}，监听地址 {}，对外公布的地址 {}"
                            + "（在部署后端的那台服务器上执行 adb connect 公布的地址:端口 即可连上云机）",
                    localPort, localPort + Math.max(1, publishPortCount) - 1, bindAddress,
                    advertisedHost);
            if (StrUtil.isNotBlank(taskExecuteIp)) {
                log.info("云机 ADB 下发给 RPA 的地址固定用执行机 IP [{}]:端口"
                                + "（对外公布的地址是 {}），两边不一致时 RPA 连的机器跟公布给别人的不是同一台",
                        taskExecuteIp, advertisedHost);
            } else {
                log.info("云机 ADB 下发给 RPA 的地址就用对外公布的地址 {}:端口，不另配执行机 IP",
                        advertisedHost);
            }
            logPublishPlanProblems(advertisedHost);
            if (autoPublishHost()) {
                log.warn("云机 ADB 对外地址是自动探测出来的 [{}]：容器重建后会变，"
                                + "而且它只在这台服务器上可达。想固定下来，把 CALLFANS_CLOUD_ADB_PUBLISH_HOST 设成具体 IP；"
                                + "容器部署还要让宿主机能连到这个端口：host 网络，或把端口区间发布到宿主机",
                        advertisedHost);
            }
            if (clearLocalAdbTransport && channelOnly) {
                log.info("云机 ADB 每轮保活都会清掉本机 adb 服务里挂在云机隧道端口上的残留传输"
                        + "（本机有人连过云机会把云机唯一的名额占住，RPA 那边就一直 offline）。"
                        + "RPA 与本机共用同一套 adb 服务时要把 CALLFANS_CLOUD_ADB_CLEAR_LOCAL_ADB_TRANSPORT 关掉");
            }
            return;
        }
        boolean canBindSegment = false;
        String error = null;
        try (ServerSocket probe = new ServerSocket()) {
            probe.bind(new InetSocketAddress("127.0.0.2", 0));
            canBindSegment = true;
        } catch (IOException e) {
            error = e.getMessage();
        }
        boolean forceSegment = "loopback".equalsIgnoreCase(localAddressMode);
        this.segmentAddressSupported = forceSegment || ("auto".equalsIgnoreCase(localAddressMode) && canBindSegment);
        if (segmentAddressSupported) {
            log.info("云机 ADB 隧道本地地址方案：优先使用云机的平台内网 IP（挂到回环网卡上），"
                    + "挂不上时每台云机占一个回环地址（127.0.0.2 ~ 127.0.0.254），端口 {}", localPort);
        } else {
            log.warn("云机 ADB 隧道本地地址方案：当前系统无法绑定 127.0.0.2（{}），"
                            + "云机地址也挂不上回环网卡时只能退回 127.0.0.1 并从端口 {} 起递增"
                            + "（macOS/BSD 的回环网卡只有 127.0.0.1；生产后端是 Linux 容器，不受此限制）。"
                            + "本机若想直接用「平台IP:5555」，先执行一次：sudo ifconfig lo0 alias <平台IP> 255.255.255.255，再重启本服务。",
                    error, localPort);
        }
    }

    /**
     * 当前是不是「只建通道」模式。
     * <p>
     * 只建通道模式下应用不对云机执行任何 adb 指令，其它模块要判断
     * 「这台云机能不能直接跑 adb 命令」时按这个开关来。
     *
     * @return true 表示只建通道
     */
    public boolean isChannelOnly() {
        return channelOnly;
    }

    /**
     * 建立（或复用）某台云机的 ADB 隧道。
     *
     * @param phoneCode 云机业务编号（{@code mobile_device.device_code}）
     * @param deviceIp  云机容器在平台内网的 IP（{@code mobile_device.device_ip}），
     *                  auto / device-ip 方案下会把它挂到本机回环网卡上并直接监听
     * @return 对外可用的 ADB 地址，形如 {@code 127.0.0.1:5555}
     */
    public String ensureTunnel(String phoneCode, String deviceIp) {
        return ensureTunnel(phoneCode, deviceIp, null);
    }

    /**
     * 建立（或复用）某台云机的 ADB 隧道。
     *
     * @param phoneCode 云机业务编号（{@code mobile_device.device_code}）
     * @param deviceIp  云机容器在平台内网的 IP（{@code mobile_device.device_ip}），
     *                  auto / device-ip 方案下会把它挂到本机回环网卡上并直接监听
     * @param boardCode 云机所在板卡的编码，用来按板卡统计 ADB 并发额度
     * @return 对外可用的 ADB 地址，形如 {@code 127.0.0.1:5555}
     */
    public String ensureTunnel(String phoneCode, String deviceIp, String boardCode) {
        if (!enabled) {
            throw new BusinessException("云机 ADB 隧道未启用");
        }
        if (StrUtil.isBlank(phoneCode)) {
            throw new BusinessException("云机业务编号不可为空");
        }
        // 同一台云机只能由一个实例维护：两个实例同时保活会互相作废对方的会话，
        // 结果是谁的隧道都建不起来。抢不到归属就这一轮不碰这台云机。
        if (!ownsTunnel(phoneCode)) {
            // 非归属实例每轮都会走到这里，同一台云机 10 分钟内只提醒一次
            long nowMs = System.currentTimeMillis();
            Long last = lastOwnershipLog.get(phoneCode);
            if (last == null || nowMs - last >= OWNERSHIP_LOG_INTERVAL_MS) {
                lastOwnershipLog.put(phoneCode, nowMs);
                log.warn("云机[{}]的 ADB 隧道由另一个应用实例[{}]维护，本实例不接管", phoneCode, currentOwner(phoneCode));
            } else {
                log.debug("云机[{}]的 ADB 隧道仍由实例[{}]维护，本实例不接管", phoneCode, currentOwner(phoneCode));
            }
            throw new BusinessException("云机[" + phoneCode + "]的 ADB 隧道由另一个应用实例维护，本实例不接管"
                    + "（同一台云机只能有一个实例建隧道，多实例部署时它们要共用同一个 Redis 才能自动选主）");
        }
        lastOwnershipLog.remove(phoneCode);
        CloudAdbTunnel tunnel = tunnels.get(phoneCode);
        String addressChangedReason = null;
        if (tunnel != null && addressChanged(tunnel, deviceIp)) {
            // 平台 IP 挂到回环网卡上了（或挂掉了），监听地址要跟着换，隧道重建一次
            log.info("云机[{}]本地监听地址需要从[{}]换成[{}]，重建 ADB 隧道",
                    phoneCode, tunnel.getLocalAddress(), deviceIp + ":" + localPort);
            closeTunnel(phoneCode);
            tunnel = null;
            addressChangedReason = CloudAdbTunnelLog.REASON_ADDRESS_CHANGED;
        }
        if (tunnel == null) {
            tunnel = tunnels.computeIfAbsent(phoneCode, code -> createTunnel(code, deviceIp));
        }
        if (StrUtil.isNotBlank(boardCode)) {
            tunnel.setBoardCode(boardCode);
        }
        tunnel.getLock().lock();
        try {
            if (isUsable(tunnel)) {
                // 通道还在、但设备当前连不上（多半是通道被同一台云机的另一条会话占着）：
                // 不重建（重建会把本地端口关掉，外面正在连的 adb 会报 Connection refused），
                // 也不对外公布地址，免得表里记下一个连不通的地址
                if (!tunnel.isAdbUsable()) {
                    throw new BusinessException("云机[" + phoneCode + "] 的 ADB 通道还在，但设备当前不可用（"
                            + (tunnel.getLastError() == null ? "未通过 ADB 校验" : tunnel.getLastError())
                            + "），暂时不提供连接地址");
                }
                return advertisedAddress(tunnel);
            }
            // 新建会话要占平台按板卡给的并发额度，额度满了就不再往下走
            if (StrUtil.isBlank(tunnel.getSessionId())) {
                checkSessionQuota(tunnel);
            }
            // 上一次建失败还在退避期内，不再反复作废平台会话重建
            if (tunnel.getState() == CloudAdbTunnel.State.FAILED
                    && tunnel.getLastAttemptAt() != null
                    && System.currentTimeMillis() - tunnel.getLastAttemptAt().toEpochMilli() < retryIntervalMs) {
                long waitSeconds = (retryIntervalMs
                        - (System.currentTimeMillis() - tunnel.getLastAttemptAt().toEpochMilli())) / 1000;
                throw new BusinessException("云机[" + phoneCode + "]上一次建立 ADB 隧道失败（"
                        + tunnel.getLastError() + "），" + waitSeconds + " 秒后重试");
            }
            tunnel.setLastAttemptAt(Instant.now());
            // 端口在建通道之前分出来：建立记录表里要写对外地址
            assignPublishPort(tunnel);
            log.info("云机[{}]建立 ADB 隧道，本地地址：[{}]，对外地址：[{}]",
                    phoneCode, tunnel.getLocalAddress(), advertisedAddress(tunnel));
            // 首次建立、监听地址变更、「有会话但连不上」的补建，原因不同，记录表里要能区分开
            String reason = addressChangedReason != null ? addressChangedReason
                    : (StrUtil.isBlank(tunnel.getSessionId())
                    ? CloudAdbTunnelLog.REASON_INITIAL : CloudAdbTunnelLog.REASON_KEEP_ALIVE);
            try {
                buildSession(tunnel, reason, false);
            } catch (Exception e) {
                // 建会话失败要置成 FAILED，退避才生效（见 refresh 里的退避判断）：
                // 否则保活每分钟重试一次，每次都白烧平台调用、把本地端口关一次。
                tunnel.setState(CloudAdbTunnel.State.FAILED);
                tunnel.setLastError(e.getMessage());
                throw e;
            }
            boolean usable;
            try {
                openTunnel(tunnel);
                // 不再先 triggerActivity 再校验：那会 connect/disconnect 之后立刻再 connect，
                // 云机还没释放唯一那条传输，第二次必然被拒；校验本身跑的 getprop 就是真实业务活动
                syncSessionInfo(tunnel);
                usable = verifyAdbUsable(tunnel);
                finishTunnelLog(tunnel, usable);
            } catch (Exception e) {
                finishTunnelLog(tunnel, false);
                throw e;
            }
            if (!usable) {
                // 隧道建好了但设备连不上：先不公布地址，等下一轮保活重新校验。
                // 通道被同一台云机的另一条会话占着时就是这个状态，
                // 这时候公布地址只会让使用者连一个连不通的端口。
                throw new BusinessException("云机[" + phoneCode + "] ADB 通道已建立，但设备不可用（"
                        + (tunnel.getLastError() == null ? "未通过 ADB 校验" : tunnel.getLastError())
                        + "），暂时不提供连接地址");
            }
            return advertisedAddress(tunnel);
        } finally {
            tunnel.getLock().unlock();
        }
    }

    /**
     * 刷新全部隧道，处理临近截止的会话。
     * <p>
     * 由定时任务周期调用，保证云机的 ADB 通道一直可用。
     */
    public void refreshTunnels() {
        if (!enabled || tunnels.isEmpty()) {
            return;
        }
        // 先把本机 adb 服务里占着云机名额的残留传输清掉，再刷新隧道。
        // 顺序很重要：残留传输占着云机唯一那条 ADB 连接的时候，
        // 隧道那边怎么刷新都是「设备不可用」。
        clearLocalAdbTransports();
        Instant now = Instant.now();
        for (CloudAdbTunnel tunnel : tunnels.values()) {
            tunnel.getLock().lock();
            try {
                refresh(tunnel, now);
            } catch (Exception e) {
                log.warn("云机[{}] ADB 隧道刷新失败：{}", tunnel.getPhoneCode(), e.getMessage());
                tunnel.setLastError(e.getMessage());
            } finally {
                tunnel.getLock().unlock();
            }
        }
    }

    /**
     * 清掉本机 adb 服务里挂在自家云机隧道端口上的残留传输。
     * <p>
     * 云机里的 adbd 只接一条 TCP 客户端：本机 adb 服务上只要还挂着一条连到云机隧道端口的传输，
     * 云机唯一的名额就被占住了，RPA 那边再连只能是 {@code offline}。
     * 通道建好时断过一次是不够的 —— 之后任何一次手工 {@code adb connect}（或者别的工具连上去）
     * 都会重新占住名额，所以每轮保活都扫一遍。
     * <p>
     * 只在「只建通道」模式下做：只建通道时本应用自己不会连云机，
     * 设备列表里出现在自家隧道端口上的连接，一律都是别人占位的。
     */
    private void clearLocalAdbTransports() {
        if (!clearLocalAdbTransport || !channelOnly) {
            return;
        }
        Set<Integer> ports = new HashSet<>();
        for (CloudAdbTunnel tunnel : tunnels.values()) {
            if (tunnel.getLocalPort() > 0) {
                ports.add(tunnel.getLocalPort());
            }
        }
        if (ports.isEmpty()) {
            return;
        }
        List<String> squatters = localSquatterTransports(ports);
        if (squatters.isEmpty()) {
            return;
        }
        for (String serial : squatters) {
            try {
                execCommandForOutput(adbCmd("disconnect", serial), adbCommandTimeoutMs);
                log.warn("本机 adb 服务上挂着连云机隧道端口的传输 [{}]，已断开："
                                + "云机的 adbd 只接一条连接，它占着名额的话 RPA 那边连云机只会一直 offline",
                        serial);
            } catch (Exception e) {
                log.warn("断开本机 adb 传输 [{}] 失败：{}", serial, e.getMessage());
            }
        }
    }

    /**
     * 列出本机 adb 服务里「连的是自家云机隧道」的传输地址。
     * <p>
     * 读的是 {@code adb devices -l} 的输出，每行格式是「序列号 状态 其它信息」，
     * 序列号是「地址:端口」的形式。
     * <p>
     * 匹配条件是<b>端口属于自家隧道，且地址是本机自己的地址</b> ——
     * 只按端口匹配太粗了：实体机也常用 5555 端口（{@code 192.168.x.x:5555}），
     * 照端口断会把别的设备也断掉。
     *
     * @param ports 自家隧道占用的端口集合
     * @return 命中的传输地址列表
     */
    private List<String> localSquatterTransports(Set<Integer> ports) {
        List<String> matched = new ArrayList<>();
        String output;
        try {
            // 扫设备列表只是 housekeeping，超时给短一点，别把保活这一轮拖住
            output = execCommandForOutput(adbCmd("devices", "-l"), LOCAL_ADB_SCAN_TIMEOUT_MS);
        } catch (Exception e) {
            log.debug("读取本机 adb 设备列表失败：{}", e.getMessage());
            return matched;
        }
        for (String line : output.split("\\r?\\n")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("List of devices")) {
                continue;
            }
            String[] parts = trimmed.split("\\s+");
            if (parts.length < 2) {
                continue;
            }
            String serial = parts[0];
            int index = serial.lastIndexOf(':');
            if (index <= 0) {
                continue;
            }
            Integer port = parseAddressPort(serial);
            if (port == null || !ports.contains(port)) {
                continue;
            }
            if (!isOwnAddress(serial.substring(0, index))) {
                continue;
            }
            matched.add(serial);
        }
        return matched;
    }

    /**
     * 判断一个地址是不是本机自己的地址。
     * <p>
     * 本机自己的地址 = 网卡上的地址 + 回环地址 + 对外公布的地址。
     * 别的主机上的地址（实体机常用 {@code 192.168.x.x:5555} 这种）不算。
     *
     * @param host 地址（IP 或主机名）
     * @return true 表示是本机自己的地址
     */
    private boolean isOwnAddress(String host) {
        if (StrUtil.isBlank(host)) {
            return false;
        }
        if ("localhost".equalsIgnoreCase(host)) {
            return true;
        }
        Set<String> locals = localHostAddresses();
        if (locals.contains(host)) {
            return true;
        }
        try {
            return locals.contains(java.net.InetAddress.getByName(host).getHostAddress());
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 本机自己的地址集合（网卡地址 + 回环地址 + 对外公布的地址）。
     *
     * @return 地址集合
     */
    private Set<String> localHostAddresses() {
        Set<String> addresses = localHostAddressCache;
        if (addresses != null) {
            return addresses;
        }
        Set<String> result = new HashSet<>();
        try {
            java.util.Enumeration<java.net.NetworkInterface> interfaces =
                    java.net.NetworkInterface.getNetworkInterfaces();
            while (interfaces != null && interfaces.hasMoreElements()) {
                java.net.NetworkInterface networkInterface = interfaces.nextElement();
                java.util.Enumeration<java.net.InetAddress> inetAddresses = networkInterface.getInetAddresses();
                while (inetAddresses.hasMoreElements()) {
                    result.add(inetAddresses.nextElement().getHostAddress());
                }
            }
        } catch (Exception e) {
            log.debug("读取本机网卡地址失败：{}", e.getMessage());
        }
        result.add("127.0.0.1");
        result.add("0.0.0.0");
        String published = resolvePublishHost();
        if (StrUtil.isNotBlank(published)) {
            result.add(published);
        }
        localHostAddressCache = result;
        return result;
    }

    /**
     * 从「地址:端口」里取出端口。
     *
     * @param address 地址
     * @return 端口，解析不出来返回 null
     */
    private Integer parseAddressPort(String address) {
        int index = address.lastIndexOf(':');
        if (index < 0 || index == address.length() - 1) {
            return null;
        }
        try {
            return Integer.parseInt(address.substring(index + 1).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 关闭某台云机的隧道，并作废平台侧的 ADB 会话。
     *
     * @param phoneCode 云机业务编号
     */
    public void closeTunnel(String phoneCode) {
        CloudAdbTunnel tunnel = tunnels.remove(phoneCode);
        if (tunnel == null) {
            return;
        }
        tunnel.getLock().lock();
        try {
            tunnel.setState(CloudAdbTunnel.State.CLOSED);
            closeGateway(tunnel);
            closePlatformSession(tunnel);
            releasePublishPort(phoneCode);
            log.info("云机[{}] ADB 隧道已关闭", phoneCode);
        } finally {
            tunnel.getLock().unlock();
        }
    }

    /**
     * 把对外可用的 ADB 地址写回设备行。
     * <p>
     * 实体设备的 {@code conn_ip} / {@code conn_port} 就是「在服务器上连这台设备的地址」，
     * 云机也按同样的口径填：服务器地址 + 隧道端口。
     * 之前云机这两列是空的，前端和矩阵里看不到任何可连接地址，
     * 运维只能去翻建立记录表才知道该用哪个端口连。
     *
     * @param phoneCode 云机业务编号（{@code mobile_device.device_code}）
     * @param address   对外地址，形如 {@code 127.0.0.1:5555}
     */
    public void syncConnAddress(String phoneCode, String address) {
        if (StrUtil.isBlank(phoneCode) || StrUtil.isBlank(address)) {
            return;
        }
        int index = address.lastIndexOf(':');
        String host = index > 0 ? address.substring(0, index) : address;
        String port = index > 0 ? address.substring(index + 1) : "";
        try {
            List<MobileDevice> devices = mobileDeviceMapper.selectList(
                    new LambdaQueryWrapper<MobileDevice>()
                            .eq(MobileDevice::getDeviceCode, phoneCode)
                            .last("limit 1"));
            if (CollUtil.isEmpty(devices)) {
                return;
            }
            MobileDevice device = devices.get(0);
            if (host.equals(device.getConnIp()) && port.equals(device.getConnPort())) {
                return;
            }
            device.setConnIp(host);
            device.setConnPort(port);
            mobileDeviceMapper.updateById(device);
            log.info("云机[{}] 的 ADB 连接地址已更新为 [{}]", phoneCode, address);
        } catch (Exception e) {
            log.warn("云机[{}] 回写 ADB 连接地址失败：{}", phoneCode, e.getMessage());
        }
    }

    /**
     * 当前托管的全部隧道。
     *
     * @return 隧道列表
     */
    public List<CloudAdbTunnel> listTunnels() {
        return new ArrayList<>(tunnels.values());
    }

    /**
     * 取某台云机的隧道。
     *
     * @param phoneCode 云机业务编号
     * @return 隧道，不存在返回 null
     */
    public CloudAdbTunnel getTunnel(String phoneCode) {
        return tunnels.get(phoneCode);
    }

    /**
     * 当前托管的、还占着平台并发额度的会话数。
     * <p>
     * 平台的并发额度是按板卡给的，所以统计时按板卡分组：
     * 板卡 A 上占满了不会影响板卡 B，板卡多的时候才不会被卡成「全平台只能连几台」。
     *
     * @param boardGroup 板卡分组，传 null 表示统计全部
     * @return 会话数
     */
    private int managedSessionCount(String boardGroup) {
        int count = 0;
        for (CloudAdbTunnel tunnel : tunnels.values()) {
            if (StrUtil.isBlank(tunnel.getSessionId())) {
                continue;
            }
            if (boardGroup == null || boardGroup.equals(boardGroup(tunnel.getBoardCode()))) {
                count++;
            }
        }
        return count;
    }

    /**
     * 板卡分组。
     * <p>
     * 拿不到板卡编码的云机归到「未知板卡」这一组，一组当一块板卡算，
     * 免得它们把平台额度一次性撑爆。
     *
     * @param boardCode 板卡编码
     * @return 分组名
     */
    private static String boardGroup(String boardCode) {
        return StrUtil.isBlank(boardCode) ? UNKNOWN_BOARD_GROUP : boardCode;
    }

    /**
     * 这张板卡上允许同时存在的会话数。
     * <p>
     * 板卡的开数已知就用开数（开数 4 的板卡上最多 4 台云机，各占一条通道刚好够），
     * 不知道就退回配置的默认值。
     *
     * @param boardGroup 板卡分组
     * @return 上限
     */
    private int boardQuota(String boardGroup) {
        Integer quota = boardQuotas.get(boardGroup);
        if (quota != null && quota > 0) {
            return quota;
        }
        return Math.max(1, maxConcurrentPerBoard);
    }

    /**
     * 检查这台云机还能不能再新建平台会话。
     *
     * @param tunnel 隧道
     */
    private void checkSessionQuota(CloudAdbTunnel tunnel) {
        String group = boardGroup(tunnel.getBoardCode());
        int limit = boardQuota(group);
        if (managedSessionCount(group) >= limit) {
            throw new BusinessException("云机[" + tunnel.getPhoneCode() + "]无法建立 ADB 隧道："
                    + "板卡[" + group + "]上的 ADB 并发额度已用满（每板上限 " + limit + "），请稍后重试");
        }
        if (maxConcurrentTotal > 0 && managedSessionCount(null) >= maxConcurrentTotal) {
            throw new BusinessException("云机[" + tunnel.getPhoneCode() + "]无法建立 ADB 隧道："
                    + "全部板卡的 ADB 并发额度已用满（上限 " + maxConcurrentTotal + "），请稍后重试");
        }
    }

    /**
     * 更新各张板卡的 ADB 并发额度。
     * <p>
     * 额度取板卡的开数：开数是这张板卡能同时容纳几台云机，
     * 一台云机一条通道，开数就是这块板卡能同时跑多少条通道。
     *
     * @param quotas 板卡编码 → 开数
     */
    public void updateBoardQuotas(Map<String, Integer> quotas) {
        if (quotas == null || quotas.isEmpty()) {
            return;
        }
        boardQuotas.putAll(quotas);
    }

    /**
     * 本实例是不是这台云机的归属实例。
     * <p>
     * 没有归属组件时（单测里直接 new 出来的管理器）一律当作自己是归属实例。
     *
     * @param phoneCode 云机业务编号
     * @return true 表示本实例负责这台云机
     */
    private boolean ownsTunnel(String phoneCode) {
        return ownership == null || ownership.tryOwn(phoneCode);
    }

    /**
     * 当前持有这台云机归属的实例标识（只用于日志）。
     *
     * @param phoneCode 云机业务编号
     * @return 实例标识，拿不到返回 null
     */
    private String currentOwner(String phoneCode) {
        return ownership == null ? null : ownership.currentOwner(phoneCode);
    }

    /**
     * 判断隧道当前是否可用。
     * <p>
     * 平台侧的会话被作废（被其它实例清理、或者平台自己终止）时，
     * 本地 SSH 端口转发可能还残留着，但通道已经不能用了 —— 这种状态必须判定为不可用，
     * 下一轮保活才会重建，否则会一直「看起来是好的」而 ADB 实际连不上。
     *
     * @param tunnel 隧道
     * @return true 表示可用
     */
    private boolean isUsable(CloudAdbTunnel tunnel) {
        // 看本地端口在不在，而不是 SSH 会话在不在：平台会在客户端断开 ADB 之后把 SSH 断掉
        // （控制台显示「等待重连」），本地端口是应用自己监听的，会一直保留，
        // 有客户端连进来时再按需重连 SSH。拿 isConnected 判断会把一条好好的隧道当成坏的、
        // 每一轮都作废平台会话重建。
        if (tunnel.getState() != CloudAdbTunnel.State.ACTIVE
                || tunnel.getGateway() == null
                || !tunnel.getGateway().isListening()
                || tunnel.isSessionTerminated()) {
            return false;
        }
        // 通道截止时间：有了就以它为准，过了就是废了
        if (tunnel.getChannelExpiresAt() != null) {
            return Instant.now().isBefore(tunnel.getChannelExpiresAt());
        }
        // 还没有通道截止时间：平台要等第一个客户端连上 ADB 之后才下发这个时间。
        // 只建通道模式下我们自己不连云机，等的是 RPA 来连，首连期限内会话一直是有效的，
        // 不能因为「还没连过」就判定通道不可用（那会让每次调用都重建会话、白烧并发额度）。
        if (channelOnly) {
            return tunnel.getConnectExpiresAt() == null || Instant.now().isBefore(tunnel.getConnectExpiresAt());
        }
        return false;
    }

    /**
     * 刷新单个隧道。
     *
     * @param tunnel 隧道
     * @param now    当前时间
     */
    private void refresh(CloudAdbTunnel tunnel, Instant now) {
        if (tunnel.getState() == CloudAdbTunnel.State.CLOSED) {
            return;
        }
        // 归属已经易主（另一个实例接管了这台云机）时不要再去动会话，
        // 否则又是一轮互相作废
        if (!ownsTunnel(tunnel.getPhoneCode())) {
            log.warn("云机[{}]的 ADB 隧道归属已变更为实例[{}]，本实例不再刷新它", tunnel.getPhoneCode(),
                    currentOwner(tunnel.getPhoneCode()));
            closeTunnel(tunnel.getPhoneCode());
            return;
        }
        // 上一次建立失败还在退避期内，这一轮不再动平台会话：
        // 保活每分钟跑一轮，不退避的话每分钟都会作废一条会话再建一条，
        // 租户的并发额度很快就被占满，日志里全是「ADB 并发额度已用完」。
        if (tunnel.getState() == CloudAdbTunnel.State.FAILED
                && tunnel.getLastAttemptAt() != null
                && System.currentTimeMillis() - tunnel.getLastAttemptAt().toEpochMilli() < retryIntervalMs) {
            long waitSeconds = (retryIntervalMs
                    - (System.currentTimeMillis() - tunnel.getLastAttemptAt().toEpochMilli())) / 1000;
            // 退避期内每轮都会走到这里，失败原因已经在上一次建立失败时打过，这里只留 DEBUG
            log.debug("云机[{}]的 ADB 隧道上一次建立失败（{}），{} 秒后再试（保活退避）",
                    tunnel.getPhoneCode(), tunnel.getLastError(), waitSeconds);
            return;
        }
        // 通道被别的会话占着、我们这条一直是废的：让给对方，别白占并发额度
        if (yieldToOnlineSession(tunnel)) {
            return;
        }
        // 我们这条会话已经被作废了（上次建立失败时取消掉的）：
        // 要重新建一条，不能拿着一个空的会话编号去重签凭据
        if (StrUtil.isBlank(tunnel.getSessionId())) {
            log.info("云机[{}] 的 ADB 会话已作废，重新建立通道", tunnel.getPhoneCode());
            rebuildChannel(tunnel, tunnel.getLastBuildReason() == null
                    ? CloudAdbTunnelLog.REASON_INITIAL : CloudAdbTunnelLog.REASON_SESSION_INVALID);
            return;
        }
        // 空闲的 SSH 连接会被中间的 NAT / 防火墙静默回收，JSch 的 isConnected() 发现不了：
        // 平台显示「等待重连」、本地端口还在，连进去却打不通。每轮发一个 IGNORE 保活包，
        // 既防止连接被回收，也能尽早发现已经写不进去的死连接。
        keepAliveGateway(tunnel);
        // SSH 断开时先同步一次平台视图：会话可能已经被平台关闭了（中断 / 通道到期）。
        // 拿缓存的「没关闭」去决定重签，只会对一条死会话重签（409），再用旧密码连也必然失败
        if (tunnel.getGateway() == null || !tunnel.getGateway().isConnected()) {
            CloudAdbSessionItem view = syncSessionInfo(tunnel);
            // 会话还在「准备中 / 停止处理中」：SSH 连上去网关一定不认密码，
            // 这时候重建出来的新会话同样要等平台打通目标端，只会把一条还在过渡的
            // 会话反复作废、白烧并发额度。本轮先等平台就绪（控制状态 1），再决定重连还是重建。
            if (view != null && view.getControlState() != null
                    && view.getControlState() != 1 && view.getControlState() != 3) {
                log.debug("云机[{}]的 ADB 会话[{}]还在处理中（控制状态={}），本轮不重连也不重建，等平台就绪",
                        tunnel.getPhoneCode(), tunnel.getSessionId(), view.getControlState());
                return;
            }
            // 会话本身还有效（可连接、没被关闭）时，按平台「等待重连」的语义用原账号密码
            // 重新连 SSH 即可：平台明确允许网络短暂断开后在通道有效期内重连，密码只在
            // 创建 / 重签时更换。重建一条新会话会白占并发额度，旧会话还会在控制台里
            // 一直挂着等待重连，没必要。
            if (canReconnectSameSession(view, tunnel.isSessionTerminated(), tunnel.getPassword())) {
                // 本地监听端口还在：SSH 会话可以在后台预热好，等客户端连进来时通道是热的。
                // 不预热的话，重连的那两三秒正好压在 ADB 的握手预算上 ——
                // 客户端握手超时就判成 offline，之后 adb connect 只会回 already connected。
                if (tunnel.getGateway() != null && tunnel.getGateway().isListening()) {
                    tunnel.getGateway().warmUpAsync();
                    // 到校验时间就做一次校验：校验会触发按需重连，同时也是真实的业务活动。
                    if (shouldVerify(tunnel, now) && !verifyAdbUsable(tunnel)) {
                        log.warn("云机[{}] 按需重连后 ADB 仍不可用，重建一次 SSH 会话再试：{}",
                                tunnel.getPhoneCode(), tunnel.getLastError());
                        reconnectGateway(tunnel);
                    }
                    return;
                }
                reconnectGateway(tunnel);
                return;
            }
        }
        boolean useSliding = "sliding".equalsIgnoreCase(renewMode) && !tunnel.isSlideUnsupported();
        RefreshAction action = tunnel.isSessionTerminated() ? RefreshAction.REBUILD_SESSION : decide(now,
                tunnel.getConnectExpiresAt(),
                tunnel.getChannelExpiresAt(),
                tunnel.getHardExpiresAt(),
                tunnel.isFirstConnected(),
                tunnel.isSlidingEnabled(),
                tunnel.getGateway() != null && tunnel.getGateway().isConnected(),
                renewWindowMs(tunnel),
                rebuildWindowMs(tunnel, useSliding),
                useSliding);
        switch (action) {
            case ACTIVITY -> {
                // 通道进入滑动窗口，用一次真实 ADB 流量让平台续期
                Instant before = tunnel.getChannelExpiresAt();
                triggerActivity(tunnel);
                syncSessionInfo(tunnel);
                // 截止时间没有后移说明这次活动平台没认，降级成提前重建
                boolean slid = before == null || !before.equals(tunnel.getChannelExpiresAt());
                tunnel.setSlideUnsupported(!slid);
                if (!slid) {
                    log.info("云机[{}] ADB 活动未推动通道续期，降级为通道到期前重建会话",
                            tunnel.getPhoneCode());
                }
            }
            case RENEW_CREDENTIALS -> {
                // ADB 需要重新连接时不复用旧会话：直接作废它、重新建一条。
                // 旧会话在平台侧可能已经半死（目标端掉线 / 传输卡住），重签出来的密码
                // 网关照样拒绝，只会不停地重试、日志里一直刷认证失败；
                // 重建前会先等旧会话进终态，并发额度不会翻倍。
                log.info("云机[{}] ADB 隧道需要重新连接，关闭旧通道重新建立", tunnel.getPhoneCode());
                rebuildChannel(tunnel, CloudAdbTunnelLog.REASON_KEEP_ALIVE);
            }
            case REBUILD_SESSION -> {
                log.info("云机[{}] ADB 会话已不可用，重新建立通道", tunnel.getPhoneCode());
                rebuildChannel(tunnel, rebuildReason(tunnel));
            }
            default -> {
                // 无需动作，顺带同步一次平台视图，校正本地记录的截止时间
                CloudAdbSessionItem view = syncSessionInfo(tunnel);
                // 传输在线说明已经有客户端（RPA / 另一个 adb 服务）正用着这条通道：
                // 云机 adbd 只接一条 TCP 传输，我们再 connect 一次会把对方的顶掉，
                // 所以有客户端在线时跳过校验，别去抢。
                if (isSessionOnline(view)) {
                    log.debug("云机[{}] ADB 传输在线（有客户端正在使用），本轮跳过可用性校验",
                            tunnel.getPhoneCode());
                    return;
                }
                // 还没完成过首次连接：每轮都重试一次 ADB 连接。
                // 首连期限内把云机连上就行，不需要作废会话重建（重建会关掉本地端口，
                // 让外面正在连的 adb 报 Connection refused，还会白烧平台并发额度）
                if (!tunnel.isFirstConnected() || shouldVerify(tunnel, now)) {
                    boolean usable = verifyAdbUsable(tunnel);
                    if (!usable && tunnel.isFirstConnected() && view != null && !isSessionOnline(view)) {
                        // 隧道建好过、平台上也没有别的客户端在用，现在却连不通：
                        // 多半是 SSH 看着还在、实际已经打不通（本地端口还在，连进去超时），
                        // 表现为平台一直「等待重连」、ADB 一直不可用。关掉重连一次。
                        // 平台视图查不到时不动：可能只是接口超时，重连反而把正在用的连接拆了。
                        log.warn("云机[{}] ADB 可用性校验不通过（平台传输状态={}），重建 SSH 用原会话[{}]重连",
                                tunnel.getPhoneCode(), view.getTransportState(), tunnel.getSessionId());
                        // 只重建 SSH，本地监听端口不动：关掉整个网关会让外面的 adb 在这几秒里
                        // 撞上 Connection refused
                        reconnectGateway(tunnel);
                    }
                }
            }
        }
    }

    /**
     * 决定一个隧道下一步要做什么。
     *
     * @param now              当前时间
     * @param connectExpiresAt 首次连接截止时间
     * @param channelExpiresAt 通道截止时间
     * @param hardExpiresAt    绝对授权截止时间
     * @param firstConnected   是否已完成过首次连接
     * @param slidingEnabled   是否允许凭业务活动续期
     * @param sshConnected     SSH 连接是否还在
     * @param renewWindowMs    滑动续期窗口（毫秒）
     * @param rebuildWindowMs  主动重建窗口（毫秒），0 表示通道没过期就不重建
     * @param useSliding       是否走滑动续期策略
     * @return 刷新动作
     */
    public static RefreshAction decide(Instant now, Instant connectExpiresAt, Instant channelExpiresAt,
                                       Instant hardExpiresAt, boolean firstConnected, boolean slidingEnabled,
                                       boolean sshConnected, long renewWindowMs, long rebuildWindowMs,
                                       boolean useSliding) {
        // 绝对授权到期，只能作废重建
        if (hardExpiresAt != null && !now.isBefore(hardExpiresAt)) {
            return RefreshAction.REBUILD_SESSION;
        }
        // 通道已经过期：平台会把会话置为终态（中断 / 已关闭确认），
        // 这种会话重签凭据也救不回来，只能作废后重建
        if (channelExpiresAt != null && !now.isBefore(channelExpiresAt)) {
            return RefreshAction.REBUILD_SESSION;
        }
        // 还没完成首次连接：
        // 通道截止时间是 ADB 第一次连上之后平台才下发的，这期间它必然是 null。
        // 早先这里把「通道截止时间缺失」当成重建理由，结果是云机还没连上 ADB 时
        // 每轮保活都把会话作废重建一次：本地端口每隔一分钟被关一次，
        // adb connect 一直报 Connection refused，平台的并发额度也被白白消耗。
        // 首连期限内会话是有效的，等 ADB 连上就行，不需要重建。
        if (!firstConnected) {
            // 拿不到首连截止时间，判断不了会话还能活多久，按重建处理
            if (connectExpiresAt == null) {
                return RefreshAction.REBUILD_SESSION;
            }
            // 首连期限已过：平台不一定立刻关掉会话（实测仍然是「可连接」，会话信息里也还带着密码）。
            // 这时把一条还能用的通道作废重建，只会让本地端口反复关停、RPA 连上一次被打断一次；
            // 只要 SSH 还连着就继续用，等第一个 ADB 客户端连上，首连状态自然补上。
            // SSH 已经断了才重建（这时也拿不回凭据了）。
            if (!now.isBefore(connectExpiresAt)) {
                return sshConnected ? RefreshAction.NONE : RefreshAction.REBUILD_SESSION;
            }
            // 会话还有效：SSH 断了就重签凭据重连，否则等着 ADB 连上
            return sshConnected ? RefreshAction.NONE : RefreshAction.RENEW_CREDENTIALS;
        }
        // 通道截止时间还没同步出来（平台视图滞后）：先补同步，不要急着重建
        if (channelExpiresAt == null) {
            return sshConnected ? RefreshAction.NONE : RefreshAction.RENEW_CREDENTIALS;
        }
        // 通道还在有效期内但 SSH 断了，重签凭据后重连即可
        if (!sshConnected) {
            return RefreshAction.RENEW_CREDENTIALS;
        }
        long remaining = channelExpiresAt.toEpochMilli() - now.toEpochMilli();
        // 优先尝试让平台滑动续期：窗口内产生一次真实业务流量
        if (useSliding && slidingEnabled && remaining <= renewWindowMs) {
            return RefreshAction.ACTIVITY;
        }
        // 通道还在有效期内：不重建会话。
        // 平台一个云机同时只允许一条通道生效，提前重建等于把还能用的通道作废掉、
        // 再占一条租户并发额度，ADB 也会跟着断一次（重建期间设备一样不可用）。
        // 通道真正到期之后，上面已经判定成 REBUILD_SESSION 了。
        if (rebuildWindowMs > 0 && remaining <= rebuildWindowMs) {
            return RefreshAction.REBUILD_SESSION;
        }
        return RefreshAction.NONE;
    }

    /**
     * 续期窗口（毫秒）。
     * <p>
     * 平台的滑动续期规则是「通道最后 10% 窗口内产生业务活动才续期」，这个 10% 相对的是
     * 平台实际下发的通道窗口（{@code channelExpiresAt - 通道起点}），不是我们配置的通道时长。
     * 两者不一致时按配置算会算错：实际窗口比配置短时，我们会在窗口开启前就产生活动，
     * 平台不认这次活动，通道照样过期。所以这里按实际窗口换算，并保底一个最小窗口。
     *
     * @param tunnel 隧道
     * @return 续期窗口（毫秒）
     */
    private long renewWindowMs(CloudAdbTunnel tunnel) {
        return renewWindowMs(tunnel.getChannelStartAt(), tunnel.getChannelExpiresAt(),
                channelDurationMs, renewRatio, minRenewWindowMs);
    }

    /**
     * 主动重建窗口（毫秒），0 表示不提前重建。
     *
     * @param tunnel    隧道
     * @param useSliding 是否走滑动续期策略
     * @return 重建窗口（毫秒）
     */
    private long rebuildWindowMs(CloudAdbTunnel tunnel, boolean useSliding) {
        // 走滑动策略时，重建窗口与滑动窗口对齐，让业务活动先有机会生效；
        // 一旦活动没推动截止时间，隧道会被标记为滑动不可用，随即降级为提前重建
        if (useSliding) {
            return renewWindowMs(tunnel);
        }
        if (rebuildRatio <= 0) {
            // 不提前重建：通道还在有效期内就一直用着，到期了才作废重建
            return 0;
        }
        return renewWindowMs(tunnel.getChannelStartAt(), tunnel.getChannelExpiresAt(),
                channelDurationMs, rebuildRatio, minRenewWindowMs);
    }

    /**
     * 按实际通道窗口换算续期窗口（毫秒）。
     *
     * @param channelStart      通道窗口起点，为 null 时退回配置时长
     * @param channelEnd        通道窗口终点（通道截止时间）
     * @param fallbackDuration  通道起点未知时使用的兜底时长（毫秒）
     * @param renewRatio        续期窗口占通道窗口的比例
     * @param minWindowMs       续期窗口保底时长（毫秒）
     * @return 续期窗口（毫秒）
     */
    public static long renewWindowMs(Instant channelStart, Instant channelEnd, long fallbackDuration,
                                     double renewRatio, long minWindowMs) {
        long actualDurationMs = channelStart != null && channelEnd != null
                ? channelEnd.toEpochMilli() - channelStart.toEpochMilli()
                : fallbackDuration;
        if (actualDurationMs <= 0) {
            actualDurationMs = fallbackDuration;
        }
        long window = (long) (actualDurationMs * renewRatio);
        return Math.max(window, minWindowMs);
    }

    /**
     * 准备平台侧的 ADB 会话凭据。
     * <p>
     * 顺序是「先查后建」：
     * <ol>
     *     <li>会话还能用时只重签凭据（重签不会重置已有的截止时间，只是换一个密码），不新建；</li>
     *     <li>会话已经不可用、或者调用方明确要求重建时，先查平台上这台云机还有没有
     *     可用且未过期的通道，有就直接复用（见 {@link #reuseExistingSession}）；</li>
     *     <li>确实没有可复用的，才作废残留会话、重新创建一个。</li>
     * </ol>
     * <p>
     * 新建会话时按平台上限申请时长（首连 1 小时、通道 2 天），平台按租户 ADB 策略拒绝了这个时长，
     * 就降级用配置里的时长再建一次，两次都失败才抛异常。
     *
     * @param tunnel          隧道
     * @param reason          建立原因，写进建立记录表
     * @param forceNewSession 是否强制新建会话（保活重建时为 true）
     */
    private void buildSession(CloudAdbTunnel tunnel, String reason, boolean forceNewSession) {
        Instant now = Instant.now();
        boolean hardExpired = tunnel.getHardExpiresAt() != null && !now.isBefore(tunnel.getHardExpiresAt());
        boolean connectExpired = !tunnel.isFirstConnected()
                && tunnel.getConnectExpiresAt() != null && !now.isBefore(tunnel.getConnectExpiresAt());
        // 通道过了截止时间，平台会把这条会话置为终态（中断 / 已关闭确认），
        // 重签凭据也救不回来，只能作废后重建
        boolean channelExpired = tunnel.getChannelExpiresAt() != null && !now.isBefore(tunnel.getChannelExpiresAt());
        // 平台已经给出「已关闭确认」的会话也救不回来，按重建处理
        CloudAdbSessionItem view = fetchSession(tunnel);
        boolean controlClosed = view != null && view.getControlState() != null && view.getControlState() == 3;
        boolean needRebuild = forceNewSession || StrUtil.isBlank(tunnel.getSessionId()) || hardExpired
                || connectExpired || channelExpired || tunnel.isSessionTerminated() || controlClosed;
        if (!needRebuild) {
            // 会话还停在「准备中 / 停止处理中」：网关不认它的密码，重签也没有意义
            //（重签只会把密码换掉，等平台就绪后还要再签一次）。这轮只等，让 openTunnel 去轮询。
            if (view != null && view.getControlState() != null && view.getControlState() != 1) {
                log.debug("云机[{}]的 ADB 会话[{}]还在处理中（控制状态={}），本轮先不重签，等平台就绪",
                        tunnel.getPhoneCode(), tunnel.getSessionId(), view.getControlState());
                return;
            }
            // 会话还有效，只重签凭据，通道截止时间保持不变。
            // 重签被平台拒了（会话从没连通过时平台不给重签，返回 409「ADB 状态或执行版本冲突」），
            // 只要手里还有这条会话的密码就继续用，别把整轮保活都带崩。
            try {
                CloudAdbCredentials credentials = sessionService.renewCredentials(tunnel.getSessionId());
                tunnel.applyCredentials(credentials, sessionService);
            } catch (Exception e) {
                if (StrUtil.isBlank(tunnel.getPassword())) {
                    throw e;
                }
                log.info("云机[{}]的 ADB 会话[{}]重签凭据失败（{}），继续用手里这条会话的密码",
                        tunnel.getPhoneCode(), tunnel.getSessionId(), e.getMessage());
            }
            // 顺带做一次去重巡检：别的实例可能又给这台云机建了一条会话
            cancelOtherSessionsIfDue(tunnel);
            return;
        }
        if (StrUtil.isNotBlank(tunnel.getSessionId())) {
            // 先作废旧会话再新建：先释放并发额度，再申请新的，额度才不会瞬时不够用。
            // 作废的同时会换一个幂等标识，避免下一次申请命中已作废的会话。
            // 平台没确认关闭（云机还在停止处理旧通道）时不能马上建新的：
            // 新会话会一直停在「准备中」，网关不认它的密码，连上去就是 Auth fail ——
            // 这正是通道反复重建、一直「等待重连」的死循环
            if (!closePlatformSession(tunnel)) {
                throw new BusinessException("云机[" + tunnel.getPhoneCode()
                        + "]上一条 ADB 会话还在关闭中，等平台确认关闭后再建新通道");
            }
        }
        int connect = useMaxDuration ? maxConnectDurationMs : connectDurationMs;
        int channel = useMaxDuration ? maxChannelDurationMs : channelDurationMs;
        boolean fallback = false;
        // 上一轮已经因为租户策略被降级过，就不用再拿平台上限去试一次了：
        // 每次都先被拒再降级，等于每次建立会话都要发两次请求、多落一行库，
        // 保活每分钟跑一轮的话，这张表会被刷得很快。
        if (useMaxDuration && tunnel.isDurationFallback()) {
            connect = connectDurationMs;
            channel = channelDurationMs;
            fallback = true;
        }
        // 先查平台：这台云机还有没有可用且未过期的通道？有就直接复用，不再新建会话
        if (reuseExistingSession(tunnel, reason, connect, channel)) {
            return;
        }
        // 同一台云机上可能还挂着上次进程残留的会话（进程被 kill 时来不及作废），
        // 它们会一直占着租户的并发额度，先清掉再建新的
        cleanupStaleSessions(tunnel.getPhoneCode());
        CloudAdbCredentials credentials;
        try {
            credentials = createSessionWithQuotaRecovery(tunnel, connect, channel);
        } catch (CloudAdbSessionConflictException conflict) {
            // 平台说这台云机还有未结束的会话：能接管就接管，接管不了先关掉再建。
            // 直接判死的话，每个保活周期都会卡在同一条会话上（旧的关不掉、新的建不了）
            credentials = adoptRejectedSession(tunnel, conflict, connect, channel);
        } catch (BusinessException e) {
            // 平台按租户 ADB 策略限制时长，超范围会返回 400/422，这时降级用配置时长再建一次
            if (!useMaxDuration || !isDurationRejected(e)) {
                recordTunnelLog(tunnel, reason, connect, channel, fallback, e.getMessage());
                throw e;
            }
            log.warn("云机[{}]按平台上限申请会话时长（首连 {}ms、通道 {}ms）被拒：{}，"
                            + "降级用配置时长（首连 {}ms、通道 {}ms）重新建立通道",
                    tunnel.getPhoneCode(), connect, channel, e.getMessage(),
                    connectDurationMs, channelDurationMs);
            tunnel.nextAttempt();
            connect = connectDurationMs;
            channel = channelDurationMs;
            fallback = true;
            try {
                credentials = createSessionWithQuotaRecovery(tunnel, connect, channel);
            } catch (BusinessException e2) {
                recordTunnelLog(tunnel, reason, connect, channel, fallback, e2.getMessage());
                throw e2;
            }
        }
        tunnel.applyCredentials(credentials, sessionService);
        // 平台给的首次连接截止 = 创建时刻 + 我们申请的连接时长，倒推得到通道窗口起点
        Instant createdAt = tunnel.getConnectExpiresAt() != null
                ? tunnel.getConnectExpiresAt().minusMillis(connect)
                : Instant.now();
        tunnel.setChannelStartAt(createdAt);
        tunnel.setLastBuildReason(reason);
        tunnel.setRequestedConnectDurationMs(connect);
        tunnel.setRequestedChannelDurationMs(channel);
        tunnel.setDurationFallback(fallback);
        recordTunnelLog(tunnel, reason, connect, channel, fallback, null);
        // 同云机的其它会话一律作废，保证这台云机只占一条并发额度
        cancelOtherSessions(tunnel.getPhoneCode(), tunnel.getSessionId());
    }

    /**
     * 先查平台：这台云机还有没有可用且未过期的通道？有就直接复用，不再新建会话。
     * <p>
     * 「可用且未过期」的判断（见 {@link #isReusableSession}）：会话还活着（状态 0/1）、
     * 平台没把它置为终态、通道截止与绝对授权截止都还没到（没连上过的话首连期限也不能过）。
     * <p>
     * 三种结果：
     * <ul>
     *     <li>复用：重签凭据拿到密码，重连 SSH 后接着用；</li>
     *     <li>别人正在用（传输在线且已完成 ADB 握手）：不接管、也不新建；</li>
     *     <li>拿不到密码（重签被平台拒了）或会话已经死了：回收掉，交给下面的新建流程。</li>
     * </ul>
     * <p>
     * 一台云机建两条会话，并发额度就白白占掉一半，租户的额度很快就用光了
     * （3 台云机 × 2 条 = 6 条，租户上限 5 条 → 平台直接返回「ADB 并发额度已用完」），
     * 所以能复用就复用，不要再建一条。
     *
     * @param tunnel  隧道
     * @param reason  建立原因，写进建立记录表
     * @param connect 申请的首连时长（毫秒）
     * @param channel 申请的通道时长（毫秒）
     * @return true 表示已经复用了平台上的会话，不需要新建
     */
    private boolean reuseExistingSession(CloudAdbTunnel tunnel, String reason, int connect, int channel) {
        String phoneCode = tunnel.getPhoneCode();
        CloudAdbSessionItem reusable = findReusableSession(phoneCode);
        if (reusable == null) {
            return false;
        }
        // 列表接口不保证带密码，补查一次会话信息再决定能不能直接接管
        reusable = refreshSessionInfo(reusable);
        Instant now = Instant.now();
        if (isSessionOnline(reusable)) {
            // 传输在线：要么是别的实例正用着这条会话，要么是一条 SSH 连上但
            // ADB 一直没握手的死会话。平台一个云机只允许一条通道生效，
            // 这种情况下我们再建一条只会两边互相顶，还白占一条并发额度。
            if (StrUtil.isNotBlank(reusable.getFirstConnectedAt())) {
                // 「传输在线 + 已经握过手」的会话，一眼分不清是别的实例在用，
                // 还是本实例上一次的遗留（本地记录的 sessionId 丢了，平台上的会话还活着）。
                // 一律当成「别的实例在用」拒绝接管，会把本实例永久锁死：
                // 每分钟重建一次、每分钟失败一次，而本地端口还在对外服务一条
                // 随时会被对方作废的通道，RPA 连上了也随时会断。
                // 归属租约在本实例手上时允许接管 —— 能不能重签出凭据就是判据：
                // 签得出来说明这条会话本实例能用（多半是自己的遗留），
                // 平台拒了才说明确实是别的实例的。
                if (ownsTunnel(phoneCode) && takeOverOnlineSession(tunnel, reusable, reason, connect, channel)) {
                    return true;
                }
                log.warn("云机[{}]的 ADB 会话[{}]传输在线（其它实例正在使用），"
                                + "本实例这一轮不接管、也不新建会话，避免同一台云机挂两条会话",
                        phoneCode, reusable.getId());
                throw new BusinessException("云机[" + phoneCode + "]的 ADB 会话["
                        + reusable.getId() + "]正被其它实例使用，本实例不接管"
                        + "（同一台云机只能有一个实例建隧道，多实例要共用同一个 Redis 才能自动选主）");
            }
            // 从没连上过 ADB 的在线会话，分两种情况：
            // 1）刚建好、还在首连窗口里：可能是另一个实例正在建立这条通道，
            //    也可能是本实例上一轮建的那条还没准备完，
            //    这时候把它当死会话回收掉就是把对方的通道拆了，
            //    双方互相打断、每分钟重建一次，adb 永远连不上 —— 先等等
            if (isSessionYoung(reusable, now)) {
                log.warn("云机[{}]的 ADB 会话[{}]传输在线但还没完成 ADB 连接，"
                                + "这条会话刚建好（可能是另一个实例正在建立，也可能是本实例上一轮留下的），"
                                + "本实例这一轮不接管、也不新建会话，免得同一台云机挂两条会话把并发额度占满",
                        phoneCode, reusable.getId());
                throw new BusinessException("云机[" + phoneCode + "]的 ADB 会话["
                        + reusable.getId() + "]刚建好、还在等 ADB 握手，本实例这一轮不接管、也不新建会话"
                        + "（同一台云机只能有一个实例建隧道，多实例要共用同一个 Redis 才能自动选主）");
            }
            // 2）过了宽限期还没握手成功：确实是死会话，回收掉自己建一条
            log.warn("云机[{}]的 ADB 会话[{}]传输在线但从未完成 ADB 连接，按死会话回收后重建",
                    phoneCode, reusable.getId());
            cancelSession(reusable.getId());
            return false;
        }
        // 优先用会话信息里带的密码直接接管，拿不到才走重签：
        // 从没首连过的会话平台不给重签，这正是「旧的用不了、新的又建不了」的来源
        CloudAdbCredentials reused = credentialsFromSession(reusable);
        if (reused == null) {
        try {
            reused = sessionService.renewCredentials(reusable.getId());
        } catch (Exception e) {
            // 重签被平台拒绝（409「ADB 状态或执行版本冲突」）：密码只有创建方拿得到，
            // 对还没连上过的会话平台不给重签。
            // 这条会话刚建好、还没完成 ADB 握手时，可能是另一个实例正在建立它，
            // 也可能是本实例上一轮建的那条还没准备完：
            // 这时候再建一条只会两边抢同一条通道（还白占一条并发额度），
            // 这一轮先让给对方，等它结束再自己建。
            if (StrUtil.isBlank(reusable.getFirstConnectedAt()) && isSessionYoung(reusable, now)) {
                log.warn("云机[{}]平台上有一条刚建好的 ADB 会话[{}]（可能是另一个实例正在建立，也可能是本实例上一轮留下的），"
                                + "本实例这一轮不接管、也不新建会话，免得同一台云机挂两条会话把并发额度占满",
                        phoneCode, reusable.getId());
                throw new BusinessException("云机[" + phoneCode + "]的 ADB 会话[" + reusable.getId()
                        + "]刚建好、还在等 ADB 握手，本实例这一轮不接管、也不新建会话"
                        + "（同一台云机只能有一个实例建隧道，多实例要共用同一个 Redis 才能自动选主）");
            }
            // 已经连上过、却签不出密码：这条会话没法用，只能新建一条
            log.warn("云机[{}]复用已有的 ADB 会话[{}]失败（重签凭据：{}），改为新建一条会话",
                    phoneCode, reusable.getId(), e.getMessage());
            return false;
        }
        }
        if (StrUtil.isBlank(reused.getPassword()) || StrUtil.isBlank(reused.getUsername())) {
            log.warn("云机[{}]复用已有的 ADB 会话[{}]没拿到凭据（用户名或密码为空），改为新建一条会话",
                    phoneCode, reusable.getId());
            return false;
        }
        log.info("云机[{}]平台上已有可用且未过期的 ADB 会话[{}]，直接复用，不再新建会话",
                phoneCode, reusable.getId());
        tunnel.applyCredentials(reused, sessionService);
        tunnel.applySessionItem(reusable, sessionService);
        Instant reusedCreatedAt = tunnel.getConnectExpiresAt() != null
                ? tunnel.getConnectExpiresAt().minusMillis(connect)
                : Instant.now();
        tunnel.setChannelStartAt(reusedCreatedAt);
        tunnel.setLastBuildReason(reason);
        tunnel.setRequestedConnectDurationMs(connect);
        tunnel.setRequestedChannelDurationMs(channel);
        tunnel.setDurationFallback(false);
        recordTunnelLog(tunnel, reason, connect, channel, false, null);
        // 同云机的其它会话一律作废，保证这台云机只占一条并发额度
        cancelOtherSessions(phoneCode, tunnel.getSessionId());
        return true;
    }

    /**
     * 补查会话信息：列表接口不保证带密码，只有 {@code /adb-sessions/info} 才有完整凭据。
     * <p>
     * 已经有了密码就不再查，避免每次复用都多打一次平台接口。
     *
     * @param item 列表里的会话
     * @return 带密码的会话信息；查不到时返回原对象
     */
    private CloudAdbSessionItem refreshSessionInfo(CloudAdbSessionItem item) {
        if (item == null || StrUtil.isBlank(item.getId()) || StrUtil.isNotBlank(item.getPassword())) {
            return item;
        }
        try {
            CloudAdbSessionItem info = sessionService.getSession(item.getId());
            return info == null ? item : info;
        } catch (Exception e) {
            log.debug("查询 ADB 会话[{}]信息失败：{}", item.getId(), e.getMessage());
            return item;
        }
    }

    /**
     * 用会话信息直接拼一份 SSH 凭据。
     * <p>
     * 平台在 {@code /open-api/adb-sessions/info} 里返回了当前密码与网关，有了它们就能
     * 直接接管一条还活着的会话，不必依赖重签 —— 从没首连过的会话平台不给重签，
     * 那正是「旧的用不了、新的建不了」的死锁来源。
     *
     * @param item 会话信息
     * @return SSH 凭据；会话信息里没有密码时返回 null
     */
    private CloudAdbCredentials credentialsFromSession(CloudAdbSessionItem item) {
        if (item == null || StrUtil.isBlank(item.getId()) || StrUtil.isBlank(item.getPassword())) {
            return null;
        }
        String username = StrUtil.blankToDefault(item.getSshUsername(), "adb_" + item.getId());
        return CloudAdbCredentials.builder()
                .id(item.getId())
                .status(item.getStatus())
                .username(username)
                .password(item.getPassword())
                .gateway(item.getGateway())
                .created(Boolean.TRUE)
                .connectExpiresAt(item.getConnectExpiresAt())
                .channelExpiresAt(item.getChannelExpiresAt())
                .hardExpiresAt(item.getHardExpiresAt())
                .build();
    }

    /**
     * 接管平台上那条「传输在线、已经握过手」的会话。
     * <p>
     * 这类会话一般是本实例上一次的遗留：本地记录的 {@code sessionId} 丢了
     * （进程重启、或者上一轮重建失败置空了），平台上的会话却还活着、SSH 也还连着。
     * 之前一律当成「其它实例正在使用」拒绝接管，本实例就被永久锁死：
     * 每分钟重建一次、每分钟失败一次，本地端口还在对外服务一条随时会被作废的通道。
     * <p>
     * 判据是<b>能不能重签出凭据</b>：平台只把密码给会话的创建方，
     * 签得出来就说明这条会话本实例能用（多半是自己的遗留），
     * 被平台拒了才说明确实是别的实例的 —— 那时返回 false，交给上层按「别人在用」处理。
     * <p>
     * 这里不调用 {@code cancelOtherSessions}：接管的是同一条会话，
     * 没有「多出来的会话」要回收，而且别的实例可能正挂在同云机的另一条会话上，
     * 动它就是拆台。
     *
     * @param tunnel   隧道
     * @param session  平台上那条在线的会话
     * @param reason   建立原因，写进建立记录表
     * @param connect  申请的首连时长（毫秒）
     * @param channel  申请的通道时长（毫秒）
     * @return true 表示接管成功，本实例现在用这条会话
     */
    private boolean takeOverOnlineSession(CloudAdbTunnel tunnel, CloudAdbSessionItem session,
                                          String reason, int connect, int channel) {
        String phoneCode = tunnel.getPhoneCode();
        CloudAdbCredentials taken;
        try {
            taken = sessionService.renewCredentials(session.getId());
        } catch (Exception e) {
            log.warn("云机[{}]接管平台上那条在线的 ADB 会话[{}]失败（重签凭据：{}），"
                    + "按「其它实例正在使用」处理", phoneCode, session.getId(), e.getMessage());
            return false;
        }
        if (taken == null || StrUtil.isBlank(taken.getPassword()) || StrUtil.isBlank(taken.getUsername())) {
            log.warn("云机[{}]接管平台上那条在线的 ADB 会话[{}]没拿到凭据（用户名或密码为空），"
                    + "按「其它实例正在使用」处理", phoneCode, session.getId());
            return false;
        }
        log.info("云机[{}]接管平台上那条在线的 ADB 会话[{}]（归属租约在本实例手上，"
                + "这条会话多半是本实例上一次的遗留）", phoneCode, session.getId());
        tunnel.applyCredentials(taken, sessionService);
        tunnel.applySessionItem(session, sessionService);
        Instant takenStart = tunnel.getConnectExpiresAt() != null
                ? tunnel.getConnectExpiresAt().minusMillis(connect)
                : Instant.now();
        tunnel.setChannelStartAt(takenStart);
        tunnel.setLastBuildReason(reason);
        tunnel.setRequestedConnectDurationMs(connect);
        tunnel.setRequestedChannelDurationMs(channel);
        tunnel.setDurationFallback(false);
        recordTunnelLog(tunnel, reason, connect, channel, false, null);
        return true;
    }

    /**
     * 在平台上创建一条 ADB 会话。
     * <p>
     * 平台只在「本次真正创建」和「重签凭据」这两次响应里返回密码，
     * 幂等命中旧会话时 password 为 null，这时重签一次把密码取回来，否则 SSH 认证过不去。
     *
     * @param tunnel  隧道
     * @param connect 申请的首连时长（毫秒）
     * @param channel 申请的通道时长（毫秒）
     * @return 会话凭据
     */
    private CloudAdbCredentials createSession(CloudAdbTunnel tunnel, int connect, int channel) {
        return createSession(tunnel, connect, channel, true);
    }

    /**
     * 真正向平台申请一条 ADB 会话。
     * <p>
     * 默认走平台的任务化创建接口（{@code POST /open-api/phone/adb/create}，任务 34001）：
     * 平台受理即返回任务号与会话号，不等机房把目标端准备好，
     * 凭据要等任务进入终态后从 {@code task/info} 的 {@code result.connection} 取。
     * <p>
     * 配置 {@code callfans.cloud.adb.create-api=sync} 时改走老的
     * {@code POST /open-api/adb-sessions}（创建响应里直接带凭据），用于平台改协议时回退。
     *
     * @param tunnel  隧道
     * @param connect 申请的首连时长（毫秒）
     * @param channel 申请的通道时长（毫秒）
     * @return 会话凭据
     */
    private CloudAdbCredentials createSessionOnPlatform(CloudAdbTunnel tunnel, int connect, int channel) {
        if (!useAsyncCreateApi()) {
            return sessionService.createSession(tunnel.getPhoneCode(),
                    connect, channel, slidingEnabled, idempotencyKey(tunnel));
        }
        CloudAdbCredentials credentials = sessionService.createSessionAsync(tunnel.getPhoneCode(),
                connect, channel, slidingEnabled, createTaskTimeoutMs, createTaskPollMs);
        log.info("云机[{}]异步创建 ADB 会话完成，会话编号：[{}]，网关[{}:{}]，用户[{}]",
                tunnel.getPhoneCode(), credentials.getId(),
                credentials.getGateway() == null ? null : credentials.getGateway().getHost(),
                credentials.getGateway() == null ? null : credentials.getGateway().getPort(),
                credentials.getUsername());
        return credentials;
    }

    /**
     * 是否走平台的任务化创建接口。
     */
    private boolean useAsyncCreateApi() {
        return !("sync".equalsIgnoreCase(StrUtil.trim(createApi)) || "false".equalsIgnoreCase(StrUtil.trim(createApi)));
    }

    /**
     * 在平台上创建一条 ADB 会话（最多换标识重试一次）。
     * <p>
     * <b>幂等标识命中已作废的旧会话时，要换一个标识重新申请</b>：
     * 平台的幂等重放会把上一次那条（已经被我们取消掉的）会话原样返回，
     * 这条会话既没有密码（平台只保存摘要、不会重发），重签凭据也会被平台以
     * {@code 409 ADB 状态或执行版本冲突} 拒掉 —— 于是这台云机每轮建立通道都撞同一个 409，
     * 建立记录表里留下的全是「建立异常」。换一个幂等标识重新申请，才能拿到一条真正可用的新会话。
     *
     * @param tunnel    隧道
     * @param connect   申请的首连时长（毫秒）
     * @param channel   申请的通道时长（毫秒）
     * @param retryable 是否允许换幂等标识重试一次
     * @return 会话凭据
     */
    private CloudAdbCredentials createSession(CloudAdbTunnel tunnel, int connect, int channel, boolean retryable) {
        CloudAdbCredentials credentials;
        try {
            credentials = createSessionOnPlatform(tunnel, connect, channel);
        } catch (BusinessException e) {
            // 平台直接拒了创建：409「ADB 状态或执行版本冲突」多半是幂等标识命中了已作废的旧会话，
            // 换一个新标识再申请一次
            if (!retryable || !isSessionConflict(e)) {
                throw e;
            }
            log.warn("云机[{}]创建 ADB 会话被平台拒绝（{}），换一个幂等标识重新申请一次",
                    tunnel.getPhoneCode(), e.getMessage());
            tunnel.nextAttempt();
            return createSession(tunnel, connect, channel, false);
        } catch (Exception e) {
            // 网络异常（超时 / 连接断开）：平台那边其实已经把会话建出来了，只是响应没回来。
            // 这时候我们手上没有会话编号，既没法用它、也没法作废它，它就在平台上一直占着
            // 租户的并发额度（额度按活着的会话算），别的云机就建不出通道了。
            // 所以先去平台把这台云机刚建出来的那条会话捞回来接管。
            CloudAdbCredentials adopted = adoptSessionCreatedJustNow(tunnel, connect);
            if (adopted != null) {
                log.warn("云机[{}]创建 ADB 会话时网络异常（{}），已从平台找回刚建出来的会话[{}]并接管，"
                                + "不用新建（这条会话已经占着租户的并发额度）",
                        tunnel.getPhoneCode(), e.getMessage(), adopted.getId());
                return adopted;
            }
            throw e;
        }
        if (StrUtil.isNotBlank(credentials.getPassword())) {
            return credentials;
        }
        // 平台幂等命中了同标识的那条会话，密码不重发，重签一次取回来
        log.info("云机[{}]创建会话未返回密码（平台幂等命中了旧会话），重签凭据", tunnel.getPhoneCode());
        CloudAdbCredentials renewed;
        try {
            renewed = sessionService.renewCredentials(credentials.getId());
        } catch (Exception e) {
            // 重签被拒：命中的旧会话已经作废了，换一个幂等标识重新申请一条新的
            if (!retryable) {
                throw new BusinessException("云机[" + tunnel.getPhoneCode() + "]重签 ADB 会话["
                        + credentials.getId() + "]凭据失败：" + e.getMessage());
            }
            log.warn("云机[{}]旧会话[{}]重签凭据失败（{}），换一个幂等标识重新申请一条新会话",
                    tunnel.getPhoneCode(), credentials.getId(), e.getMessage());
            tunnel.nextAttempt();
            return createSession(tunnel, connect, channel, false);
        }
        if (StrUtil.isBlank(renewed.getPassword())) {
            throw new BusinessException("云机[" + tunnel.getPhoneCode() + "]重签 ADB 会话["
                    + credentials.getId() + "]凭据未返回密码");
        }
        // 只把密码和用户名补回来，网关地址等信息沿用创建时的响应
        credentials.setPassword(renewed.getPassword());
        if (StrUtil.isNotBlank(renewed.getUsername())) {
            credentials.setUsername(renewed.getUsername());
        }
        return credentials;
    }

    /**
     * 把「刚刚在平台上建出来、但我们没收到响应」的那条会话捞回来接管。
     * <p>
     * 创建会话是异步的：平台先把会话和授权落库、再让机房打通目标端。
     * 我们的创建请求如果超时 / 断线，平台那边其实已经建出会话了 ——
     * 这条会话在我们手上没有编号，既用不了也作废不了，
     * 就在平台上一直占着租户的并发额度（额度按活着的会话算），
     * 别的云机从此建不出通道。
     * <p>
     * 这里按「这台云机 + 不是本实例正在维护的 + 刚刚创建」三个条件找回那条会话，
     * 重签一次凭据把密码取回来，接着用 —— 既不浪费额度，也不用重新申请。
     *
     * @param tunnel  隧道
     * @param connect 本次申请的首连时长（毫秒），用来反推会话的创建时刻
     * @return 接管到的凭据，找不到返回 null
     */
    private CloudAdbCredentials adoptSessionCreatedJustNow(CloudAdbTunnel tunnel, int connect) {
        List<CloudAdbSessionItem> items;
        try {
            items = sessionService.listSessions(tunnel.getPhoneCode());
        } catch (Exception e) {
            log.debug("云机[{}]查询 ADB 会话列表失败，没法找回刚建出来的会话：{}",
                    tunnel.getPhoneCode(), e.getMessage());
            return null;
        }
        if (CollUtil.isEmpty(items)) {
            return null;
        }
        Set<String> owned = new HashSet<>();
        for (CloudAdbTunnel other : tunnels.values()) {
            if (StrUtil.isNotBlank(other.getSessionId())) {
                owned.add(other.getSessionId());
            }
        }
        CloudAdbSessionItem candidate = null;
        Instant candidateCreatedAt = null;
        for (CloudAdbSessionItem item : items) {
            if (StrUtil.isBlank(item.getId()) || owned.contains(item.getId())) {
                continue;
            }
            if (!isLiveSession(item) || StrUtil.isNotBlank(item.getTerminatedAt())) {
                continue;
            }
            Instant createdAt = sessionCreatedAt(item, connect);
            if (createdAt != null && createdAt.isBefore(Instant.now().minusMillis(ADOPT_WINDOW_MS))) {
                // 不是刚刚建出来的那条，不碰
                continue;
            }
            // 创建时刻推不出来时也当候选：能不能接管由「重签凭据」说了算 ——
            // 平台只把密码给会话的创建方，签得出来就说明这条会话本来就是我们建的
            if (candidate == null || isNewer(createdAt, candidateCreatedAt)) {
                candidate = item;
                candidateCreatedAt = createdAt;
            }
        }
        if (candidate == null) {
            return null;
        }
        CloudAdbCredentials renewed;
        try {
            renewed = sessionService.renewCredentials(candidate.getId());
        } catch (Exception e) {
            log.warn("云机[{}]找回的 ADB 会话[{}]重签凭据失败：{}",
                    tunnel.getPhoneCode(), candidate.getId(), e.getMessage());
            return null;
        }
        if (renewed == null || StrUtil.isBlank(renewed.getPassword())) {
            log.warn("云机[{}]找回的 ADB 会话[{}]重签凭据后没有密码", tunnel.getPhoneCode(), candidate.getId());
            return null;
        }
        if (renewed.getGateway() == null || StrUtil.isBlank(renewed.getGateway().getHost())) {
            // 没有网关地址就没法连 SSH：这条会话留着只会占额度，直接作废
            log.warn("云机[{}]找回的 ADB 会话[{}]没有网关地址，作废它以免白占并发额度",
                    tunnel.getPhoneCode(), candidate.getId());
            cancelSession(candidate.getId());
            return null;
        }
        return renewed;
    }

    /**
     * 推算平台会话的创建时刻。
     * <p>
     * 平台的会话视图里没有创建时间，但「首次连接截止 = 创建时刻 + 我们申请的首连时长」，
     * 所以能反推出来；推不出来就按「刚刚创建」处理（宁可多看一眼，也别漏掉一条孤儿会话）。
     *
     * @param item    会话
     * @param connect 本次申请的首连时长（毫秒）
     * @return 创建时刻，推不出来返回 null
     */
    private Instant sessionCreatedAt(CloudAdbSessionItem item, int connect) {
        Instant connectExpiresAt = sessionService.parseTime(item.getConnectExpiresAt());
        if (connectExpiresAt == null || connect <= 0) {
            return null;
        }
        return connectExpiresAt.minusMillis(connect);
    }

    /**
     * 比较两个创建时刻，{@code a} 是否更新。
     * <p>
     * 推不出来的（null）排在后面 —— 有确切时间的候选更可信。
     *
     * @param a 前一个
     * @param b 后一个
     * @return true 表示 a 更新
     */
    private static boolean isNewer(Instant a, Instant b) {
        if (a == null) {
            return false;
        }
        if (b == null) {
            return true;
        }
        return a.isAfter(b);
    }

    /**
     * 判断异常是不是「ADB 状态或执行版本冲突」。
     * <p>
     * 平台返回的是 HTTP 409、{@code code} 为 {@code 409604801}，
     * 常见于幂等标识命中了一条已经作废的会话（对它重签凭据也是这个错）。
     *
     * @param e 异常
     * @return true 表示是状态 / 版本冲突
     */
    private boolean isSessionConflict(Throwable e) {
        Throwable current = e;
        while (current != null) {
            String message = current.getMessage();
            if (StrUtil.isNotBlank(message)
                    && (message.contains("409604801") || message.contains("状态或执行版本冲突"))) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    /**
     * 建会话，遇到「并发额度已用完」时先回收残留会话再重试一次。
     * <p>
     * 租户并发额度被残留会话占满时，平台对新建会话一律返回
     * {@code HTTP 409 ADB 并发额度已用完}，应用就再也建不出通道了 ——
     * 表现是「日志里全是 409，ADB 怎么重试都连不上」。
     * 这里在收到这类拒绝时，先把没人使用的残留会话回收掉（释放额度），再重试一次；
     * 回收不到任何会话（额度被别人正在使用的会话占着）就把原始异常抛出去，
     * 免得把「有别的实例在用」的情况误报成「本机的问题」。
     *
     * @param tunnel  隧道
     * @param connect 首连时长（毫秒）
     * @param channel 通道时长（毫秒）
     * @return 会话凭据
     */
    private CloudAdbCredentials createSessionWithQuotaRecovery(CloudAdbTunnel tunnel, int connect, int channel) {
        try {
            return createSession(tunnel, connect, channel);
        } catch (BusinessException e) {
            if (!isQuotaExhausted(e)) {
                throw e;
            }
            log.warn("云机[{}]创建 ADB 会话失败：租户并发额度已用尽，先回收无人使用的残留会话再重试一次",
                    tunnel.getPhoneCode());
            int released = reclaimStaleSessions(null);
            if (released <= 0) {
                log.error("云机[{}]租户 ADB 并发额度已用尽，且没有可回收的残留会话。"
                                + "请到云平台控制台中断占额度的会话（待连接 / 等待重连的也算），"
                                + "或确认服务器上是否重复部署了应用实例（多实例要共用同一个 Redis 才能自动选主）",
                        tunnel.getPhoneCode());
                throw e;
            }
            log.info("云机[{}]已回收 [{}] 条残留 ADB 会话，重新申请会话", tunnel.getPhoneCode(), released);
            return createSession(tunnel, connect, channel);
        }
    }

    /**
     * 平台提示「云机已有未结束的 ADB 会话」时的兜底处理。
     * <p>
     * 平台在拒绝创建任务的同时会把那条已有会话的编号带回来（见
     * {@link CloudAdbSessionConflictException#getSessionId()}），这里分两种情况：
     * <ul>
     *     <li>已经完成过首连、且当前没有客户端在用：平台允许重签凭据，直接重签接手，
     *     不浪费一条并发额度；</li>
     *     <li>从没首连过（状态一直「待连接」）：平台不给重签密码，本进程拿不到凭据，
     *     只能先中断它、等平台确认关闭后再重新创建。</li>
     * </ul>
     * 这两种都处理不了的话，这一轮仍然失败，继续走原来的退避重试。
     *
     * @param tunnel   隧道
     * @param conflict 平台返回的冲突信息（带已有会话编号）
     * @param connect  申请的首连时长（毫秒）
     * @param channel  申请的通道时长（毫秒）
     * @return 会话凭据
     */
    private CloudAdbCredentials adoptRejectedSession(CloudAdbTunnel tunnel,
                                                     CloudAdbSessionConflictException conflict,
                                                     int connect, int channel) {
        String phoneCode = tunnel.getPhoneCode();
        String sessionId = conflict.getSessionId();
        if (StrUtil.isBlank(sessionId)) {
            // 平台没告诉我们是哪条会话，处理不了，按原样失败
            throw conflict;
        }
        log.warn("云机[{}]平台已有未结束的 ADB 会话[{}]，先尝试直接接管：{}",
                phoneCode, sessionId, conflict.getMessage());
        CloudAdbSessionItem existing = null;
        try {
            existing = sessionService.getSession(sessionId);
        } catch (Exception e) {
            log.debug("查询云机[{}]已有 ADB 会话[{}]失败：{}", phoneCode, sessionId, e.getMessage());
        }
        // 只有「已经首连成功 + 当前没有别的客户端在用」的会话才允许重签接手：
        // 重签会换掉密码，别的实例正用着它的话会被我们一起打断
        if (existing != null && isLiveSession(existing) && !isSessionOnline(existing)
                && StrUtil.isBlank(existing.getTerminatedAt())) {
            // 会话信息里带着密码就能直接接管，重签都不用走
            CloudAdbCredentials fromSession = credentialsFromSession(existing);
            if (fromSession != null) {
                log.info("云机[{}]接管平台已有的 ADB 会话[{}]（会话信息里带了密码），不再新建会话",
                        phoneCode, sessionId);
                return fromSession;
            }
            try {
                CloudAdbCredentials credentials = sessionService.renewCredentials(sessionId);
                log.info("云机[{}]接管平台已有的 ADB 会话[{}]（重签凭据成功），不再新建会话",
                        phoneCode, sessionId);
                return credentials;
            } catch (Exception e) {
                log.warn("云机[{}]接管已有 ADB 会话[{}]失败（重签凭据：{}），改为先关闭再新建",
                        phoneCode, sessionId, e.getMessage());
            }
        }
        // 从没首连过 / 签不出密码：这条会话本进程永远用不了，关掉它，等平台确认关闭后再建新的
        cancelSession(sessionId);
        if (!awaitSessionTerminated(sessionId)) {
            throw new BusinessException("云机[" + phoneCode + "]上一条 ADB 会话[" + sessionId
                    + "]还在关闭中，等平台确认关闭后再建新通道");
        }
        // 换一个幂等标识：否则下一次申请会被平台重放成刚作废的那条会话
        tunnel.nextAttempt();
        log.info("云机[{}]已关闭无法接管的 ADB 会话[{}]，重新申请一条新会话", phoneCode, sessionId);
        return createSessionWithQuotaRecovery(tunnel, connect, channel);
    }

    /**
     * 判断异常是不是「租户并发额度已用完」。
     * <p>
     * 平台返回的是 HTTP 409，{@code message} 为「ADB 并发额度已用完」，
     * 加上包装后的异常信息里会带上状态码与原始报文，这里两层都认。
     *
     * @param e 异常
     * @return true 表示额度已用尽
     */
    private boolean isQuotaExhausted(Throwable e) {
        Throwable current = e;
        while (current != null) {
            String message = current.getMessage();
            if (StrUtil.isNotBlank(message)
                    && (message.contains("并发额度") || message.contains("额度已用完")
                    || message.contains("409604803"))) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    /**
     * 判断平台的拒绝是不是「时长超范围」引起的。
     * <p>
     * 平台对参数校验失败返回 HTTP 400 / 422，时长不在租户 ADB 策略范围内就是这两种。
     *
     * @param e 平台异常
     * @return true 表示可以降级重试
     */
    private boolean isDurationRejected(BusinessException e) {
        String message = e == null ? null : e.getMessage();
        if (StrUtil.isBlank(message)) {
            return false;
        }
        return message.contains("HTTP 状态码 400") || message.contains("HTTP 状态码 422")
                || message.contains("字段校验失败");
    }

    /**
     * 重新建立一条通道：作废旧会话、新建会话、重连 SSH、真实校验一次。
     * <p>
     * 保活走的就是这条路径 —— 必须真的新建会话，通道截止时间才会往后延。
     *
     * @param tunnel 隧道
     * @param reason 建立原因
     */
    private void rebuildChannel(CloudAdbTunnel tunnel, String reason) {
        tunnel.setLastAttemptAt(Instant.now());
        try {
            buildSession(tunnel, reason, true);
        } catch (Exception e) {
            // 建会话失败必须置成 FAILED：退避（refresh 里按 state==FAILED 判断）才会生效。
            // 不置的话保活每分钟都会重试一次重建，每次重建都会关掉本地监听端口、
            // 打断正在跑的客户端连接，还白烧平台的接口调用。
            tunnel.setState(CloudAdbTunnel.State.FAILED);
            tunnel.setLastError(e.getMessage());
            throw e;
        }
        try {
            openTunnel(tunnel);
            // 校验里的 getprop 就是真实业务活动，不必再单独触发一次（见 ensureTunnel 的说明）
            syncSessionInfo(tunnel);
            boolean usable = verifyAdbUsable(tunnel);
            finishTunnelLog(tunnel, usable);
        } catch (Exception e) {
            finishTunnelLog(tunnel, false);
            throw e;
        }
    }

    /**
     * 判断这次重建是「会话已经失效」还是「到点保活」。
     *
     * @param tunnel 隧道
     * @return 建立原因
     */
    private String rebuildReason(CloudAdbTunnel tunnel) {
        Instant now = Instant.now();
        boolean hardExpired = tunnel.getHardExpiresAt() != null && !now.isBefore(tunnel.getHardExpiresAt());
        boolean channelExpired = tunnel.getChannelExpiresAt() != null && !now.isBefore(tunnel.getChannelExpiresAt());
        if (hardExpired || channelExpired || tunnel.isSessionTerminated()) {
            return CloudAdbTunnelLog.REASON_SESSION_INVALID;
        }
        return CloudAdbTunnelLog.REASON_KEEP_ALIVE;
    }

    /**
     * 把「建立通道」这件事记进表里。
     * <p>
     * 记的是本次申请的时长、平台实际下发的截止时间（也就是这个通道真实能活多久），
     * 以及平台返回的会话编号；失败时把失败原因也记下来，方便回头查为什么没建起来。
     *
     * @param tunnel     隧道
     * @param reason     建立原因
     * @param connect    本次申请的首连时长（毫秒）
     * @param channel    本次申请的通道时长（毫秒）
     * @param fallback   是否降级使用了配置时长
     * @param errorMsg   失败原因，为空表示建立成功
     */
    private void recordTunnelLog(CloudAdbTunnel tunnel, String reason, int connect, int channel,
                                 boolean fallback, String errorMsg) {
        // 同一台云机、同一个失败原因在短时间内反复出现时只记一次：
        // 保活每分钟跑一轮，失败一次就插一行的话，这张表会被同一个错误刷爆，
        // 真正有用的历史反而淹在里面。
        if (StrUtil.isNotBlank(errorMsg)) {
            FailureStamp stamp = lastFailureLog.get(tunnel.getPhoneCode());
            long now = System.currentTimeMillis();
            if (stamp != null && stamp.message().equals(errorMsg) && now - stamp.at() < failureLogDedupMs) {
                log.debug("云机[{}]的 ADB 通道建立失败与上次相同（{}），{} 毫秒内不重复落库",
                        tunnel.getPhoneCode(), errorMsg, failureLogDedupMs);
                return;
            }
            lastFailureLog.put(tunnel.getPhoneCode(), new FailureStamp(errorMsg, now));
        } else {
            lastFailureLog.remove(tunnel.getPhoneCode());
        }
        try {
            CloudAdbTunnelLog entity = new CloudAdbTunnelLog();
            entity.setPhoneCode(tunnel.getPhoneCode());
            entity.setDeviceIp(tunnel.getDeviceIp());
            entity.setLocalAddress(advertisedAddress(tunnel));
            entity.setSessionId(tunnel.getSessionId());
            entity.setBuildReason(reason);
            entity.setAttemptNo(tunnel.getAttempt());
            entity.setConnectDurationMs((long) connect);
            entity.setChannelDurationMs((long) channel);
            entity.setDurationFallback(fallback);
            entity.setConnectExpiresAt(tunnelLogService.toLocalDateTime(tunnel.getConnectExpiresAt()));
            entity.setChannelExpiresAt(tunnelLogService.toLocalDateTime(tunnel.getChannelExpiresAt()));
            entity.setHardExpiresAt(tunnelLogService.toLocalDateTime(tunnel.getHardExpiresAt()));
            entity.setErrorMsg(errorMsg);
            // 平台实际下发的时长：用截止时间倒推，这才是这个通道真实能用的时长
            Instant channelStart = tunnel.getChannelStartAt();
            if (channelStart != null) {
                if (tunnel.getConnectExpiresAt() != null) {
                    entity.setActualConnectDurationMs(
                            tunnel.getConnectExpiresAt().toEpochMilli() - channelStart.toEpochMilli());
                }
                if (tunnel.getChannelExpiresAt() != null) {
                    entity.setActualChannelDurationMs(
                            tunnel.getChannelExpiresAt().toEpochMilli() - channelStart.toEpochMilli());
                }
            }
            Long id = tunnelLogService.record(entity);
            tunnel.setLastLogId(id);
            if (id != null) {
                log.info("云机[{}] ADB 通道建立记录已落库：记录编号={} 原因={} 申请时长(首连 {}ms/通道 {}ms)"
                                + " 实际时长(首连 {}ms/通道 {}ms) 通道截止={}",
                        tunnel.getPhoneCode(), id, reason, connect, channel,
                        entity.getActualConnectDurationMs(), entity.getActualChannelDurationMs(),
                        tunnel.getChannelExpiresAt());
            }
        } catch (Exception e) {
            log.warn("记录云机[{}] ADB 通道建立信息失败：{}", tunnel.getPhoneCode(), e.getMessage());
        }
    }

    /**
     * 回填通道建好之后的可用性校验结果。
     *
     * @param tunnel 隧道
     * @param usable ADB 是否真的可用
     */
    private void finishTunnelLog(CloudAdbTunnel tunnel, boolean usable) {
        tunnelLogService.markResult(tunnel.getLastLogId(), usable, tunnel.getSessionStatus(),
                tunnel.getFirstConnectedAt(), usable ? null : tunnel.getLastError());
    }

    /**
     * 清理同一台云机上残留的、还在占并发额度的 ADB 会话。
     * <p>
     * 服务进程被 kill 时来不及调「中断/取消」，平台上的会话就一直挂着，把租户的并发额度占满，
     * 后面再也建不出新会话（HTTP 409 ADB 并发额度已用完）。建新会话前先把同机的残留会话清掉。
     * <p>
     * <b>但是不能乱清</b>：同一台云机可能被两个应用实例同时保活（多副本、灰度、测试环境忘了停），
     * 另一个实例的会话是<b>正在使用</b>的，把它作废掉就是互相拆台 ——
     * 双方每隔一分钟就打断对方一次，ADB 时好时坏，谁都连不上，板卡额度还被占满。
     * 因此这里只清理「确实没人用」的会话：
     * <ul>
     *     <li>传输状态为「在线」的会话说明还有客户端连着，跳过；</li>
     *     <li>创建时间还在宽限期内的会话跳过 —— 对方可能刚建好、SSH 还在握手中；</li>
     *     <li>其余（离线 + 超过宽限期）才当作残留清理掉。</li>
     * </ul>
     *
     * @param phoneCode 云机业务编号
     */
    private void cleanupStaleSessions(String phoneCode) {
        reclaimStaleSessions(phoneCode);
    }

    /**
     * 回收没人使用的残留 ADB 会话，释放租户的并发额度。
     * <p>
     * 租户的并发额度是有限的（云平台控制台顶部的「租户并发 5/5」就是这个额度），
     * 额度被残留会话占满时，再建会话会被平台以 {@code HTTP 409 ADB 并发额度已用完} 拒绝，
     * ADB 通道就再也建不起来了 —— 表现为「怎么重试都连不上，日志里全是 409」。
     * <p>
     * 残留会话的来源很常见：进程被 kill 时来不及作废、隧道重建时旧会话没清干净、
     * 另一个实例建完就退出了。清理规则跟「建通道前清理同机残留」一致，**不能乱清**：
     * <ul>
     *     <li>传输状态为「在线」的会话说明还有客户端连着，跳过 —— 作废它就是拆别人的台；</li>
     *     <li>创建时间还在宽限期内的会话跳过 —— 对方可能刚建好、SSH 还在握手中；</li>
     *     <li>其余（离线 + 超过宽限期）才当作残留清理掉。</li>
     * </ul>
     *
     * @param phoneCode 云机业务编号，为空表示回收整个租户的残留会话
     * @return 回收掉的会话数量
     */
    public int reclaimStaleSessions(String phoneCode) {
        List<CloudAdbSessionItem> items;
        try {
            items = sessionService.listSessions(phoneCode);
        } catch (Exception e) {
            log.debug("查询云机[{}]残留 ADB 会话失败：{}", phoneCode, e.getMessage());
            return 0;
        }
        if (CollUtil.isEmpty(items)) {
            return 0;
        }
        Instant now = Instant.now();
        int released = 0;
        boolean foreignOnlineReported = false;
        List<String> terminating = new ArrayList<>();
        // 本实例自己正在维护的会话不能当残留清掉：SSH 暂时断开（重连中）时它也是离线的，
        // 租户额度一紧张就会被这里误杀，紧接着重签 409、再用旧密码连必然认证失败
        Set<String> ownedSessionIds = new HashSet<>();
        for (CloudAdbTunnel tunnel : tunnels.values()) {
            if (StrUtil.isNotBlank(tunnel.getSessionId())) {
                ownedSessionIds.add(tunnel.getSessionId());
            }
        }
        for (CloudAdbSessionItem item : items) {
            if (item == null || StrUtil.isBlank(item.getId()) || !isLiveSession(item)) {
                continue;
            }
            if (ownedSessionIds.contains(item.getId())) {
                continue;
            }
            if (isSessionOnline(item)) {
                // 还有别的实例连着这台云机，不能动
                if (!foreignOnlineReported) {
                    foreignOnlineReported = true;
                    log.warn("云机[{}]检测到其它实例正在使用的 ADB 会话[{}]（传输在线），本实例不会作废它。"
                                    + "同一台云机的 ADB 通道只能由一个实例维护，否则双方会互相打断，谁都连不上；"
                                    + "请确认没有重复部署（多实例共用同一个 Redis 才能自动选主）",
                            phoneCode, item.getId());
                }
                continue;
            }
            if (isSessionYoung(item, now)) {
                // 刚创建不久，对方可能正在连接，先不动
                continue;
            }
            try {
                sessionService.interruptSession(item.getId());
            } catch (Exception e) {
                log.debug("中断残留 ADB 会话[{}]失败：{}", item.getId(), e.getMessage());
            }
            try {
                sessionService.cancelSession(item.getId());
            } catch (Exception e) {
                log.debug("取消残留 ADB 会话[{}]失败：{}", item.getId(), e.getMessage());
            }
            released++;
            markRevoked(item.getId());
            terminating.add(item.getId());
            log.info("云机[{}]清理残留 ADB 会话[{}]，释放并发额度", phoneCode, item.getId());

        }
        // 等这些会话真的进终态再走：平台拿到目标关闭确认前，它们还占着这台云机的通道，
        // 马上新建会话只会一直停在「准备中」，校验永远过不了
        awaitSessionsTerminated(terminating);
        return released;
    }

    /**
     * 找一条可以复用的、属于这台云机的 ADB 会话。
     * <p>
     * 平台上一个云机同时只允许一条通道生效，所以同一台云机挂着好几条会话时，
     * 除了最新那条，其余都是占着并发额度的废会话。这里挑一条还能用的直接复用，
     * 避免「一台云机建两条会话」把租户的并发额度吃掉一半。
     * <p>
     * 可以复用的条件：会话还活着（状态 0/1）、没有终态、没到绝对截止与通道截止，
     * 没连上过的话首连期限也不能过；另外本进程刚刚作废过的会话不算
     * （作废请求发出去之后平台状态不会立刻变，复用它等于复用一条正在作废的会话）。
     *
     * @param phoneCode 云机业务编号
     * @return 可复用的会话，没有返回 null
     */
    private CloudAdbSessionItem findReusableSession(String phoneCode) {
        List<CloudAdbSessionItem> items;
        try {
            items = sessionService.listSessions(phoneCode);
        } catch (Exception e) {
            log.debug("查询云机[{}]已有的 ADB 会话失败：{}", phoneCode, e.getMessage());
            return null;
        }
        if (CollUtil.isEmpty(items)) {
            return null;
        }
        Instant now = Instant.now();
        CloudAdbSessionItem best = null;
        for (CloudAdbSessionItem item : items) {
            if (!isReusableSession(item, now)) {
                continue;
            }
            if (best == null || isBetterSession(item, best)) {
                best = item;
            }
        }
        return best;
    }

    /**
     * 我们的会话握手一直没成功，而平台上另一条会话已经连上了 —— 把这台云机让给对方。
     * <p>
     * 平台一个云机同时只允许一条通道生效：两个实例同时保活同一台云机时，
     * 先建的那条会话的 SSH 转发虽然建起来了，但 ADB 握手永远完不成
     * （通道被后建的那条占着），表现就是本地端口连上去「Connection refused」，
     * 而且这条废会话还一直占着租户的并发额度，几个云机下来额度就满了。
     * <p>
     * 这里识别出这种情况后，直接作废自己的会话、把隧道关掉，把并发额度还回去，
     * 让真正连上的那个实例独享这台云机。
     *
     * @param tunnel 隧道
     * @return true 表示已经让出，本实例不再管这台云机
     */
    private boolean yieldToOnlineSession(CloudAdbTunnel tunnel) {
        String sessionId = tunnel.getSessionId();
        // 自己这条已经握手成功过，就不是废会话
        if (StrUtil.isBlank(sessionId) || tunnel.isFirstConnected()) {
            return false;
        }
        // 刚建好还在等握手，不着急放弃
        if (tunnel.getLastAttemptAt() == null
                || System.currentTimeMillis() - tunnel.getLastAttemptAt().toEpochMilli() < handshakeTimeoutMs) {
            return false;
        }
        List<CloudAdbSessionItem> items;
        try {
            items = sessionService.listSessions(tunnel.getPhoneCode());
        } catch (Exception e) {
            log.debug("查询云机[{}]已有的 ADB 会话失败：{}", tunnel.getPhoneCode(), e.getMessage());
            return false;
        }
        if (CollUtil.isEmpty(items)) {
            return false;
        }
        for (CloudAdbSessionItem item : items) {
            if (item == null || sessionId.equals(item.getId())) {
                continue;
            }
            // 别的会话已经完成过 ADB 握手、而且传输还在线：通道被它占着
            if (StrUtil.isBlank(item.getFirstConnectedAt()) || !isSessionOnline(item)) {
                continue;
            }
            log.warn("云机[{}]的 ADB 会话[{}]握手一直没成功，而平台上的会话[{}]已经连上"
                            + "（同一台云机同时只允许一条通道生效），本实例作废自己的会话、把这台云机让给对方，"
                            + "不再占用并发额度。多实例部署时它们要共用同一个 Redis 才能自动选主",
                    tunnel.getPhoneCode(), sessionId, item.getId());
            cancelSession(sessionId);
            closeTunnel(tunnel.getPhoneCode());
            return true;
        }
        return false;
    }

    /**
     * 会话能不能直接复用。
     *
     * @param item 会话
     * @param now  当前时间
     * @return true 表示可以复用
     */
    private boolean isReusableSession(CloudAdbSessionItem item, Instant now) {        if (item == null || StrUtil.isBlank(item.getId()) || !isLiveSession(item)) {
            return false;
        }
        if (StrUtil.isNotBlank(item.getTerminatedAt())) {
            return false;
        }
        Instant revokedAt = revokedSessions.get(item.getId());
        if (revokedAt != null && now.isBefore(revokedAt.plusMillis(revokedSessionGraceMs))) {
            return false;
        }
        Instant hard = sessionService.parseTime(item.getHardExpiresAt());
        if (hard != null && !now.isBefore(hard)) {
            return false;
        }
        Instant channel = sessionService.parseTime(item.getChannelExpiresAt());
        if (channel != null && !now.isBefore(channel)) {
            return false;
        }
        if (StrUtil.isBlank(item.getFirstConnectedAt())) {
            // 还没连上过的会话要看首连期限。
            // 期限过了平台并不会立刻关掉会话（实测仍是「可连接」，会话信息里也还带着密码），
            // 这时作废重建只会让本地端口反复关停、RPA 连上一次被打断一次；
            // 能不能用交给后面「能不能拿到密码 / SSH 连不连得上」去判断。
            Instant connect = sessionService.parseTime(item.getConnectExpiresAt());
            if (connect != null && !now.isBefore(connect)) {
                // 会话还活着（上面已校验 status/terminatedAt）就继续用
                return true;
            }
        }
        return true;
    }

    /**
     * 比较两个会话，挑选更值得复用的那个。
     * <p>
     * 已经完成过首次 ADB 连接的会话优先 —— 它已经过了首连期限，通道截止时间是确定的；
     * 同等条件下通道截止更晚的优先。
     *
     * @param candidate 候选会话
     * @param current   当前选中的会话
     * @return true 表示候选会话更值得复用
     */
    private boolean isBetterSession(CloudAdbSessionItem candidate, CloudAdbSessionItem current) {
        boolean candidateConnected = StrUtil.isNotBlank(candidate.getFirstConnectedAt());
        boolean currentConnected = StrUtil.isNotBlank(current.getFirstConnectedAt());
        if (candidateConnected != currentConnected) {
            return candidateConnected;
        }
        Instant candidateChannel = sessionService.parseTime(candidate.getChannelExpiresAt());
        Instant currentChannel = sessionService.parseTime(current.getChannelExpiresAt());
        if (candidateChannel == null) {
            return false;
        }
        if (currentChannel == null) {
            return true;
        }
        return candidateChannel.isAfter(currentChannel);
    }

    /**
     * 作废同一台云机上的其它会话，保证这台云机只占一条并发额度。
     * <p>
     * 平台上一个云机同时只允许一条通道生效，多出来的会话只会占着租户的并发额度，
     * 把「ADB 并发额度已用完」提前引爆。这里把除 {@code keepSessionId} 之外的
     * 同云机会话全部作废（先中断再取消，跟 {@link #closePlatformSession(CloudAdbTunnel)} 一样）。
     *
     * @param phoneCode      云机业务编号
     * @param keepSessionId 保留的会话编号
     * @return 作废掉的会话数量
     */
    private int cancelOtherSessions(String phoneCode, String keepSessionId) {
        List<CloudAdbSessionItem> items;
        try {
            items = sessionService.listSessions(phoneCode);
        } catch (Exception e) {
            log.debug("查询云机[{}]的其它 ADB 会话失败：{}", phoneCode, e.getMessage());
            return 0;
        }
        if (CollUtil.isEmpty(items)) {
            return 0;
        }
        int cancelled = 0;
        Instant now = Instant.now();
        for (CloudAdbSessionItem item : items) {
            if (item == null || StrUtil.isBlank(item.getId()) || !isLiveSession(item)) {
                continue;
            }
            if (StrUtil.equals(item.getId(), keepSessionId)) {
                continue;
            }
            if (StrUtil.isNotBlank(item.getTerminatedAt())) {
                continue;
            }
            // 本进程已经作废过的会话，不用再作废一次
            Instant revokedAt = revokedSessions.get(item.getId());
            if (revokedAt != null && now.isBefore(revokedAt.plusMillis(revokedSessionGraceMs))) {
                continue;
            }
            // 传输在线：还有客户端正用着这条会话，多半是另一个实例。
            // 作废它就是把对方的通道拆了 —— 双方会互相打断、每隔一分钟重建一次，
            // 本地端口跟着被关，adb 一直报 Connection refused。
            // 这种会话只能等它自己结束（对方退出或超时）再回收。
            if (isSessionOnline(item)) {
                log.warn("云机[{}]还有一条传输在线的 ADB 会话[{}]（其它实例正在使用），本实例不作废它。"
                        + "同一台云机的 ADB 通道只能由一个实例维护，否则双方互相打断，谁都连不上",
                        phoneCode, item.getId());
                continue;
            }
            // 刚建好、还在宽限期内：对方可能正在 SSH 握手中，动它同样是拆台
            if (isSessionYoung(item, now)) {
                log.warn("云机[{}]的 ADB 会话[{}]刚建好、还在宽限期内，本实例这一轮先不动它",
                        phoneCode, item.getId());
                continue;
            }
            try {
                sessionService.interruptSession(item.getId());
            } catch (Exception e) {
                log.debug("中断多余的 ADB 会话[{}]失败：{}", item.getId(), e.getMessage());
            }
            try {
                sessionService.cancelSession(item.getId());
            } catch (Exception e) {
                log.debug("作废多余的 ADB 会话[{}]失败：{}", item.getId(), e.getMessage());
            }
            markRevoked(item.getId());
            cancelled++;
            log.info("云机[{}]存在多余的 ADB 会话[{}]，已作废，保证一台云机只占一条并发额度",
                    phoneCode, item.getId());
        }
        return cancelled;
    }

    /**
     * 定期巡检同云机有没有多出来的会话，有就作废掉。
     * <p>
     * 保活每分钟跑一轮，每次都去平台上查一遍会话列表太频繁，
     * 这里按云机限流：默认 5 分钟巡检一次。
     *
     * @param tunnel 隧道
     */
    private void cancelOtherSessionsIfDue(CloudAdbTunnel tunnel) {
        String phoneCode = tunnel.getPhoneCode();
        long now = System.currentTimeMillis();
        Long last = lastDedupCheck.get(phoneCode);
        if (last != null && now - last < dedupCheckIntervalMs) {
            return;
        }
        lastDedupCheck.put(phoneCode, now);
        cancelOtherSessions(phoneCode, tunnel.getSessionId());
    }

    /**
     * 作废一条平台会话：先中断再取消。
     * <p>
     * 已连接的会话只能中断，待连接的会话只能取消，
     * 平台对状态不符的请求会返回 409，所以两种都试一遍，谁生效算谁。
     *
     * @param sessionId 会话编号
     * @return true 表示发起过作废
     */
    private boolean cancelSession(String sessionId) {
        if (StrUtil.isBlank(sessionId)) {
            return false;
        }
        try {
            sessionService.interruptSession(sessionId);
        } catch (Exception e) {
            log.debug("中断 ADB 会话[{}]失败：{}", sessionId, e.getMessage());
        }
        try {
            sessionService.cancelSession(sessionId);
        } catch (Exception e) {
            log.debug("作废 ADB 会话[{}]失败：{}", sessionId, e.getMessage());
        }
        markRevoked(sessionId);
        return true;
    }

    /**
     * 记下这个会话刚被本进程作废，短时间内不再复用。
     *
     * @param sessionId 会话编号
     */
    private void markRevoked(String sessionId) {        if (StrUtil.isBlank(sessionId)) {
            return;
        }
        revokedSessions.put(sessionId, Instant.now());
        if (revokedSessions.size() > 500) {
            Instant threshold = Instant.now().minusMillis(Math.max(60000L, revokedSessionGraceMs));
            revokedSessions.entrySet().removeIf(entry -> entry.getValue().isBefore(threshold));
        }
    }

    /**
     * 会话是不是还活着（活着才占并发额度）。
     * <p>
     * 平台的状态：0 待连接、1 连接中（含重连等待）、2 中断、3 取消。
     *
     * @param item 会话
     * @return true 表示还活着
     */
    private boolean isLiveSession(CloudAdbSessionItem item) {
        Integer status = item.getStatus();
        return status == null || status == 0 || status == 1;
    }

    /**
     * 会话是不是正有人连着（传输状态在线）。
     * <p>
     * 平台传输状态：0 离线、1 在线、2 等待重连。在线说明有客户端（某个应用实例的 SSH 转发）
     * 正在用这条会话，作废它就是在拆别人的台。
     *
     * @param item 会话
     * @return true 表示正在使用中
     */
    private boolean isSessionOnline(CloudAdbSessionItem item) {
        return item.getTransportState() != null && item.getTransportState() == 1;
    }

    /**
     * 会话是不是还在宽限期内（刚创建不久）。
     * <p>
     * 平台不返回会话创建时间，但首连截止时间就是「创建时间 + 申请的首连时长」，
     * 倒推一下就能拿到创建时间。申请的首连时长取配置里较小的那个，
     * 这样推出来的创建时间偏晚（会话偏「新」），宁可多留一会儿也不误杀。
     *
     * @param item 会话
     * @param now  当前时间
     * @return true 表示会话还在宽限期内
     */
    private boolean isSessionYoung(CloudAdbSessionItem item, Instant now) {
        Instant connectExpiresAt = sessionService.parseTime(item.getConnectExpiresAt());
        if (connectExpiresAt == null) {
            // 判断不出来就当它还年轻，不动
            return true;
        }
        int duration = Math.min(connectDurationMs, maxConnectDurationMs);
        Instant createdAt = connectExpiresAt.minusMillis(duration);
        return createdAt.plusMillis(Math.max(0L, cleanupGraceMs)).isAfter(now);
    }

    /**
     * 等平台把会话准备好：目标端打通、状态变成「可连接」（controlState=1）才算能连。
     * <p>
     * 平台建会话只是发了授权，云机里的 ADB 目标端还要平台自己打通，这段时间会话一直是
     * 「准备中」（controlState=0）。目标端没准备好就去连 SSH，网关不认这条会话的密码，
     * 报出来的是 {@code Auth fail for methods 'password'}，跟密码真错一个样 ——
     * 分不清就会把一条本来好的会话作废掉，然后每分钟重建一次，永远连不上。
     * <p>
     * 查不到控制状态（平台没返回或查询失败）时按「可连接」处理，不因为这个字段卡住。
     *
     * @param tunnel 隧道
     * @return true 表示会话已经可连接（或者平台没给控制状态）
     */
    private boolean awaitSessionReady(CloudAdbTunnel tunnel) {
        String sessionId = tunnel.getSessionId();
        if (StrUtil.isBlank(sessionId)) {
            return false;
        }
        long deadline = System.currentTimeMillis() + Math.max(0L, sessionReadyTimeoutMs);
        while (true) {
            CloudAdbSessionItem item = null;
            try {
                item = sessionService.getSession(sessionId);
            } catch (Exception e) {
                log.debug("查询 ADB 会话[{}]的控制状态失败：{}", sessionId, e.getMessage());
            }
            if (item == null || item.getControlState() == null || item.getControlState() == 1) {
                return true;
            }
            if (item.getControlState() == 3) {
                log.warn("云机[{}]的 ADB 会话[{}]在等待可用期间被平台关闭（控制状态{}），重新建一条",
                        tunnel.getPhoneCode(), sessionId, item.getControlState());
                return false;
            }
            if (System.currentTimeMillis() >= deadline) {
                log.debug("云机[{}]的 ADB 会话[{}]等待 {}ms 仍是准备中，这轮先不连网关",
                        tunnel.getPhoneCode(), sessionId, sessionReadyTimeoutMs);
                return false;
            }
            try {
                Thread.sleep(SESSION_READY_POLL_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
    }

    /**
     * 等平台把一条会话真正关掉（拿到「目标关闭确认」，进入终态）。
     * <p>
     * 平台作废会话要等云机那边确认关闭才进终态，这段时间会话还占着这台云机的通道，
     * 这时候再建一条新的，新会话会一直停在「准备中」（平台一个云机同时只允许一条通道生效）。
     *
     * @param sessionId 会话编号
     * @return true 表示平台已经确认关闭（或查不到这条会话），false 表示还在停止处理中
     */
    private boolean awaitSessionTerminated(String sessionId) {
        if (StrUtil.isBlank(sessionId)) {
            return true;
        }
        long deadline = System.currentTimeMillis() + Math.max(0L, sessionTerminateTimeoutMs);
        while (true) {
            CloudAdbSessionItem item = null;
            try {
                item = sessionService.getSession(sessionId);
            } catch (Exception e) {
                log.debug("查询 ADB 会话[{}]的终态失败：{}", sessionId, e.getMessage());
                return true;
            }
            // 只认「已关闭确认」（controlState=3）：业务状态变成 2 中断 / 3 取消 时，
            // 云机那边可能还在停止处理中（controlState=2），通道还占着，
            // 这时急着建新会话，新会话会一直停在「准备中」，SSH 认证也会被网关拒掉。
            if (item == null || item.getControlState() == null || item.getControlState() == 3) {
                return true;
            }
            if (System.currentTimeMillis() >= deadline) {
                log.warn("ADB 会话[{}]作废后 {}ms 内没有等到平台的关闭确认（控制状态仍为 {}），"
                                + "云机还在停止处理旧通道，这轮先不建新会话，下一轮继续等",
                        sessionId, sessionTerminateTimeoutMs, item.getControlState());
                return false;
            }
            try {
                Thread.sleep(SESSION_TERMINATE_POLL_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return true;
            }
        }
    }

    /**
     * 等一批会话真正进入终态（中断 / 取消，或写入了终态时间）。
     * <p>
     * 平台作废会话要等云机那边确认关闭才进终态，请求发出去时会话还活着、还占着这台云机的通道。
     * 这时候马上新建一条，新会话会一直停在「准备中」，校验也永远过不了 ——
     * 表现就是「一分钟建一条、作废一条，ADB 一直连不上」。
     * 所以作废完必须等它们进终态再往下建。
     * <p>
     * 超时也继续往下走：清理请求已经发出去了，平台下一轮巡检会收尾，不能让保活线程一直卡住。
     *
     * @param sessionIds 会话编号集合
     */
    private void awaitSessionsTerminated(Collection<String> sessionIds) {
        if (CollUtil.isEmpty(sessionIds)) {
            return;
        }
        List<String> pending = new ArrayList<>(sessionIds);
        long deadline = System.currentTimeMillis() + Math.max(0L, sessionTerminateTimeoutMs);
        while (!pending.isEmpty() && System.currentTimeMillis() < deadline) {
            pending.removeIf(this::isSessionTerminated);
            if (pending.isEmpty()) {
                return;
            }
            try {
                Thread.sleep(SESSION_TERMINATE_POLL_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        if (!pending.isEmpty()) {
            log.warn("等待 ADB 会话{}进入终态超时，平台侧可能还没释放并发额度，下一轮继续清理", pending);
        }
    }

    /**
     * 会话是不是已经进入终态（中断 / 取消）。
     *
     * @param sessionId 会话编号
     * @return true 表示已经结束
     */
    private boolean isSessionTerminated(String sessionId) {
        try {
            CloudAdbSessionItem item = sessionService.getSession(sessionId);
            if (item == null) {
                return true;
            }
            // 业务状态 2 中断 / 3 取消 不代表通道已经放出来：云机那边可能还在停止处理中，
            // 平台要拿到「目标关闭确认」才会把控制状态置成 3（已关闭确认），
            // 只有这时新建的会话才能真正接管这台云机
            return item.getControlState() == null || item.getControlState() == 3;
        } catch (Exception e) {
            // 查不到就别再等了，按结束处理，下一轮巡检还会兜底
            log.debug("查询 ADB 会话[{}]终态失败：{}", sessionId, e.getMessage());
            return true;
        }
    }


    /**
     * 建立 SSH 连接与本地端口转发。
     *
     * @param tunnel 隧道
     */
    private void openTunnel(CloudAdbTunnel tunnel) {
        closeGateway(tunnel);
        tunnel.setState(CloudAdbTunnel.State.CONNECTING);
        // 平台建好会话后还要在云机里打通 ADB 目标端，这期间会话是「准备中」。
        // 目标端没准备好就连 SSH，网关不认这条会话的密码，报出来的是
        // 「Auth fail for methods 'password'」，跟密码真错一个样。
        // 先等它变成「可连接」再连，别把这种误判当成密码错。
        awaitSessionReady(tunnel);
        // 等不到「可连接」就不要再连了：连上去必然认证失败，然后我们又会把
        // 一条本来还能用的会话作废掉，重新申请出来的会话同样还在准备中 ——
        // 反复重建、永远「等待重连」就是这么来的。这轮只等，让平台把目标端准备好。
        CloudAdbSessionItem view = fetchSession(tunnel);
        Integer controlState = view == null ? null : view.getControlState();
        if (controlState != null && controlState != 1) {
            if (controlState == 3) {
                log.warn("云机[{}]的 ADB 会话[{}]还没连上就被平台关闭了（控制状态 3），下次重新建立",
                        tunnel.getPhoneCode(), tunnel.getSessionId());
                closePlatformSession(tunnel);
            } else {
                log.debug("云机[{}]的 ADB 会话[{}]还没准备好（控制状态={}，传输状态={}），"
                                + "这轮先不连网关，等平台就绪后再试",
                        tunnel.getPhoneCode(), tunnel.getSessionId(), controlState,
                        view.getTransportState());
            }
            tunnel.setLastError("ADB 会话还没到可连接状态（控制状态=" + controlState + "）");
            throw new BusinessException("云机[" + tunnel.getPhoneCode()
                    + "] ADB 会话还没到可连接状态（控制状态=" + controlState + "），等平台就绪后再连");
        }
        // 连之前把凭据上下文留在日志里（密码只打印摘要），
        // 下次再报 Auth fail 时能直接看出是不是用户名 / 密码 / 网关不对
        log.debug("云机[{}] 连接平台 ADB 网关：会话[{}] 用户[{}] 密码指纹[{}] 网关[{}:{}]"
                        + " 业务状态[{}] 传输状态[{}] 控制状态[{}]",
                tunnel.getPhoneCode(), tunnel.getSessionId(), tunnel.getUsername(),
                passwordFingerprint(tunnel.getPassword()), tunnel.getGatewayHost(), tunnel.getGatewayPort(),
                view == null ? null : view.getStatus(), view == null ? null : view.getTransportState(),
                controlState);
        CloudAdbSshGateway gateway = createSshGateway(tunnel);
        try {
            gateway.connect(tunnel.getBindHost(), tunnel.getLocalPort(), sshConnectTimeoutMs, sshKeepAliveMs);
            tunnel.setGateway(gateway);
            tunnel.setState(CloudAdbTunnel.State.ACTIVE);
            tunnel.setLastError(null);
            tunnel.setLastRefreshAt(Instant.now());
            // 通道建好之后，把本机 adb 服务里可能残留的传输断掉：
            // 云机的 adbd 只接一条传输，本机 adb 挂着它就等于把这条通道占死，
            // 真正要用它的客户端（RPA）再连只会拿到 offline。
            releaseAdbAfterEstablish(tunnel);
        } catch (Exception e) {
            gateway.close();
            tunnel.setState(CloudAdbTunnel.State.FAILED);
            tunnel.setLastError(e.getMessage());
            if (isLocalListenFailure(e)) {
                // 本地端口被占用是本机的问题，平台会话本身是好的：
                // 保留它下次直接重连，别把一条好好的会话作废掉又去新建
                log.warn("云机[{}] ADB 隧道本地监听失败，保留平台会话[{}]下次重连：{}",
                        tunnel.getPhoneCode(), tunnel.getSessionId(), e.getMessage());
            } else {
                // 会话已经是「可连接」还认证失败，才是真的凭据不对；旧会话留着只会
                // 每轮拿同一套密码再撞一次「Auth fail for methods 'password'」。
                // 直接作废，释放并发额度，下次重新建一条会话
                //（作废时会等平台确认关闭，停不下来就不建新的）。
                log.warn("云机[{}] ADB 隧道建立失败{}（控制状态：{}，用户：{}，密码指纹：{}），"
                                + "作废平台会话[{}]，下次关闭通道重新建立：{}",
                        tunnel.getPhoneCode(), isAuthFailure(e) ? "（SSH 认证失败）" : "",
                        controlState, tunnel.getUsername(), passwordFingerprint(tunnel.getPassword()),
                        tunnel.getSessionId(), e.getMessage());
                closePlatformSession(tunnel);
            }
            throw new BusinessException("云机[" + tunnel.getPhoneCode() + "] ADB 隧道建立失败：" + e.getMessage());
        }
    }

    /**
     * 创建 SSH 网关连接。
     * <p>
     * 单独抽出来是为了让单元测试能替换成「连不上」的假网关，
     * 不去真的连平台的网关。
     *
     * @param tunnel 隧道
     * @return SSH 网关连接
     */
    protected CloudAdbSshGateway createSshGateway(CloudAdbTunnel tunnel) {
        CloudAdbSshGateway gateway = new CloudAdbSshGateway(tunnel.getUsername(), tunnel.getPassword(),
                tunnel.getGatewayHost(), tunnel.getGatewayPort(), tunnel.getGatewayHostKey());
        gateway.setWarmUpEnabled(warmUpSessionEnabled);
        return gateway;
    }

    /**
     * 判断异常是不是 SSH 认证失败。
     * <p>
     * JSch 在密码认证被拒时抛的是 {@code Auth fail for methods 'password'}，
     * 系统 ssh 客户端则是 {@code Permission denied (password)}。
     *
     * @param e 异常
     * @return true 表示是认证失败
     */
    private boolean isAuthFailure(Exception e) {
        String message = e == null || e.getMessage() == null ? "" : e.getMessage();
        return message.contains("Auth fail")
                || message.contains("Permission denied")
                || message.contains("USERAUTH fail");
    }

    /**
     * 判断异常是不是「本地端口监听失败」。
     * <p>
     * 这是本机的问题（端口被别的进程占了、或者当前系统不允许绑定那个地址），
     * 平台下发的会话本身是好的，不该因为它把会话作废掉。
     *
     * @param e 异常
     * @return true 表示本地监听失败
     */
    private boolean isLocalListenFailure(Exception e) {
        String message = e == null || e.getMessage() == null ? "" : e.getMessage();
        return message.contains("监听本地端口");
    }

    /**
     * 关闭本地 SSH 连接。
     *
     * @param tunnel 隧道
     */
    private void closeGateway(CloudAdbTunnel tunnel) {
        CloudAdbSshGateway gateway = tunnel.getGateway();
        if (gateway == null) {
            return;
        }
        gateway.close();
        tunnel.setGateway(null);
    }

    /**
     * 给 SSH 网关连接发一次保活包。
     * <p>
     * 平台网关不回应 JSch 的 server-alive 全局请求，所以 keepalive 是关的；
     * 空闲连接会被 NAT / 防火墙静默回收，而 JSch 发现不了。这里每轮保活发一个
     * SSH_MSG_IGNORE，写失败就说明连接已经坏了，作废 SSH 会话交给下面的重连处理。
     * <p>
     * 只作废 SSH、不关本地监听端口：端口是应用自己监听的，下一个客户端连进来
     * 会按需重连；关掉端口外部 adb 就会撞上 {@code Connection refused}。
     *
     * @param tunnel 隧道
     * @return true 表示连接还在（或本来就没连），false 表示保活失败、SSH 会话已作废
     */
    private boolean keepAliveGateway(CloudAdbTunnel tunnel) {
        CloudAdbSshGateway gateway = tunnel.getGateway();
        if (gateway == null || !gateway.isConnected()) {
            return true;
        }
        try {
            gateway.keepAlive();
            return true;
        } catch (Exception e) {
            log.warn("云机[{}] ADB 网关 SSH 保活失败，作废这条 SSH 会话（本地端口保留），等客户端连进来按需重连：{}",
                    tunnel.getPhoneCode(), e.getMessage());
            gateway.invalidateSession();
            return false;
        }
    }

    /**
     * 会话是不是还能用同一套账号密码重连。
     * <p>
     * 平台的状态是「等待重连」时，说明之前连通过、现在只是断开等待客户端重连，
     * 在通道有效期内用原密码重连即可（密码只在创建 / 重签时更换）。
     * 会话已经终止、还在准备中 / 停止处理中、或者没有密码时，只能重建。
     *
     * @param view       平台会话视图，查不到时为 null
     * @param terminated 本地记录的会话是否已终止
     * @param password   本地保存的会话密码
     * @return true 表示可以直接重连
     */
    static boolean canReconnectSameSession(CloudAdbSessionItem view, boolean terminated, String password) {
        if (view == null || terminated || StrUtil.isBlank(password)) {
            return false;
        }
        // 控制状态 1 = 可连接；3 = 已关闭确认，重连也连不上
        return view.getControlState() != null && view.getControlState() == 1
                && StrUtil.isBlank(view.getTerminatedAt())
                && isLiveStatus(view.getStatus());
    }

    /**
     * 业务状态是不是还活着（0 待连接 / 1 连接中，含重连等待）。
     *
     * @param status 业务状态
     * @return true 表示未进入终态
     */
    private static boolean isLiveStatus(Integer status) {
        return status == null || status == 0 || status == 1;
    }

    /**
     * 用现有会话的账号密码重新连 SSH，不新建平台会话。
     * <p>
     * 平台允许网络短暂断开后在通道有效期内重连，本地端口也不用换（端口本来就是按
     * 云机稳定分配的）。失败时保留会话下一轮再试；认证被拒才作废会话，
     * 下一轮重建，避免拿着同一套已经失效的密码每轮撞一次 Auth fail。
     *
     * @param tunnel 隧道
     * @return true 表示重连且 ADB 校验都通过了
     */
    private boolean reconnectGateway(CloudAdbTunnel tunnel) {
        tunnel.setState(CloudAdbTunnel.State.CONNECTING);
        CloudAdbSshGateway gateway = tunnel.getGateway();
        try {
            if (gateway != null && gateway.isListening()) {
                // 本地端口还在：只重建 SSH，端口保持监听，外面的 adb 不会在这几秒里
                // 撞上 Connection refused（平台在客户端断开后会断掉 SSH，端口不能跟着断）
                gateway.reconnect();
            } else {
                closeGateway(tunnel);
                gateway = createSshGateway(tunnel);
                gateway.connect(tunnel.getBindHost(), tunnel.getLocalPort(), sshConnectTimeoutMs, sshKeepAliveMs);
                tunnel.setGateway(gateway);
            }
            tunnel.setState(CloudAdbTunnel.State.ACTIVE);
            tunnel.setLastError(null);
            tunnel.setLastRefreshAt(Instant.now());
            log.info("云机[{}] 已用原会话[{}]重连 ADB 网关，本地转发[{}:{}]",
                    tunnel.getPhoneCode(), tunnel.getSessionId(), tunnel.getBindHost(), tunnel.getLocalPort());
        } catch (Exception e) {
            tunnel.setLastError(e.getMessage());
            if (tunnel.getGateway() != gateway) {
                // 新建的网关没接管成功：把它的监听端口关掉，别占着端口
                gateway.close();
            }
            if (isAuthFailure(e)) {
                // 凭据失效：本地端口也要让出来，下一轮重建会话时会重新监听
                closeGateway(tunnel);
                log.warn("云机[{}] 用原会话[{}]重连被网关拒绝（认证失败），作废会话下一轮重建：{}",
                        tunnel.getPhoneCode(), tunnel.getSessionId(), e.getMessage());
                closePlatformSession(tunnel);
            } else if (tunnel.getGateway() != null) {
                // 端口留着：下一个 ADB 客户端连进来时还会再试一次
                tunnel.setState(CloudAdbTunnel.State.ACTIVE);
                log.warn("云机[{}] 用原会话[{}]重连 ADB 网关失败，保留会话和本地端口下一轮再试：{}",
                        tunnel.getPhoneCode(), tunnel.getSessionId(), e.getMessage());
            } else {
                tunnel.setState(CloudAdbTunnel.State.FAILED);
                log.warn("云机[{}] 用原会话[{}]重连 ADB 网关失败，下一轮再试：{}",
                        tunnel.getPhoneCode(), tunnel.getSessionId(), e.getMessage());
            }
            return false;
        }
        boolean usable = verifyAdbUsable(tunnel);
        if (!usable) {
            log.warn("云机[{}] 用原会话[{}]重连后 ADB 仍不可用：{}",
                    tunnel.getPhoneCode(), tunnel.getSessionId(), tunnel.getLastError());
        }
        return usable;
    }

    /**
     * 作废平台侧的 ADB 会话，释放租户并发额度。
     *
     * @param tunnel 隧道
     * @return true 表示平台已确认关闭；false 表示还在停止处理中，这轮不能建新会话
     */
    private boolean closePlatformSession(CloudAdbTunnel tunnel) {
        String sessionId = tunnel.getSessionId();
        if (StrUtil.isBlank(sessionId)) {
            return true;
        }
        // 先中断再取消：已连接的会话只能中断，待连接的会话只能取消，
        // 平台对状态不符的请求会返回 409，这里两种都试一遍，谁生效算谁
        cancelSession(sessionId);
        // 等平台真的把这条会话关掉再走：作废要等云机那边确认关闭才进终态，
        // 这段时间会话还占着这台云机的通道，马上再建一条新的会一直停在「准备中」，
        // 进而 SSH 认证失败（网关不认还没准备好的会话）—— 这就是通道反复重建的根源
        if (!awaitSessionTerminated(sessionId)) {
            return false;
        }
        tunnel.setSessionId(null);
        tunnel.setPassword(null);
        // 作废之后换一个幂等标识：标识不变的话，下一次申请会被平台幂等重放成这条已作废的会话，
        // 重放回来的会话没有密码、重签也会被平台 409 拒掉（「ADB 状态或执行版本冲突」），
        // 这台云机就会一轮接一轮地卡在「建立异常」上。
        tunnel.nextAttempt();
        return true;
    }

    /**
     * 同步平台侧的会话视图，校正本地记录的截止时间与首次连接状态。
     *
     * @param tunnel 隧道
     * @return 平台返回的会话视图，查不到返回 null
     */
    private CloudAdbSessionItem syncSessionInfo(CloudAdbTunnel tunnel) {
        CloudAdbSessionItem item = fetchSession(tunnel);
        if (item != null) {
            tunnel.applySessionItem(item, sessionService);
        }
        return item;
    }

    /**
     * 查一次平台侧的会话视图，查不到返回 null。
     *
     * @param tunnel 隧道
     * @return 会话视图
     */
    private CloudAdbSessionItem fetchSession(CloudAdbTunnel tunnel) {
        String sessionId = tunnel.getSessionId();
        if (StrUtil.isBlank(sessionId)) {
            return null;
        }
        try {
            return sessionService.getSession(sessionId);
        } catch (Exception e) {
            log.warn("查询 ADB 会话[{}]信息失败：{}", sessionId, e.getMessage());
            return null;
        }
    }

    /**
     * 密码指纹，只用于在日志里区分「是不是同一份密码」，不泄露密码本身。
     *
     * @param password 密码
     * @return 指纹
     */
    private static String passwordFingerprint(String password) {
        return StrUtil.isBlank(password) ? "空" : DigestUtil.sha1Hex(password).substring(0, 8);
    }

    /**
     * 在通道续期窗口内产生一次真实的 ADB 业务流量，让平台把通道往后顺延。
     *
     * @param tunnel 隧道
     */
    private void triggerActivity(CloudAdbTunnel tunnel) {
        if (channelOnly) {
            // 只建通道：不对云机跑任何 adb 指令，滑动续期自然推不动。
            // decide() 那边会因为「活动没推动截止时间」把滑动降级成「通道到期前重建」。
            log.debug("云机[{}]只建通道模式，不产生 ADB 业务活动", tunnel.getPhoneCode());
            return;
        }
        if (!activityTriggerEnabled) {
            return;
        }
        String address = adbAddress(tunnel);
        try {
            connectAdbDevice(tunnel, address, false);
            execCommand(adbCmd("-s", address, "shell", "echo", "keepalive"), adbCommandTimeoutMs);
        } catch (Exception e) {
            log.warn("云机[{}]触发 ADB 业务活动失败：{}", tunnel.getPhoneCode(), e.getMessage());
        } finally {
            // 活动流量已经产生，用完就断开，别占着云机唯一的一条 ADB 传输
            releaseAdb(tunnel, address);
        }
    }

    /**
     * 连上云机的 ADB，必要时把 adb 服务里那条已经死掉的传输清掉重连。
     * <p>
     * adb 服务对同一个地址只保留一条传输：隧道重建之后原来那条传输已经断了，
     * 但 adb 服务里的记录还在、状态是 {@code offline}，这时候再执行 {@code adb connect}
     * 是没用的（它认为这个地址已经连上了），必须先 {@code adb disconnect} 把死传输清掉再连。
     * <p>
     * 设备状态正常时不做重置（除非 force），避免把正在使用的连接打断。
     *
     * @param phoneCode 云机业务编号
     * @param address   ADB 地址
     * @param force     是否强制断开重连（不管当前状态是不是正常）
     * @return {@code adb devices} 的输出
     * @throws IOException          命令执行异常
     * @throws InterruptedException 等待被中断
     */
    private String connectAdbDevice(String phoneCode, String address, boolean force)
            throws IOException, InterruptedException {
        String connectOutput = execCommandForOutput(adbCmd("connect", address), adbCommandTimeoutMs);
        String devicesOutput = execCommandForOutput(adbCmd("devices"), adbCommandTimeoutMs);
        String state = adbDeviceState(devicesOutput, address);
        if ("device".equals(state) && !force) {
            return devicesOutput;
        }
        String retryDevicesOutput = devicesOutput;
        int attempts = Math.max(1, connectRetryAttempts);
        for (int i = 1; i <= attempts; i++) {
            log.warn("云机[{}] ADB 地址[{}]状态为[{}]，第{}/{}次断开重连（connect 输出：{}）",
                    phoneCode, address, state, i, attempts, oneLine(connectOutput));
            try {
                execCommandForOutput(adbCmd("disconnect", address), adbCommandTimeoutMs);
            } catch (Exception e) {
                log.debug("云机[{}] adb disconnect {} 失败：{}", phoneCode, address, e.getMessage());
            }
            // 断开后必须等一会儿：云机/gateway 还没释放那条传输时立刻重连会被拒
            sleepQuietly(connectRetryDelayMs);
            connectOutput = execCommandForOutput(adbCmd("connect", address), adbCommandTimeoutMs);
            retryDevicesOutput = execCommandForOutput(adbCmd("devices"), adbCommandTimeoutMs);
            state = adbDeviceState(retryDevicesOutput, address);
            if ("device".equals(state)) {
                return retryDevicesOutput;
            }
        }
        // adb connect 的输出不能丢：连不上时它写的是 Connection refused / failed to authenticate
        // 这类真正的原因，只打「device not found」等于什么都没说
        log.error("云机[{}] ADB 地址[{}]断开重连 {} 次后仍不可用（最后一次 connect 输出：{}，devices：{}）",
                phoneCode, address, attempts, oneLine(connectOutput), oneLine(retryDevicesOutput));
        return retryDevicesOutput;
    }

    /**
     * 睡眠，被中断时恢复中断标记并立即返回。
     *
     * @param millis 毫秒
     */
    private void sleepQuietly(long millis) {
        if (millis <= 0) {
            return;
        }
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * 把命令输出压成一行，方便打在一条日志里。
     *
     * @param output 命令输出
     * @return 单行、超长截断的输出
     */
    private String oneLine(String output) {
        if (StrUtil.isBlank(output)) {
            return "(无输出)";
        }
        String flattened = output.replaceAll("\\R+", " | ").trim();
        return flattened.length() > 500 ? flattened.substring(0, 500) + "…" : flattened;
    }

    /**
     * 连上云机的 ADB，并先把隧道本地监听地址上残留的传输清掉。
     * <p>
     * 早先应用自己用 {@code 127.0.0.1:端口} 连云机、运维用「服务器地址:端口」连，
     * 同一台云机在 adb 服务里会留下两条传输；云机里的 adbd 只接一条 TCP，
     * 旧的那条不断开，新连上去的那条也只能是 {@code offline}。
     *
     * @param tunnel  隧道
     * @param address 要连接的地址
     * @param force   是否强制断开重连（不管当前状态是不是正常）
     * @return {@code adb devices} 的输出
     * @throws IOException          命令执行异常
     * @throws InterruptedException 等待被中断
     */
    private String connectAdbDevice(CloudAdbTunnel tunnel, String address, boolean force)
            throws IOException, InterruptedException {
        if (channelOnly) {
            // 只建通道：不连云机。通道是留给真正要用它的客户端（RPA）的，
            // 这里再 connect 一次就把对方的传输顶掉了。
            log.debug("云机[{}]只建通道模式，跳过 adb connect {}", tunnel.getPhoneCode(), address);
            return null;
        }
        disconnectLocalAlias(tunnel, address);
        return connectAdbDevice(tunnel.getPhoneCode(), address, force);
    }

    /**
     * 断开隧道本地监听地址上的残留传输，保证一台云机在 adb 服务里只挂一条连接。
     *
     * @param tunnel  隧道
     * @param address 要连接的地址（跟本地监听地址相同时不需要处理）
     */
    private void disconnectLocalAlias(CloudAdbTunnel tunnel, String address) {
        String local = tunnel.getLocalAddress();
        if (!publishMode() || local.equals(address)) {
            return;
        }
        try {
            execCommandForOutput(adbCmd("disconnect", local), adbCommandTimeoutMs);
            log.debug("云机[{}]清掉本地监听地址[{}]上的 ADB 传输，避免同一台云机挂两条连接",
                    tunnel.getPhoneCode(), local);
        } catch (Exception e) {
            log.debug("云机[{}] adb disconnect {} 失败：{}", tunnel.getPhoneCode(), local, e.getMessage());
        }
    }

    /**
     * 通道建好之后，把本机 adb 服务里残留的传输断掉。
     * <p>
     * 隧道端口之前可能被本机 adb 服务连过（老口径下应用自己 connect 云机做校验），
     * 传输还挂在 adb 服务里没释放。这条传输就是云机 adbd 唯一的那条，
     * 挂着不放手，真正要用这条通道的客户端（RPA）再连只能是 {@code offline}。
     * <p>
     * 断开的地址就是「任务下发给 RPA 时用的那个 ip 和端口」：
     * <b>{@code task-execute-ip + 隧道端口}</b>
     * （跟 {@code CloudDeviceRpaAddressResolver} 拼 RPA 地址的口径完全一致，
     * RPA 连的就是这个地址，这里断的就是它）。
     * 另外把「对外公布的地址」和「本地监听地址」也各断一次：
     * 这几个地址可能指向同一条隧道，但 adb 服务里记的是客户端实际连过的那个地址。
     *
     * @param tunnel 隧道
     */
    private void releaseAdbAfterEstablish(CloudAdbTunnel tunnel) {
        // 1. 任务下发给 RPA 的地址（执行机 IP + 这台云机的隧道端口，
        //    没配执行机 IP 时就是对外公布的地址）
        String taskAddress = rpaDialAddress(tunnel);
        disconnectAdbQuietly(tunnel, taskAddress, "通道建立后");
        // 2. 对外公布的地址、3. 本地监听地址
        String advertised = advertisedAddress(tunnel);
        String local = tunnel.getLocalAddress();
        if (!advertised.equals(taskAddress)) {
            disconnectAdbQuietly(tunnel, advertised, "通道建立后");
        }
        if (!local.equals(taskAddress) && !local.equals(advertised)) {
            disconnectAdbQuietly(tunnel, local, "通道建立后");
        }
    }

    /**
     * 执行一次 {@code adb disconnect}，失败只记日志。
     * <p>
     * 对没连过的地址，adb 会返回非 0（{@code error: no such device}），属于正常情况。
     *
     * @param tunnel  隧道
     * @param address 要断开的地址
     * @param scene   场景描述，只用于日志
     */
    private void disconnectAdbQuietly(CloudAdbTunnel tunnel, String address, String scene) {
        if (StrUtil.isBlank(address)) {
            return;
        }
        try {
            execCommandForOutput(adbCmd("disconnect", address), adbCommandTimeoutMs);
            log.info("云机[{}]{}断开 ADB[{}]，把云机唯一那条 ADB 传输让给使用方",
                    tunnel.getPhoneCode(), scene, address);
        } catch (Exception e) {
            log.debug("云机[{}] adb disconnect {} 失败：{}", tunnel.getPhoneCode(), address, e.getMessage());
        }
    }

    /**
     * 用完 ADB 后断开这条传输，把云机唯一的一条 ADB 连接让给别的 adb 服务。
     * <p>
     * 云机里的 adbd 只接一条 TCP 传输，应用这边校验 / 保活之后如果一直挂着，
     * 同一个隧道地址在别的机器（如 RPA）上用另一个 adb 服务再连，只会是 {@code offline}。
     * 断开只是释放连接，不影响隧道本身，后台真要跑设备命令时会按需重新连上。
     *
     * @param tunnel  隧道
     * @param address 本次用过的 ADB 地址
     */
    private void releaseAdb(CloudAdbTunnel tunnel, String address) {
        if (!releaseAfterUse || StrUtil.isBlank(address)) {
            return;
        }
        try {
            execCommandForOutput(adbCmd("disconnect", address), adbCommandTimeoutMs);
            log.debug("云机[{}]用完 ADB 后断开[{}]，把云机的 ADB 传输让出去", tunnel.getPhoneCode(), address);
        } catch (Exception e) {
            log.debug("云机[{}] adb disconnect {} 失败：{}", tunnel.getPhoneCode(), address, e.getMessage());
        }
    }

    /**
     * 校验云机当前确实能通过 ADB 使用，并把结果打进日志。
     * <p>
     * 隧道建起来只说明 SSH 通道在，设备是不是真的能用（ADB 服务是否正常、设备是不是 online、
     * 是不是授权态）要真跑一次 adb 命令才知道。这里做一次真实探测，并输出一条可以直接核对的日志：
     * 地址、连接状态、机型、系统版本、会话号、通道截止时间。
     *
     * @param tunnel 隧道
     * @return true 表示设备确实可用
     */
    public boolean verifyAdbUsable(CloudAdbTunnel tunnel) {
        tunnel.setLastVerifyAt(Instant.now());
        if (channelOnly) {
            // 只建通道：不对云机跑 adb 指令，改成看通道自身的状态
            return verifyChannelAlive(tunnel);
        }
        String address = adbAddress(tunnel);
        try {
            return verifyAdbUsable(tunnel, address);
        } catch (Exception e) {
            String local = tunnel.getLocalAddress();
            if (!local.equals(address)) {
                // publish-host 配的是外部地址、应用这边没有回环时，对外地址连不通，
                // 退回隧道的本地监听地址，别把这种情况当成云机不可用
                log.warn("云机[{}]对外地址[{}]应用侧连不上（{}），改用本地监听地址[{}]再校验一次",
                        tunnel.getPhoneCode(), address, e.getMessage(), local);
                try {
                    return verifyAdbUsable(tunnel, local);
                } catch (Exception retry) {
                    log.error("云机[{}] ADB 可用性校验失败：地址={} 原因={}", tunnel.getPhoneCode(), local,
                            retry.getMessage());
                    tunnel.setLastError(retry.getMessage());
                    return false;
                }
            }
            log.error("云机[{}] ADB 可用性校验失败：地址={} 原因={}", tunnel.getPhoneCode(), address, e.getMessage());
            tunnel.setLastError(e.getMessage());
            return false;
        }
    }

    /**
     * 只建通道模式下的可用性校验。
     * <p>
     * 不对云机执行任何 adb 指令，只看通道自身的两个状态：
     * <ul>
     *     <li>本地监听还在不在（客户端能连进来的前提）；</li>
     *     <li>SSH 会话还在不在（没客户端时平台会把 SSH 断掉、显示「等待重连」，
     *     这时通道其实还是通的，客户端连进来网关会自己重连）。</li>
     * </ul>
     *
     * @param tunnel 隧道
     * @return true 表示通道还在
     */
    private boolean verifyChannelAlive(CloudAdbTunnel tunnel) {
        CloudAdbSshGateway gateway = tunnel.getGateway();
        boolean listening = gateway != null && gateway.isListening();
        if (listening) {
            // 没完成首连时每轮保活都会校验一次，成功日志只在「恢复可用」时打一条，
            // 平时降到 DEBUG，否则每台云机每分钟一条一模一样的「校验通过」
            boolean recovered = !tunnel.isAdbUsable();
            tunnel.setAdbUsable(true);
            tunnel.setLastError(null);
            if (recovered) {
                log.info("云机[{}] ADB 通道校验通过：本地监听[{}]，对外地址[{}]，SSH 在线={}"
                                + "（只建通道，不对云机执行 adb 指令）",
                        tunnel.getPhoneCode(), tunnel.getLocalAddress(), advertisedAddress(tunnel),
                        gateway.isConnected());
            } else {
                log.debug("云机[{}] ADB 通道校验通过：本地监听[{}]，SSH 在线={}",
                        tunnel.getPhoneCode(), tunnel.getLocalAddress(), gateway.isConnected());
            }
            return true;
        }
        tunnel.setAdbUsable(false);
        tunnel.setLastError("ADB 通道不可用：本地监听已断开");
        log.warn("云机[{}] ADB 通道不可用：本地监听[{}] 已断开，对外地址[{}]",
                tunnel.getPhoneCode(), tunnel.getLocalAddress(), advertisedAddress(tunnel));
        return false;
    }

    /**
     * 用指定地址做一次真实的 ADB 可用性校验，校验完把这条传输断开让出去。
     *
     * @param tunnel  隧道
     * @param address ADB 地址
     * @return true 表示设备确实可用
     * @throws Exception 命令执行异常
     */
    private boolean verifyAdbUsable(CloudAdbTunnel tunnel, String address) throws Exception {
        try {
            return doVerifyAdbUsable(tunnel, address);
        } finally {
            releaseAdb(tunnel, address);
        }
    }

    /**
     * 用指定地址做一次真实的 ADB 可用性校验。
     *
     * @param tunnel  隧道
     * @param address ADB 地址
     * @return true 表示设备确实可用
     * @throws Exception 命令执行异常
     */
    private boolean doVerifyAdbUsable(CloudAdbTunnel tunnel, String address) throws Exception {
        String devicesOutput;
        String model;
        String android;
        try {
            devicesOutput = connectAdbDevice(tunnel, address, false);
            model = execCommandForOutput(
                    adbCmd("-s", address, "shell", "getprop", "ro.product.model"), adbCommandTimeoutMs);
            android = execCommandForOutput(
                    adbCmd("-s", address, "shell", "getprop", "ro.build.version.release"), adbCommandTimeoutMs);
        } catch (Exception e) {
            // 常见情况：adb 服务里那条传输已经死了（状态还是 device，实际连不通），
            // 强制断开重连一次再试
            log.warn("云机[{}] ADB 校验失败（{}），断开重连后再试一次", tunnel.getPhoneCode(), e.getMessage());
            devicesOutput = connectAdbDevice(tunnel, address, true);
            model = execCommandForOutput(
                    adbCmd("-s", address, "shell", "getprop", "ro.product.model"), adbCommandTimeoutMs);
            android = execCommandForOutput(
                    adbCmd("-s", address, "shell", "getprop", "ro.build.version.release"), adbCommandTimeoutMs);
        }
        String state = adbDeviceState(devicesOutput, address);
        if ("device".equals(state)) {
            // 周期性校验成功没什么信息量，只在「从不可用恢复」时打 INFO，其余降到 DEBUG
            boolean recovered = !tunnel.isAdbUsable();
            tunnel.setAdbUsable(true);
            tunnel.setLastError(null);
            if (recovered) {
                log.info("云机[{}] ADB 可用性校验通过：地址={} 状态={} 机型={} 系统=Android {} 会话={} 通道截止={}",
                        tunnel.getPhoneCode(), address, state, model, android,
                        tunnel.getSessionId(), tunnel.getChannelExpiresAt());
            } else {
                log.debug("云机[{}] ADB 可用性校验通过：地址={} 状态={} 机型={}",
                        tunnel.getPhoneCode(), address, state, model);
            }
            return true;
        }
        log.error("云机[{}] ADB 不可用：地址={} 状态={} devices=[{}]",
                tunnel.getPhoneCode(), address, state, devicesOutput);
        tunnel.setAdbUsable(false);
        tunnel.setLastError("ADB 连接状态异常：" + state);
        return false;
    }

    /**
     * 从 {@code adb devices} 的输出里取某个地址的连接状态。
     *
     * @param devicesOutput adb devices 输出
     * @param address       设备地址
     * @return 状态（device / offline / unauthorized …），设备不在列表里返回 null
     */
    private String adbDeviceState(String devicesOutput, String address) {
        if (StrUtil.isBlank(devicesOutput)) {
            return null;
        }
        for (String line : devicesOutput.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("List of devices")) {
                continue;
            }
            String[] parts = trimmed.split("\\s+");
            if (parts.length >= 2 && address.equals(parts[0])) {
                return parts[1];
            }
        }
        return null;
    }

    /**
     * 该隧道是否到了该做可用性校验的时候。
     *
     * @param tunnel 隧道
     * @param now    当前时间
     * @return true 表示需要校验
     */
    private boolean shouldVerify(CloudAdbTunnel tunnel, Instant now) {
        Instant last = tunnel.getLastVerifyAt();
        return last == null || now.toEpochMilli() - last.toEpochMilli() >= verifyIntervalMs;
    }

    /**
     * 执行本地命令。
     *
     * @param command    命令
     * @param timeoutMs 超时（毫秒）
     * @throws IOException          命令执行异常
     * @throws InterruptedException 等待被中断
     */
    private void execCommand(List<String> command, int timeoutMs) throws IOException, InterruptedException {
        execCommandForOutput(command, timeoutMs);
    }

    /**
     * 执行本地命令并返回输出（标准输出与标准错误合并）。
     * <p>
     * 输出单独开一个线程读，避免命令把管道写满后卡死。
     *
     * @param command    命令
     * @param timeoutMs 超时（毫秒）
     * @return 命令输出
     * @throws IOException          命令执行异常
     * @throws InterruptedException 等待被中断
     */
    protected String execCommandForOutput(List<String> command, int timeoutMs) throws IOException, InterruptedException {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        StringBuffer output = new StringBuffer();
        Thread reader = new Thread(() -> {
            try (InputStream in = process.getInputStream()) {
                byte[] chunk = new byte[4096];
                int length;
                while ((length = in.read(chunk)) > 0) {
                    output.append(new String(chunk, 0, length, StandardCharsets.UTF_8));
                }
            } catch (IOException e) {
                // 进程被强制销毁时读取失败，忽略即可，退出码那边会体现
            }
        }, "adb-exec-reader");
        reader.setDaemon(true);
        reader.start();
        boolean finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS);
        if (!finished) {
            process.destroyForcibly();
            // 强制杀掉之后还要等它真的退出，否则子进程会变成僵尸（<defunct>）挂在本进程下面，
            // 攒多了 ps 里全是僵尸，进程表和文件描述符都会被占住。
            process.waitFor(2, TimeUnit.SECONDS);
            throw new IOException("命令执行超时：" + String.join(" ", command));
        }
        reader.join(1000);
        String text = output.toString().trim();
        if (process.exitValue() != 0) {
            throw new IOException("命令退出码 " + process.exitValue() + "：" + String.join(" ", command)
                    + (StrUtil.isBlank(text) ? "" : "，输出：" + text));
        }
        return text;
    }

    /**
     * 生成会话创建的幂等标识。
     * <p>
     * 同一台云机的同一次创建尝试必须用同一个标识，失败重试才能命中平台侧已有的会话；
     * 作废重建时换一个标识，避免命中已作废的会话。
     *
     * @param tunnel 隧道
     * @return 幂等标识
     */
    private String idempotencyKey(CloudAdbTunnel tunnel) {
        return IDEMPOTENCY_PREFIX + DigestUtil.sha1Hex(
                processSalt + ":" + tunnel.getPhoneCode() + ":" + tunnel.getAttempt());
    }

    /**
     * 为一台云机创建隧道对象，并决定它的本地监听地址。
     * <p>
     * 优先用云机自己的平台内网 IP：把这个 IP 挂到本机回环网卡上，隧道直接绑它，
     * 本机 adb 里出现的设备名就是「平台 IP:5555」，跟实体设备的调用方式完全一致，
     * 也不需要把地址额外落库（IP 本身就是稳定的）。
     * <p>
     * 挂不上去（普通 macOS 需要 sudo、容器没有 NET_ADMIN）时退回回环地址方案。
     *
     * @param phoneCode 云机业务编号
     * @param deviceIp  云机容器 IP
     * @return 隧道
     */
    private CloudAdbTunnel createTunnel(String phoneCode, String deviceIp) {
        CloudAdbTunnel tunnel;
        if (publishMode()) {
            // 对外发布方案：每台云机占一个独立端口，监听 0.0.0.0，
            // 部署后端的那台服务器上 adb connect 127.0.0.1:<端口> 就能连上。
            // 端口这里先不分配，等真要建通道时再给 —— 租户的 ADB 并发额度有限，
            // 云机再多人，跑着通道的也就那么几台，端口不该被没建成的隧道占着。
            tunnel = new CloudAdbTunnel(phoneCode, "127.0.0.1", 0);
            tunnel.setBindHost(StrUtil.isBlank(bindAddress) ? "0.0.0.0" : bindAddress);
            tunnel.setDeviceIp(deviceIp);
            return tunnel;
        }
        if (StrUtil.isNotBlank(deviceIp) && !"loopback".equalsIgnoreCase(localAddressMode)) {
            if (ensureLocalAddress(deviceIp)) {
                tunnel = new CloudAdbTunnel(phoneCode, deviceIp, localPort);
                tunnel.setDeviceIp(deviceIp);
                return tunnel;
            }
            if ("device-ip".equalsIgnoreCase(localAddressMode)) {
                throw new BusinessException("云机[" + phoneCode + "]无法使用平台地址[" + deviceIp
                        + "]建立 ADB 隧道：本机不能绑定该地址");
            }
        }
        int index = loopbackCursor.getAndIncrement();
        String[] address = allocateLocalAddress(index);
        tunnel = new CloudAdbTunnel(phoneCode, address[0], Integer.parseInt(address[1]));
        tunnel.setDeviceIp(deviceIp);
        return tunnel;
    }

    /**
     * 给隧道分配对外发布的端口（已经分过的不动）。
     * <p>
     * 只在真正要建通道时才分配：租户的 ADB 并发额度是有限的（实测 4 个），
     * 云机有多少台都不会把端口区间占光 —— 没建出通道的云机不占端口。
     *
     * @param tunnel 隧道
     */
    private void assignPublishPort(CloudAdbTunnel tunnel) {
        if (!publishMode() || tunnel.getLocalPort() > 0) {
            return;
        }
        tunnel.setLocalPort(allocatePublishPort(tunnel.getPhoneCode()));
    }

    /**
     * 归还对外发布的端口。
     * <p>
     * 隧道关掉之后端口就能给别的云机用了；
     * 这台云机下次重建时仍会优先拿回原来那个端口（历史记录里留着）。
     *
     * @param phoneCode 云机业务编号
     */
    private void releasePublishPort(String phoneCode) {
        Integer port = publishPorts.remove(phoneCode);
        if (port != null) {
            publishPortOwners.remove(port, phoneCode);
        }
    }

    /**
     * 是否走「对外发布」方案。
     *
     * @return true 表示每台云机占一个独立端口、监听 0.0.0.0
     */
    private boolean publishMode() {
        return "publish".equalsIgnoreCase(localAddressMode);
    }

    /**
     * 给云机分配一个对外发布的本地端口。
     * <p>
     * 端口区间是 {@code local-port} ~ {@code local-port + publish-port-count - 1}，
     * 优先用云机编号的哈希值定位端口（同一台云机在所有部署上算出来的端口一样，
     * 换服务器部署时只要照着同一个地址连就行），撞上了就往后顺延一个。
     *
     * @param phoneCode 云机业务编号
     * @return 本地端口
     */
    private int allocatePublishPort(String phoneCode) {
        Integer existing = publishPorts.get(phoneCode);
        if (existing != null) {
            return existing;
        }
        int count = Math.max(1, publishPortCount);
        // 上次用过的端口优先：重启之后地址不变，运维记下来的 adb connect 不会失效
        Integer restored = restoredPublishPorts.get(phoneCode);
        if (restored != null && inPublishRange(restored, count)) {
            String owner = publishPortOwners.putIfAbsent(restored, phoneCode);
            if (owner == null || owner.equals(phoneCode)) {
                publishPorts.put(phoneCode, restored);
                return restored;
            }
        }
        int start = Math.floorMod(phoneCode.hashCode(), count);
        for (int i = 0; i < count; i++) {
            int port = localPort + ((start + i) % count);
            String owner = publishPortOwners.putIfAbsent(port, phoneCode);
            if (owner == null || owner.equals(phoneCode)) {
                publishPorts.put(phoneCode, port);
                return port;
            }
        }
        throw new BusinessException("云机[" + phoneCode + "]没有可用的 ADB 端口："
                + localPort + " ~ " + (localPort + count - 1)
                + " 都被别的云机占用了，请调大 callfans.cloud.adb.publish-port-count"
                + "（端口数要能装下同时在线的云机数：板卡数 × 每板开数）");
    }

    /**
     * 端口是否在可发布区间内。
     *
     * @param port  端口
     * @param count 端口数量
     * @return 在区间内返回 true
     */
    private boolean inPublishRange(int port, int count) {
        return port >= localPort && port <= localPort + count - 1;
    }

    /**
     * 从建立记录里把上次分配过的端口读回来。
     * <p>
     * 每建一次隧道都会记下当时用的对外地址，这里按云机编号取最近一条，
     * 重启后同一台云机继续用同一个端口。
     * <p>
     * 这里只记「偏好」，不当场占用：端口是真正建通道时才分的，
     * 免得几百台历史云机把端口区间提前占光，轮到真正要用的那几台时反而分不到。
     */
    private void restorePublishPorts() {
        Map<String, String> addresses = tunnelLogService.listLatestAddresses(500);
        if (addresses.isEmpty()) {
            return;
        }
        int count = Math.max(1, publishPortCount);
        int restored = 0;
        for (Map.Entry<String, String> entry : addresses.entrySet()) {
            int port = parsePort(entry.getValue());
            if (port <= 0 || !inPublishRange(port, count)) {
                continue;
            }
            restoredPublishPorts.put(entry.getKey(), port);
            restored++;
        }
        if (restored > 0) {
            log.info("云机 ADB 端口偏好已按历史记录恢复，共 [{}] 台", restored);
        }
    }

    /**
     * 从「地址:端口」里取出端口。
     *
     * @param address 地址
     * @return 端口，取不到返回 -1
     */
    private int parsePort(String address) {
        if (StrUtil.isBlank(address)) {
            return -1;
        }
        int index = address.lastIndexOf(':');
        if (index < 0 || index == address.length() - 1) {
            return -1;
        }
        try {
            return Integer.parseInt(address.substring(index + 1).trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /**
     * 应用自己访问这台云机的 ADB 地址。
     * <p>
     * adb 是按「地址字符串」登记传输的：同一台云机，应用用 {@code 127.0.0.1:5746}、
     * 运维用 {@code 172.19.0.2:5746} 去连，在 adb 服务里就是两条不同的传输；
     * 而云机里的 adbd 只接一条 TCP 客户端，后连的那条会一直停在 {@code offline}
     * （{@code adb connect} 还会回 {@code already connected}，因为这条传输已经登记过了）。
     * <p>
     * 所以应用自己也必须用「对外公布的地址」：保活时断开重连的，就是运维在
     * {@code adb devices} 里看到的那一条，不会再出现「应用连上了、运维这条一直 offline」。
     *
     * @param tunnel 隧道
     * @return ADB 地址
     */
    private String adbAddress(CloudAdbTunnel tunnel) {
        String advertised = advertisedAddress(tunnel);
        return StrUtil.isBlank(advertised) ? tunnel.getLocalAddress() : advertised;
    }

    /**
     * 拼一条 adb 命令。
     * <p>
     * 配置了 {@link #clientServer} 时带上 {@code -H/-P}，让命令发给指定的 adb 服务；
     * 没配置就走本进程默认的 {@code 127.0.0.1:5037}。
     *
     * @param args adb 子命令及参数
     * @return 完整命令
     */
    private List<String> adbCmd(String... args) {
        List<String> command = new ArrayList<>();
        command.add("adb");
        if (StrUtil.isNotBlank(clientServer)) {
            int index = clientServer.lastIndexOf(':');
            if (index > 0 && index < clientServer.length() - 1) {
                command.add("-H");
                command.add(clientServer.substring(0, index));
                command.add("-P");
                command.add(clientServer.substring(index + 1));
            } else {
                command.add("-H");
                command.add(clientServer);
            }
        }
        command.addAll(List.of(args));
        return command;
    }

    /**
     * 对外公布的 ADB 地址。
     * <p>
     * 就是「在这台机器上用 adb 连这台云机时该填的地址」：
     * 对外发布方案下是「服务器地址:端口」，其余方案就是本进程内的本地地址。
     *
     * @param tunnel 隧道
     * @return 对外地址，形如 {@code 172.25.0.30:5555}
     */
    public String advertisedAddress(CloudAdbTunnel tunnel) {
        if (!publishMode()) {
            return tunnel.getLocalAddress();
        }
        return dialablePublishHost() + ":" + tunnel.getLocalPort();
    }

    /**
     * 下发给 RPA 的云机地址。
     * <p>
     * 显式配了 {@code task-execute-ip} 就用它（NAT 场景：对外公布的地址不是 RPA 能拨的地址）；
     * 没配就用隧道对外公布的地址，保证「公布给谁的地址」和「下发给 RPA 的地址」永远是同一个，
     * 不会出现两处配成不同 IP、RPA 一直连不上或者连到别的机器上的情况。
     *
     * @param tunnel 隧道
     * @return RPA 拨号用的地址，形如 {@code 172.25.0.30:5555}
     */
    public String rpaDialAddress(CloudAdbTunnel tunnel) {
        if (StrUtil.isNotBlank(taskExecuteIp)) {
            return taskExecuteIp + ":" + tunnel.getLocalPort();
        }
        return advertisedAddress(tunnel);
    }

    /**
     * 对外公布、并且真的能拨号的服务器地址。
     * <p>
     * {@code publish-host} 配成 {@code 0.0.0.0}（监听所有网卡）时，
     * 0.0.0.0 本身不是能拨号的地址，这里换成探测到的本机 IP，
     * 让设备行里的 {@code conn_ip}、下发给 RPA 的地址都是能直接连的。
     *
     * @return 服务器地址
     */
    private String dialablePublishHost() {
        String host = resolvePublishHost();
        if (StrUtil.isNotBlank(host) && !wildcardHost(host)) {
            return host;
        }
        String detected = detectedPublishHost;
        if (detected == null) {
            detected = detectLocalAddress();
            detectedPublishHost = detected;
            log.info("云机 ADB 对外公布的是通配地址[{}]，实际公布的地址改用探测到的本机 IP：[{}]", host, detected);
        }
        return detected;
    }

    /**
     * 判断是不是「监听所有网卡」的通配地址。
     *
     * @param host 地址
     * @return true 表示是通配地址
     */
    private boolean wildcardHost(String host) {
        return "0.0.0.0".equals(host) || "::".equals(host) || "0:0:0:0:0:0:0:0".equals(host);
    }

    /**
     * 判断是不是回环地址（不做 DNS 解析，避免启动自检时被网络卡住）。
     *
     * @param host 地址
     * @return true 表示只在本机回环上可达
     */
    private boolean loopbackHost(String host) {
        if (StrUtil.isBlank(host)) {
            return false;
        }
        String value = host.trim();
        return "localhost".equalsIgnoreCase(value) || value.startsWith("127.")
                || "::1".equals(value) || "0:0:0:0:0:0:0:1".equals(value);
    }

    /**
     * 启动自检：对外公布 / 下发给 RPA 的地址，必须真的落在本进程能监听的网卡上。
     * <p>
     * 隧道只能监听在当前进程的网络命名空间里。下面两种配置在进程里看一切正常
     * （本地端口在、日志报「就绪 / 校验通过」），但外面一定连不上：
     * <ul>
     *     <li>{@code bind-address} 是回环，而公布出去的是非回环地址 —— 端口只绑了 127.0.0.1，
     *     外部连 <b>Connection refused</b>；</li>
     *     <li>公布出去的地址不在本进程网卡上 —— 典型是桥接网络容器里把
     *     {@code publish-host} 配成了宿主机 IP：容器绑不了这个地址，端口只在容器
     *     netns 里，宿主机和 RPA 都连不到（宿主机上 {@code ss -lntp} 看不到这个端口）。</li>
     * </ul>
     * 这两种情况在这里显式报错，省得再去翻日志猜「通道明明建好了为什么 RPA 连不上」。
     *
     * @param advertisedHost 对外公布的地址
     */
    private void logPublishPlanProblems(String advertisedHost) {
        boolean bindLoopback = loopbackHost(bindAddress);
        boolean advertisedLoopback = loopbackHost(advertisedHost);
        if (bindLoopback && !advertisedLoopback) {
            log.error("云机 ADB 配置不一致：监听地址[{}]只覆盖回环，对外公布的却是[{}]，"
                            + "外部（宿主机 / RPA）连这个端口一定会被拒。"
                            + "把 CALLFANS_CLOUD_ADB_BIND_ADDRESS 改成 0.0.0.0 或与公布地址一致",
                    bindAddress, advertisedHost);
            return;
        }
        if (!advertisedLoopback && !wildcardHost(advertisedHost) && !canBindLocal(advertisedHost)) {
            log.error("云机 ADB 对外公布地址[{}]不在当前进程的网卡上：隧道只能监听在本进程的网络命名空间里，"
                            + "宿主机和 RPA 都连不到这个端口（在宿主机上 ss -lntp 看不到 {}~{}）。"
                            + "容器部署请用 network_mode: host；桥接网络必须把端口区间发布到宿主机，"
                            + "并把 CALLFANS_CLOUD_ADB_PUBLISH_HOST 设成宿主机的地址",
                    advertisedHost, localPort, localPort + Math.max(1, publishPortCount) - 1);
            return;
        }
        if (StrUtil.isNotBlank(taskExecuteIp) && !loopbackHost(taskExecuteIp) && !canBindLocal(taskExecuteIp)) {
            log.warn("云机 ADB 下发给 RPA 的执行机 IP[{}] 不在本进程网卡上：隧道大概率建在别的机器 / 别的网络命名空间里，"
                            + "请确认那台机器上确实监听着隧道端口，否则 RPA 会一直 Connection refused",
                    taskExecuteIp);
        }
    }

    /**
     * 对外公布的服务器地址。
     * <p>
     * 配成 {@code auto} 时自动探测本机对外的 IP：容器里探测到的是容器 IP
     * （宿主机通过 docker 网桥能直接连），裸机上探测到的是主机 IP。
     * 探测不出来就退回 {@code 127.0.0.1}。
     *
     * @return 服务器地址
     */
    private String resolvePublishHost() {
        String configured = publishHost == null ? "" : publishHost.trim();
        if (!configured.isEmpty() && !"auto".equalsIgnoreCase(configured)) {
            return configured;
        }
        String detected = detectedPublishHost;
        if (detected == null) {
            detected = detectLocalAddress();
            detectedPublishHost = detected;
            log.info("云机 ADB 对外地址使用自动探测的本机 IP：[{}]", detected);
        }
        return detected;
    }

    /**
     * 对外地址是不是「自动探测」出来的。
     * <p>
     * 没配、配成 {@code auto}、或者配成通配地址 {@code 0.0.0.0} 都算
     * （通配地址本身不能拨号，实际公布的是探测到的本机 IP）。
     * 自动探测在容器里探到的是容器 IP，容器一重建就变，宿主机上还要用这个地址才能连，
     * 这种情况下启动时会给出告警，提示改成固定 IP。
     *
     * @return true 表示是自动探测
     */
    private boolean autoPublishHost() {
        String configured = publishHost == null ? "" : publishHost.trim();
        return configured.isEmpty() || "auto".equalsIgnoreCase(configured) || wildcardHost(configured);
    }

    /**
     * 探测本机对外的 IPv4 地址。
     * <p>
     * 优先用 UDP socket「连接」一个外部地址再读本地地址 —— UDP 的 connect 不会真的发包，
     * 但内核会按路由表选出源地址，这个地址就是外面能连到本机的地址
     * （容器里就是容器的网卡 IP，宿主机通过网桥能直接连）。
     * <p>
     * 探测不到时依次退回「主机名解析」和「网卡枚举」。
     *
     * @return 本机对外地址，探测不到返回 {@code 127.0.0.1}
     */
    private String detectLocalAddress() {
        try (java.net.DatagramSocket socket = new java.net.DatagramSocket()) {
            socket.connect(new InetSocketAddress("8.8.8.8", 80));
            String address = socket.getLocalAddress().getHostAddress();
            if (usableAddress(address)) {
                return address;
            }
        } catch (IOException e) {
            log.debug("用 UDP 探测本机对外地址失败：{}", e.getMessage());
        }
        try {
            String address = java.net.InetAddress.getLocalHost().getHostAddress();
            if (usableAddress(address)) {
                return address;
            }
        } catch (Exception e) {
            log.debug("读取本机主机名对应地址失败：{}", e.getMessage());
        }
        try {
            for (java.net.NetworkInterface nic : java.util.Collections.list(
                    java.net.NetworkInterface.getNetworkInterfaces())) {
                if (nic.isLoopback() || !nic.isUp()) {
                    continue;
                }
                for (java.net.InetAddress address : java.util.Collections.list(nic.getInetAddresses())) {
                    if (address instanceof java.net.Inet4Address
                            && !address.isLoopbackAddress() && !address.isLinkLocalAddress()) {
                        return address.getHostAddress();
                    }
                }
            }
        } catch (Exception e) {
            log.debug("枚举网卡地址失败：{}", e.getMessage());
        }
        return "127.0.0.1";
    }

    /**
     * 探测出来的地址能不能用。
     * <p>
     * 回环地址、0.0.0.0 和 169.254 段（链路本地）都不算「外面能连到的地址」。
     *
     * @param address 地址
     * @return 可用返回 true
     */
    private static boolean usableAddress(String address) {
        if (StrUtil.isBlank(address) || "0.0.0.0".equals(address) || "127.0.0.1".equals(address)) {
            return false;
        }
        return !address.startsWith("127.") && !address.startsWith("169.254.");
    }

    /**
     * 批量把云机的平台内网 IP 挂到本机回环网卡上。
     * <p>
     * 一次处理所有云机的地址，好处是 macOS 上只需要弹一次系统的管理员授权对话框，
     * 而不是每台云机弹一次。
     * <p>
     * 挂上之后隧道直接监听平台 IP，本机 adb 里的设备名就是「平台 IP:5555」。
     *
     * @param deviceIps 云机容器 IP 集合
     */
    public void ensureLocalAddresses(Collection<String> deviceIps) {
        if (publishMode()) {
            // 对外发布方案不需要把平台 IP 挂到回环网卡上
            return;
        }
        if (CollUtil.isEmpty(deviceIps)) {
            return;
        }
        List<String> pending = new ArrayList<>();
        for (String ip : deviceIps) {
            if (StrUtil.isBlank(ip) || canBindLocal(ip) || pending.contains(ip)) {
                continue;
            }
            pending.add(ip);
        }
        if (pending.isEmpty()) {
            log.info("云机平台地址已全部可在机绑定，ADB 隧道将直接监听平台 IP");
            return;
        }
        if (!autoAlias) {
            log.warn("云机平台地址[{}]当前不可绑定，且已关闭自动挂载（callfans.cloud.adb.auto-alias=false），"
                            + "ADB 隧道退回 127.0.0.1 并递增端口", String.join(",", pending));
            return;
        }
        // Linux 容器：ip 命令带 setcap(cap_net_admin)，配合 NET_ADMIN 可以直接挂地址
        for (String ip : pending) {
            try {
                execCommand(List.of("ip", "addr", "add", ip + "/32", "dev", "lo"), aliasTimeoutMs);
            } catch (Exception e) {
                log.debug("用 ip 命令挂载云机地址[{}]失败：{}", ip, e.getMessage());
            }
        }
        List<String> rest = pending.stream().filter(ip -> !canBindLocal(ip)).toList();
        if (rest.isEmpty()) {
            log.info("云机平台地址[{}]已挂到本机回环网卡，ADB 隧道直接监听平台 IP", String.join(",", pending));
            return;
        }
        // macOS：往回环网卡加地址必须 root，服务进程自己是普通用户，
        // 调系统的授权对话框申请一次管理员权限（弹窗输密码，不用手敲命令）
        requestAdminAlias(rest);
        List<String> failed = rest.stream().filter(ip -> !canBindLocal(ip)).toList();
        if (failed.isEmpty()) {
            log.info("云机平台地址[{}]已挂到本机回环网卡，本机可直接用平台 IP:{} 访问这些云机",
                    String.join(",", rest), localPort);
        } else {
            log.warn("云机平台地址[{}]仍无法在本机绑定，ADB 隧道退回 127.0.0.1 并递增端口。"
                            + "如需在本机直接用「平台IP:{}」访问，可手动执行一次："
                            + "sudo ifconfig lo0 alias <平台IP> 255.255.255.255",
                    String.join(",", failed), localPort);
        }
    }

    /**
     * 通过 macOS 的系统授权对话框申请管理员权限，把地址挂到回环网卡上。
     * <p>
     * 用 {@code osascript do shell script ... with administrator privileges} 弹系统的
     * 授权窗口（输入管理员密码即可），执行完地址就挂上了。
     *
     * @param ips 需要挂载的地址
     */
    private void requestAdminAlias(List<String> ips) {
        if (aliasAdminTimeoutMs <= 0) {
            return;
        }
        // 必须显式给 255.255.255.255，否则 lo0 会沿用自己的 255.0.0.0 掩码，
        // 把整个 10.0.0.0/8 都抢到本机，别的 10.x 内网服务就都连不上了。
        StringBuilder script = new StringBuilder();
        for (String ip : ips) {
            script.append("/sbin/ifconfig lo0 alias ").append(ip).append(" 255.255.255.255; ");
        }
        script.append("exit 0");
        try {
            execCommand(List.of("osascript", "-e",
                    "do shell script \"" + script + "\" with administrator privileges"), aliasAdminTimeoutMs);
        } catch (Exception e) {
            log.warn("申请管理员权限挂载云机地址[{}]失败：{}", String.join(",", ips), e.getMessage());
        }
    }

    /**
     * 判断已有隧道的监听地址是否该换成云机的平台 IP。
     * <p>
     * 平台 IP 是后来才挂到回环网卡上的（macOS 上要过一次管理员授权），挂上之后
     * 原来的回环地址就不该继续用了，隧道要重建一次。
     *
     * @param tunnel   已有隧道
     * @param deviceIp 云机容器 IP
     * @return true 表示需要换地址重建
     */
    private boolean addressChanged(CloudAdbTunnel tunnel, String deviceIp) {
        if (publishMode()) {
            // 对外发布方案的监听地址跟平台 IP 无关，永远不变
            return false;
        }
        if (StrUtil.isBlank(deviceIp) || "loopback".equalsIgnoreCase(localAddressMode)) {
            return false;
        }
        if (!canBindLocal(deviceIp)) {
            // 平台 IP 还挂不上，保持原地址，等挂上了再换
            return false;
        }
        return !deviceIp.equals(tunnel.getLocalHost());
    }

    /**
     * 让云机的平台内网 IP 在本机变成可绑定的地址。
     * <p>
     * 云机容器 IP（10.128.x.x）在平台内网，外面没有路由，直连必然超时。把它以 /32 挂到
     * 回环网卡上之后，本机就有了这个地址，隧道绑上去，adb 直接用「平台 IP:5555」连，
     * 绕开了平台的公网限制。
     *
     * @param deviceIp 云机容器 IP
     * @return true 表示本机已经可以绑定这个地址
     */
    private boolean ensureLocalAddress(String deviceIp) {
        if (canBindLocal(deviceIp)) {
            return true;
        }
        // Linux 容器：ip 命令带 setcap(cap_net_admin)，配合 NET_ADMIN 可以挂地址
        try {
            execCommand(List.of("ip", "addr", "add", deviceIp + "/32", "dev", "lo"), aliasTimeoutMs);
        } catch (Exception e) {
            log.debug("用 ip 命令挂载云机地址[{}]失败：{}", deviceIp, e.getMessage());
        }
        if (!canBindLocal(deviceIp)) {
            // macOS/BSD：ifconfig lo0 alias 需要 root。
            // 必须显式给 255.255.255.255，否则 lo0 会用回环网卡自己的 255.0.0.0 掩码，
            // 把整个 10.0.0.0/8 都抢到本机，别的 10.x 内网服务就都连不上了。
            try {
                execCommand(List.of("ifconfig", "lo0", "alias", deviceIp, "255.255.255.255"), aliasTimeoutMs);
            } catch (Exception e) {
                log.debug("用 ifconfig 命令挂载云机地址[{}]失败：{}", deviceIp, e.getMessage());
            }
        }
        if (!canBindLocal(deviceIp)) {
            log.warn("把云机地址[{}]挂到本机回环网卡失败，本机无法直接用该地址访问云机，"
                            + "ADB 隧道退回 127.0.0.1 并递增端口。"
                            + "如需在本机用「{}:{}」访问，可手动执行："
                            + "Linux: sudo ip addr add {} /32 dev lo（回车即可，注意 ip 与 /32 之间有空格）；"
                            + "macOS: sudo ifconfig lo0 alias {} 255.255.255.255。"
                            + "生产容器已配置 NET_ADMIN，会自动挂载，不会有这个问题",
                    deviceIp, deviceIp, localPort, deviceIp, deviceIp, deviceIp);
            return false;
        }
        log.info("云机地址[{}]已挂到本机回环网卡，本机可用 {}:{} 直接访问该云机",
                deviceIp, deviceIp, localPort);
        return true;
    }

    /**
     * 本机能不能绑定这个地址。
     *
     * @param ip 地址
     * @return true 表示可绑定
     */
    private boolean canBindLocal(String ip) {
        try (ServerSocket probe = new ServerSocket()) {
            probe.bind(new InetSocketAddress(ip, 0));
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * 分配一个本地监听地址。
     * <p>
     * Linux 的 127.0.0.0/8 整个网段都挂在回环网卡上，因此 127.0.0.2、127.0.0.3 … 都可以被绑定，
     * 每台云机占一个地址，端口仍然统一是 5555。
     * <p>
     * macOS/BSD 的 lo 只有 127.0.0.1，绑不了 127.0.0.2，这时退回 127.0.0.1 并让端口递增，
     * 保证多台云机仍然是互不冲突的 TCP 端点。
     *
     * @param index 该云机在本进程内的序号
     * @return 监听地址
     */
    private String[] allocateLocalAddress(int index) {
        if (!segmentAddressSupported) {
            return new String[]{"127.0.0.1", String.valueOf(localPort + index)};
        }
        int segment = index / LOOPBACK_SEGMENT_SIZE;
        int offset = index % LOOPBACK_SEGMENT_SIZE;
        String host = segment == 0
                ? "127.0.0." + (offset + LOOPBACK_START_INDEX)
                : "127." + segment + "." + (offset + 1);
        return new String[]{host, String.valueOf(localPort)};
    }

    /**
     * 应用关闭时断开全部隧道。
     */
    @Override
    public void destroy() {
        // 正常停机（发版 / 重启）时 SSH 一断，平台会把会话转成「等待重连」，
        // 而「等待重连」照样算在租户的 ADB 并发额度里（控制台写的「含待连接与等待重连」）。
        // 所以停机时先把转发关掉，再并发地把本实例持有的会话明确中断掉 ——
        // 只有明确中断才会结束授权、立刻把额度还回去。
        // 必须并发且不等终态：容器 stop 默认只给 10 秒，原来看一条等一条进终态（5 秒/条）
        // 会被 SIGKILL 打断，中断请求没发全，下一轮发版就撞「等待重连占额度 + 额度用完」。
        List<String> sessionIds = new ArrayList<>();
        for (CloudAdbTunnel tunnel : tunnels.values()) {
            try {
                tunnel.getLock().lock();
                try {
                    tunnel.setState(CloudAdbTunnel.State.CLOSED);
                    closeGateway(tunnel);
                } finally {
                    tunnel.getLock().unlock();
                }
                if (StrUtil.isNotBlank(tunnel.getSessionId())) {
                    sessionIds.add(tunnel.getSessionId());
                }
                releasePublishPort(tunnel.getPhoneCode());
            } catch (Exception e) {
                log.warn("停机时关闭云机[{}] ADB 隧道异常：{}", tunnel.getPhoneCode(), e.getMessage());
            }
        }
        interruptSessionsOnShutdown(sessionIds);
        tunnels.clear();
        // 把归属租约还回去：正常重启/升级时另一个实例可以马上接管，
        // 不用等租约自己过期（否则重启后有一段时间没有 ADB 通道）
        if (ownership != null) {
            ownership.releaseAll();
        }
    }

    /**
     * 停机时并发中断本实例持有的平台 ADB 会话。
     *
     * @param sessionIds 会话编号
     */
    private void interruptSessionsOnShutdown(List<String> sessionIds) {
        if (CollUtil.isEmpty(sessionIds)) {
            return;
        }
        ExecutorService executor = Executors.newFixedThreadPool(Math.min(sessionIds.size(), 8));
        CountDownLatch latch = new CountDownLatch(sessionIds.size());
        try {
            for (String sessionId : sessionIds) {
                executor.submit(() -> {
                    try {
                        cancelSession(sessionId);
                    } catch (Exception e) {
                        log.debug("停机时中断 ADB 会话[{}]失败：{}", sessionId, e.getMessage());
                    } finally {
                        latch.countDown();
                    }
                });
            }
            if (latch.await(shutdownInterruptTimeoutMs, TimeUnit.MILLISECONDS)) {
                log.info("停机时已中断本实例持有的 [{}] 条 ADB 会话，释放平台并发额度", sessionIds.size());
            } else {
                log.warn("停机时中断 ADB 会话超时（{}ms），未完成的会话可能仍占着平台并发额度",
                        shutdownInterruptTimeoutMs);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            executor.shutdownNow();
        }
    }

    /**
     * 失败落库去重用的记录：失败原因与发生时刻。
     *
     * @param message 失败原因
     * @param at      发生时刻（毫秒时间戳）
     */
    private record FailureStamp(String message, long at) {
    }
}

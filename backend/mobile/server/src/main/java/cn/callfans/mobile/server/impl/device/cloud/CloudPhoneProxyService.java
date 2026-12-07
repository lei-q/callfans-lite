package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudPhoneItemVO;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudPhoneQueryVO;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudProxyResultVO;
import cn.callfans.mobile.server.impl.device.mapper.MobileDeviceMapper;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiClient;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiService;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudApiResponse;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneAcceptedTask;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneEgressIpRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneProxyStartRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneProxyStopRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneRejectedTask;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneScriptRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneTaskData;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudProxyConfiguration;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudProxyRoutingPolicy;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudTaskInfoItem;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudTaskInfoRequest;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

/**
 * 云机代理启停服务。
 * <p>
 * 云机跑在云平台的容器里，设备表里的 {@code device_ip} 是平台内网地址，
 * 本地那套「SSH 登节点 + 操容器」的路子对云机不适用，代理统一走云 IaaS 开放平台：
 * <ul>
 *     <li>开启代理：{@code POST /open-api/phone/proxy/start}</li>
 *     <li>关闭代理：{@code POST /open-api/phone/proxy/stop}</li>
 * </ul>
 * 平台侧是异步任务，接口同步返回受理结果（{@code acceptedTasks} 已受理、
 * {@code rejectedTasks} 未受理及原因），任务类型码 {@code 32015=启动代理}、
 * {@code 32016=关闭代理}。
 *
 * <p><b>平台语义与实体盒子不一样</b>：
 * <ul>
 *     <li>开启代理会保存代理状态、停掉并重启容器、等初始化完成再校验透明代理规则与出口，
 *         所以<b>必然重启云机</b>，重启期间设备离线；</li>
 *     <li>关闭代理同样会停启容器，并按真实直连出口重置 GPS、时区、语言与 SIM；</li>
 *     <li>开启代理失败会<b>清除当前代理</b>，不会恢复此前的代理；关闭代理失败也不会重新启用旧代理。</li>
 * </ul>
 *
 * <p><b>开启代理最容易踩的坑：云机系统 DNS 解析失败</b>。
 * 平台开启代理默认是「全量代理」语义（{@code routingPolicy} 省略即全量走代理），
 * 云机里的 DNS 查询也会被透明代理接管后转给上游代理；而上游代理通常只跑 TCP
 * （不支持 UDP ASSOCIATE），或者上游在另一个网络里根本够不到云机自己的 DNS 服务器，
 * 于是平台重启前的「验证云机系统 DNS 解析」这一步就挂了，任务失败。
 * 这里的做法有三条：
 * <ol>
 *     <li><b>放行 DNS</b>：探测云机自己的 DNS 服务器，连同配置的静态名单一起写进
 *         {@code routingPolicy.bypassDestinations}，让 DNS 走直连、其余流量照旧走代理；</li>
 *     <li><b>等终态</b>：不把「平台受理」当成「配置成功」，一直等到平台任务的终态，
 *         把平台给的真实失败原因带回去；</li>
 *     <li><b>失败自愈</b>：平台失败后会在云机里留下透明代理规则与持久化的代理配置
 *         （平台自己的提示是「代理清理未完成，请检查配置及规则残留」），残留规则会让
 *         下一次开启代理在验证阶段就挂掉，所以这里自动关一次代理清残留，再重试一次。</li>
 * </ol>
 *
 * @author everyBody
 */
@Slf4j
@Service
public class CloudPhoneProxyService {

    /**
     * 平台协议：1 SOCKS5
     */
    public static final int PROTOCOL_SOCKS5 = 1;

    /**
     * 平台协议：2 HTTP CONNECT
     */
    public static final int PROTOCOL_HTTP = 2;

    /**
     * 平台单次请求最多受理的云机数量
     */
    private static final int MAX_PHONE_CODES_PER_REQUEST = 100;

    /**
     * 平台放行名单的地址数量上限
     */
    private static final int MAX_BYPASS_DESTINATIONS = 100;

    /**
     * 平台代理主机名的允许格式（与平台一致：IPv4 或 DNS 主机名，无 scheme、无路径）
     */
    private static final Pattern HOST_PATTERN =
            Pattern.compile("^[A-Za-z0-9](?:[A-Za-z0-9.-]*[A-Za-z0-9])?$");

    /**
     * IPv4 的格式（平台放行名单只接受单个 IPv4）
     */
    private static final Pattern IPV4_PATTERN = Pattern.compile(
            "^(?:(?:25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)\\.){3}(?:25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)$");

    /**
     * 平台代理主机名长度上限
     */
    private static final int MAX_HOST_LENGTH = 253;

    /**
     * 平台代理凭据长度上限
     */
    private static final int MAX_CREDENTIAL_LENGTH = 256;

    /**
     * 任务状态：执行成功
     */
    private static final int TASK_STATUS_SUCCESS = 6;

    /**
     * 任务终态：执行失败、执行前取消、执行超时
     */
    private static final List<Integer> TASK_FINAL_STATUS = List.of(-1, -2, -3);

    /**
     * 容器内实测代理：通
     */
    private static final String TCP_OK = "TCP_OK";

    /**
     * 容器内实测代理：不通
     */
    private static final String TCP_FAIL = "TCP_FAIL";

    /**
     * 容器内实测代理：测不了（容器里没有 nc / curl）
     */
    private static final String TCP_UNKNOWN = "TCP_UNKNOWN";

    /**
     * 读云机 DNS 服务器 + 实测代理连通性的脚本前缀。
     * <p>
     * 把 {@code /etc/resolv.conf}、{@code /etc/systemd/resolved.conf} 里出现的
     * IPv4 都捞出来：前者是系统解析器真正用的 nameserver，后者是
     * systemd-resolved 的上游（容器里 nameserver 常写成 127.0.0.53 这种桩地址，
     * 真正发包的地址在 resolved.conf 里）。
     */
    private static final String DNS_SERVER_SCRIPT =
            "{ cat /etc/resolv.conf 2>/dev/null; cat /etc/systemd/resolved.conf 2>/dev/null; "
                    + "cat /etc/resolv.conf.conf 2>/dev/null; } "
                    + "| grep -o '[0-9][0-9]*\\.[0-9][0-9]*\\.[0-9][0-9]*\\.[0-9][0-9]*' | sort -u";

    /**
     * DNS 服务器探测结果的缓存时长（毫秒），默认 6 小时
     */
    private static final long DNS_CACHE_TTL_MS = 6 * 60 * 60 * 1000L;

    @Resource
    private CloudOpenApiClient cloudClient;

    @Resource
    private CloudOpenApiService cloudApiService;

    @Resource
    private CloudPlatformErrorTranslator errorTranslator;

    @Resource
    private MobileDeviceMapper mobileDeviceMapper;

    @Resource
    private CloudPhoneQueryService phoneQueryService;

    /**
     * 开启代理时是否按代理出口 IP 同步设备地域信息（定位、时区、语言、SIM）。
     * <p>
     * 平台的启动代理接口要求这个值为 {@code true}，不是可选开关：按代理出口 IP
     * 重设地域信息是平台侧代理生效的前提，所以固定传 true，不再做成配置项。
     * <p>
     * 注意：打开后平台会用代理出口 IP 重设定位、时区、语言与 SIM，
     * 与我们自己的「设置云机位置」能力会互相覆盖。
     */
    private static final boolean FOLLOW_PROXY_IP = true;

    /**
     * 是否把云机自己的 DNS 服务器放行直连。
     * <p>
     * 平台开启代理默认是「全量代理」，云机里的 DNS 查询也会被透明代理接管；
     * 上游代理通常只跑 TCP，云机就解析不了域名，平台重启前的
     * 「验证云机系统 DNS 解析」这一步会失败。放行 DNS 服务器可以让 DNS 走直连。
     */
    @Value("${callfans.cloud.proxy.bypass-dns:true}")
    private boolean bypassDns;

    /**
     * 额外放行直连的目标 IPv4（除了自动探测到的 DNS 服务器之外）。
     * <p>
     * 逗号分隔，例如 {@code 8.8.8.8,1.1.1.1}。
     */
    @Value("${callfans.cloud.proxy.bypass-destinations:}")
    private String bypassDestinations;

    /**
     * 重试时额外放行的公共 DNS（第一次失败后的升级重试用）。
     * <p>
     * 逗号分隔，默认带上几个常用公共 DNS。
     */
    @Value("${callfans.cloud.proxy.retry-bypass-destinations:8.8.8.8,1.1.1.1,223.5.5.5,114.114.114.114}")
    private String retryBypassDestinations;

    /**
     * 同步等平台代理任务终态的最长时长（毫秒）。
     * <p>
     * <b>这个值要小。</b>平台开启代理会重启云机，任务实测要跑三分半，
     * 同步等几乎必然等不到 —— 等 90 秒只是白等，还会把调用方的 HTTP 接口拖到超时
     * （上游调我们的开启代理接口，Forest 读超时 30 秒）。
     * <p>
     * 所以同步只等一个很短的窗口：能在窗口内拿到终态的（参数不合法、预探测失败这类
     * 快速失败）直接把原因带回去；拿不到的按「已受理」返回，真实结果由后台跟踪
     * （{@code watchAsync}）继续确认，失败会自动清理残留并重试。
     */
    @Value("${callfans.cloud.proxy.task-wait-ms:2000}")
    private long taskWaitMs;

    /**
     * 同步等 DNS 探测任务终态的最长时长（毫秒）。
     * <p>
     * 探测只是为了拿云机自己的 DNS 服务器（放进代理放行名单），拿不到只是
     * 「本次不自动放行 DNS」，不阻断下发，所以同样不该长时间占着请求线程。
     * 探测结果按云机缓存 6 小时，正常情况下很少会走到这里。
     */
    @Value("${callfans.cloud.proxy.probe-wait-ms:3000}")
    private long probeWaitMs;

    /**
     * 一次调用的同步等待总预算（毫秒）。
     * <p>
     * 探测 + 每一批开启代理任务都各等一小段，分批时累加起来还是可能把接口拖死，
     * 所以再压一个总闸：整个调用（探测 + 所有批次）同步等待的时长加起来不超过这个值，
     * 超了就全部按「已受理」返回，真实结果交给后台跟踪。
     */
    @Value("${callfans.cloud.proxy.sync-wait-budget-ms:4000}")
    private long syncWaitBudgetMs;

    /**
     * 后台跟踪平台任务终态的最长时长（毫秒）。
     * <p>
     * 平台开启代理的任务实测要跑三分半（要重启容器），同步等待等不到，
     * 后台这里给足时间，等到了才能发现失败并自愈。
     */
    @Value("${callfans.cloud.proxy.task-watch-ms:600000}")
    private long taskWatchMs;

    /**
     * 轮询任务状态的间隔（毫秒）
     */
    @Value("${callfans.cloud.proxy.poll-interval-ms:3000}")
    private long pollIntervalMs;

    /**
     * 同步等待窗口内的轮询间隔（毫秒）。
     * <p>
     * 后台跟踪任务（要跑几分钟）用上面的 {@code poll-interval-ms}（3 秒）；但同步窗口只有两三秒，
     * 用 3 秒的间隔会让一个 1 秒就完成的探测任务也白等满 3 秒，所以同步窗口单独用短间隔。
     */
    @Value("${callfans.cloud.proxy.sync-poll-interval-ms:500}")
    private long syncPollIntervalMs;

    /**
     * 探测云机 DNS 服务器的最长时长（毫秒）
     */
    @Value("${callfans.cloud.proxy.dns-probe-timeout-ms:30000}")
    private int dnsProbeTimeoutMs;

    /**
     * 平台任务失败后是否自动清理残留并重试。
     * <p>
     * 默认开启：平台失败会留下透明代理规则与持久化的代理配置，残留规则会让下一次
     * 开启代理在验证阶段就挂掉。关掉这个开关就只上报失败，不做后台重试。
     */
    @Value("${callfans.cloud.proxy.self-heal:true}")
    private boolean selfHeal;

    /**
     * 后台跟踪任务用的线程池：等任务终态、失败后清理残留并重试。
     */
    private final ExecutorService taskExecutor = Executors.newFixedThreadPool(4, r -> {
        Thread thread = new Thread(r, "cloud-proxy-task");
        thread.setDaemon(true);
        return thread;
    });

    /**
     * 云机 DNS 服务器的探测缓存：云机编号 → 结果
     */
    private final Map<String, DnsServers> dnsCache = new ConcurrentHashMap<>();

    /**
     * 给云机开启代理。
     *
     * @param deviceIds 我们平台的设备编号集合
     * @param protocol  代理协议，取值 SOCKS5 / HTTP / HTTPS（大小写不敏感）
     * @param host      代理主机，IPv4 或 DNS 主机名，不能带 scheme 与路径
     * @param port      代理端口
     * @param username  代理用户名，可为空；与密码同有同无
     * @param password  代理密码，可为空；与用户名同有同无
     * @return 每台云机的结果（成功与否以平台任务的终态为准）
     */
    public List<CloudProxyResultVO> startProxy(List<String> deviceIds, String protocol, String host,
                                               Integer port, String username, String password) {
        int platformProtocol = toPlatformProtocol(protocol);
        validateHost(host);
        validatePort(port);
        validateCredential(username, password);
        rejectPrivateHost(host);
        Map<String, String> phoneCodeByDeviceId =
                CloudPhoneCodeResolver.resolve(mobileDeviceMapper, deviceIds, "配置代理");
        // 整个调用的同步等待预算：探测 + 各批次的等待都从这里扣，
        // 保证接口不会被第三方平台的任务拖到超时
        long deadline = System.currentTimeMillis() + syncWaitBudgetMs;
        // 探一次云机：拿 DNS 服务器（放行名单用）+ 实测代理能不能连上（失败时给排查用）
        ProbeResult probe = probeCloudNetwork(phoneCodeByDeviceId.values(), platformProtocol, host, port, deadline);
        // 放行名单：云机自己的 DNS 服务器 + 配置里额外指定的地址
        List<String> bypass = resolveBypassDestinations(probe.dnsServers());
        List<CloudProxyResultVO> results = new ArrayList<>();
        for (List<Map.Entry<String, String>> batch : partition(phoneCodeByDeviceId)) {
            results.addAll(startBatch(batch, platformProtocol, host, port, username, password, bypass, probe, deadline));
        }
        return results;
    }

    /**
     * 关闭云机代理。
     *
     * @param deviceIds 我们平台的设备编号集合
     * @return 每台云机的结果（成功与否以平台任务的终态为准）
     */
    public List<CloudProxyResultVO> stopProxy(List<String> deviceIds) {
        Map<String, String> phoneCodeByDeviceId =
                CloudPhoneCodeResolver.resolve(mobileDeviceMapper, deviceIds, "关闭代理");
        long deadline = System.currentTimeMillis() + syncWaitBudgetMs;
        List<CloudProxyResultVO> results = new ArrayList<>();
        for (List<Map.Entry<String, String>> batch : partition(phoneCodeByDeviceId)) {
            results.addAll(stopBatch(batch, deadline));
        }
        return results;
    }

    /**
     * 提交一批云机的开启代理任务，并等任务终态。
     *
     * @param batch     本批的「设备编号 → 云机编号」
     * @param protocol  平台协议编码
     * @param host      代理主机
     * @param port      代理端口
     * @param username  代理用户名
     * @param password  代理密码
     * @param bypass    放行直连的目标 IPv4 名单
     * @return 每台云机的结果
     */
    private List<CloudProxyResultVO> startBatch(List<Map.Entry<String, String>> batch, int protocol,
                                                String host, Integer port, String username,
                                                String password, List<String> bypass, ProbeResult probe,
                                                long deadline) {
        List<String> phoneCodes = phoneCodes(batch);
        CloudPhoneTaskData taskData;
        try {
            taskData = submitStart(phoneCodes, protocol, host, port, username, password, bypass);
        } catch (BusinessException e) {
            log.error("云机 {} 提交开启代理任务失败：{}", phoneCodes, e.getMessage());
            return failedResults(batch, e.getMessage());
        }
        if (taskData == null) {
            return failedResults(batch, "云平台没有返回受理结果");
        }

        Map<String, CloudPhoneAcceptedTask> acceptedByPhoneCode = acceptedTasks(taskData);
        Map<String, CloudPhoneRejectedTask> rejectedByPhoneCode = rejectedTasks(taskData);
        Map<String, String> taskIdByPhoneCode = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : batch) {
            CloudPhoneAcceptedTask accepted = acceptedByPhoneCode.get(entry.getValue());
            if (accepted != null) {
                taskIdByPhoneCode.put(entry.getValue(), accepted.getTaskId());
            }
        }
        // 等所有任务终态（各云机的任务是并行跑的，一起轮询）
        // 只在同步预算内等：等不到就按「已受理」返回，后台继续跟踪
        Map<String, TaskState> states = awaitTasks(taskIdByPhoneCode, remainingWait(deadline, taskWaitMs), syncPollIntervalMs);

        List<CloudProxyResultVO> results = new ArrayList<>();
        List<String> failedPhoneCodes = new ArrayList<>();
        for (Map.Entry<String, String> entry : batch) {
            String deviceId = entry.getKey();
            String phoneCode = entry.getValue();
            CloudPhoneRejectedTask rejected = rejectedByPhoneCode.get(phoneCode);
            if (rejected != null) {
                results.add(CloudProxyResultVO.builder()
                        .deviceId(deviceId)
                        .phoneCode(phoneCode)
                        .accepted(Boolean.FALSE)
                        .reasonCode(rejected.getReasonCode())
                        .message(rejected.getReasonMessage())
                        .success(Boolean.FALSE)
                        .remark("平台未受理：" + StrUtil.blankToDefault(rejected.getReasonMessage(), "未知原因"))
                        .build());
                continue;
            }
            CloudPhoneAcceptedTask accepted = acceptedByPhoneCode.get(phoneCode);
            if (accepted == null) {
                results.add(CloudProxyResultVO.builder()
                        .deviceId(deviceId)
                        .phoneCode(phoneCode)
                        .accepted(Boolean.FALSE)
                        .success(Boolean.FALSE)
                        .remark("平台没有返回受理结果")
                        .build());
                continue;
            }
            TaskState state = states.get(phoneCode);
            if (state == null) {
                // 没等到终态：按已受理处理，后台继续跟踪，失败会自动清理重试
                results.add(CloudProxyResultVO.builder()
                        .deviceId(deviceId)
                        .phoneCode(phoneCode)
                        .taskId(accepted.getTaskId())
                        .status(accepted.getStatus())
                        .accepted(Boolean.TRUE)
                        .success(Boolean.TRUE)
                        .remark("平台已受理，代理任务编号：" + accepted.getTaskId()
                                + "（平台正在重启云机，稍后自动确认结果）")
                        .build());
                watchAsync(accepted.getTaskId(), phoneCode, protocol, host, port, username, password, bypass);
                continue;
            }
            if (state.success()) {
                results.add(CloudProxyResultVO.builder()
                        .deviceId(deviceId)
                        .phoneCode(phoneCode)
                        .taskId(accepted.getTaskId())
                        .status(state.status())
                        .accepted(Boolean.TRUE)
                        .success(Boolean.TRUE)
                        .remark("代理已开启（平台任务编号：" + accepted.getTaskId() + "）")
                        .build());
                continue;
            }
            // 平台任务失败：把平台给的原因带回去
            // 预探测 / 连不上代理这类失败，重试必然同样失败，而「关闭代理清残留」会让平台
            // 停启容器并按直连出口重置定位、时区、语言与 SIM，代价大且没有意义；
            // 只有平台自己说「清理未完成」（确实留下了残留规则）时才值得清理重试。
            boolean needHeal = state.cleanupFailed()
                    || (!isPreflightFailure(state) && !isConnectivityFailure(state));
            if (needHeal) {
                failedPhoneCodes.add(phoneCode);
            }
            results.add(CloudProxyResultVO.builder()
                    .deviceId(deviceId)
                    .phoneCode(phoneCode)
                    .taskId(accepted.getTaskId())
                    .status(state.status())
                    .accepted(Boolean.TRUE)
                    .message(state.message())
                    .success(Boolean.FALSE)
                    .remark("平台开启代理失败：" + describeFailure(state, phoneCode, probe)
                            + (needHeal ? "（已自动清理残留并重试）"
                            : "（未自动重试：代理在预探测阶段就连不上，重试同样会失败）"))
                    .build());
        }
        if (CollUtil.isNotEmpty(failedPhoneCodes)) {
            healAsync(failedPhoneCodes, protocol, host, port, username, password, bypass);
        }
        return results;
    }

    /**
     * 提交一批云机的关闭代理任务，并等任务终态。
     *
     * @param batch 本批的「设备编号 → 云机编号」
     * @return 每台云机的结果
     */
    private List<CloudProxyResultVO> stopBatch(List<Map.Entry<String, String>> batch, long deadline) {
        List<String> phoneCodes = phoneCodes(batch);
        CloudPhoneTaskData taskData;
        try {
            taskData = submitStop(phoneCodes);
        } catch (BusinessException e) {
            log.error("云机 {} 提交关闭代理任务失败：{}", phoneCodes, e.getMessage());
            return failedResults(batch, e.getMessage());
        }
        if (taskData == null) {
            return failedResults(batch, "云平台没有返回受理结果");
        }
        Map<String, CloudPhoneAcceptedTask> acceptedByPhoneCode = acceptedTasks(taskData);
        Map<String, CloudPhoneRejectedTask> rejectedByPhoneCode = rejectedTasks(taskData);
        Map<String, String> taskIdByPhoneCode = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : batch) {
            CloudPhoneAcceptedTask accepted = acceptedByPhoneCode.get(entry.getValue());
            if (accepted != null) {
                taskIdByPhoneCode.put(entry.getValue(), accepted.getTaskId());
            }
        }
        Map<String, TaskState> states = awaitTasks(taskIdByPhoneCode, remainingWait(deadline, taskWaitMs), syncPollIntervalMs);

        List<CloudProxyResultVO> results = new ArrayList<>();
        for (Map.Entry<String, String> entry : batch) {
            String deviceId = entry.getKey();
            String phoneCode = entry.getValue();
            CloudPhoneRejectedTask rejected = rejectedByPhoneCode.get(phoneCode);
            if (rejected != null) {
                results.add(CloudProxyResultVO.builder()
                        .deviceId(deviceId)
                        .phoneCode(phoneCode)
                        .accepted(Boolean.FALSE)
                        .reasonCode(rejected.getReasonCode())
                        .message(rejected.getReasonMessage())
                        .success(Boolean.FALSE)
                        .remark("平台未受理：" + StrUtil.blankToDefault(rejected.getReasonMessage(), "未知原因"))
                        .build());
                continue;
            }
            CloudPhoneAcceptedTask accepted = acceptedByPhoneCode.get(phoneCode);
            if (accepted == null) {
                results.add(CloudProxyResultVO.builder()
                        .deviceId(deviceId)
                        .phoneCode(phoneCode)
                        .accepted(Boolean.FALSE)
                        .success(Boolean.FALSE)
                        .remark("平台没有返回受理结果")
                        .build());
                continue;
            }
            TaskState state = states.get(phoneCode);
            if (state == null) {
                results.add(CloudProxyResultVO.builder()
                        .deviceId(deviceId)
                        .phoneCode(phoneCode)
                        .taskId(accepted.getTaskId())
                        .status(accepted.getStatus())
                        .accepted(Boolean.TRUE)
                        .success(Boolean.TRUE)
                        .remark("平台已受理，关闭代理任务编号：" + accepted.getTaskId())
                        .build());
                // 同步没等到终态，后台继续确认，别让关闭代理的结果没人管
                watchStopAsync(accepted.getTaskId(), phoneCode);
                continue;
            }
            results.add(CloudProxyResultVO.builder()
                    .deviceId(deviceId)
                    .phoneCode(phoneCode)
                    .taskId(accepted.getTaskId())
                    .status(state.status())
                    .accepted(Boolean.TRUE)
                    .success(state.success())
                    .message(state.message())
                    .remark(state.success()
                            ? "代理已关闭（平台任务编号：" + accepted.getTaskId() + "）"
                            : "平台关闭代理失败：" + StrUtil.blankToDefault(state.message(), "未知原因"))
                    .build());
        }
        return results;
    }

    /**
     * 提交启动代理任务。
     *
     * @param phoneCodes 本批云机编号
     * @param protocol   平台协议编码
     * @param host       代理主机
     * @param port       代理端口
     * @param username   代理用户名
     * @param password   代理密码
     * @param bypass     放行直连的目标 IPv4 名单
     * @return 平台受理结果
     */
    private CloudPhoneTaskData submitStart(List<String> phoneCodes, int protocol, String host,
                                           Integer port, String username, String password,
                                           List<String> bypass) {
        CloudProxyConfiguration proxy = new CloudProxyConfiguration();
        proxy.setProtocol(protocol);
        proxy.setHost(host);
        proxy.setPort(port);
        // 平台的用户名与密码必须同有同无，都为空时一个都不传
        if (StrUtil.isNotBlank(username) && StrUtil.isNotBlank(password)) {
            proxy.setUsername(username);
            proxy.setPassword(password);
        }
        try {
            CloudApiResponse<CloudPhoneTaskData> response = cloudClient.startPhoneProxy(
                    CloudPhoneProxyStartRequest.builder()
                            .phoneCodes(phoneCodes)
                            .proxy(proxy)
                            .followProxyIp(FOLLOW_PROXY_IP)
                            .routingPolicy(buildRoutingPolicy(bypass))
                            .build());
            return cloudApiService.unwrap(response);
        } catch (BusinessException e) {
            throw errorTranslator.translate(e);
        }
    }

    /**
     * 提交关闭代理任务。
     *
     * @param phoneCodes 本批云机编号
     * @return 平台受理结果
     */
    private CloudPhoneTaskData submitStop(List<String> phoneCodes) {
        try {
            CloudApiResponse<CloudPhoneTaskData> response = cloudClient.stopPhoneProxy(
                    CloudPhoneProxyStopRequest.builder()
                            .phoneCodes(phoneCodes)
                            .build());
            return cloudApiService.unwrap(response);
        } catch (BusinessException e) {
            throw errorTranslator.translate(e);
        }
    }

    /**
     * 提交脚本任务（用来探测云机的 DNS 服务器）。
     *
     * @param phoneCodes 本批云机编号
     * @param script     脚本内容
     * @param timeoutMs  脚本执行时长上限（毫秒）
     * @return 平台受理结果
     */
    private CloudPhoneTaskData submitScript(List<String> phoneCodes, String script, int timeoutMs) {
        try {
            return cloudApiService.unwrap(cloudClient.executeScript(CloudPhoneScriptRequest.builder()
                    .phoneCodes(phoneCodes)
                    .script(script)
                    .timeoutMs(timeoutMs)
                    .build()));
        } catch (BusinessException e) {
            throw errorTranslator.translate(e);
        }
    }

    /**
     * 拼放行名单。名单为空时不下发 routingPolicy（平台语义是全量代理）。
     *
     * @param bypass 放行直连的目标 IPv4 名单
     * @return 路由策略
     */
    private CloudProxyRoutingPolicy buildRoutingPolicy(List<String> bypass) {
        if (CollUtil.isEmpty(bypass)) {
            return null;
        }
        CloudProxyRoutingPolicy policy = new CloudProxyRoutingPolicy();
        policy.setBypassDestinations(new ArrayList<>(bypass));
        return policy;
    }

    /**
     * 算放行名单：云机自己的 DNS 服务器 + 配置里额外指定的地址。
     *
     * @param phoneCodeByDeviceId 设备编号 → 云机编号
     * @return 放行直连的目标 IPv4 名单
     */
    private List<String> resolveBypassDestinations(List<String> dnsServers) {
        Set<String> bypass = new LinkedHashSet<>();
        for (String address : StrUtil.split(StrUtil.blankToDefault(bypassDestinations, ""), ',')) {
            String value = address.trim();
            if (IPV4_PATTERN.matcher(value).matches()) {
                bypass.add(value);
            }
        }
        if (bypassDns) {
            bypass.addAll(dnsServers);
        }
        return limitBypass(bypass);
    }

    /**
     * 放行名单按平台上限截断。
     *
     * @param addresses 地址集合
     * @return 截断后的地址列表
     */
    private List<String> limitBypass(Set<String> addresses) {
        List<String> result = new ArrayList<>();
        for (String address : addresses) {
            if (result.size() >= MAX_BYPASS_DESTINATIONS) {
                log.warn("放行名单超过平台上限 {} 条，后面的地址不再下发", MAX_BYPASS_DESTINATIONS);
                break;
            }
            result.add(address);
        }
        if (CollUtil.isNotEmpty(result)) {
            log.info("云机代理放行直连的地址：{}", result);
        }
        return result;
    }

    /**
     * 探测云机自己的 DNS 服务器（结果按云机编号缓存 6 小时）+ 实测代理连通性。
     * <p>
     * DNS 服务器一般是平台内网地址，透明代理接管 DNS 后会把它转给上游代理，
     * 上游够不到就解析失败；把这些地址放进放行名单，DNS 就能走直连。
     * <p>
     * 连通性实测只做诊断、不拦下下发：平台的预探测才是权威的，
     * 而脚本沙箱可能限制网络访问，误判会挡住本来能配上的代理。
     *
     * @param phoneCodes 云机编号
     * @param protocol   平台协议编码
     * @param host       代理主机
     * @param port       代理端口
     * @return 探测结果
     */
    private ProbeResult probeCloudNetwork(Collection<String> phoneCodes, int protocol, String host, int port,
                                          long deadline) {
        Set<String> servers = new LinkedHashSet<>();
        String tcpStatus = TCP_UNKNOWN;
        List<String> pendingPhoneCodes = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (String phoneCode : phoneCodes) {
            DnsServers cached = dnsCache.get(phoneCode);
            if (cached != null && now - cached.cachedAt() < DNS_CACHE_TTL_MS) {
                servers.addAll(cached.servers());
                continue;
            }
            pendingPhoneCodes.add(phoneCode);
        }
        if (pendingPhoneCodes.isEmpty()) {
            return new ProbeResult(new ArrayList<>(servers), tcpStatus);
        }
        try {
            CloudPhoneTaskData taskData = submitScript(pendingPhoneCodes, buildProbeScript(protocol, host, port), dnsProbeTimeoutMs);
            Map<String, String> taskIdByPhoneCode = new LinkedHashMap<>();
            for (CloudPhoneAcceptedTask accepted : acceptedTasks(taskData).values()) {
                taskIdByPhoneCode.put(accepted.getPhoneCode(), accepted.getTaskId());
            }
            Map<String, TaskState> states = awaitTasks(taskIdByPhoneCode, remainingWait(deadline, probeWaitMs), syncPollIntervalMs);
            for (Map.Entry<String, TaskState> entry : states.entrySet()) {
                String output = entry.getValue().output();
                if (StrUtil.isBlank(output)) {
                    continue;
                }
                List<String> found = parseDnsServers(output);
                if (CollUtil.isNotEmpty(found)) {
                    servers.addAll(found);
                    dnsCache.put(entry.getKey(), new DnsServers(found, now));
                }
                String status = parseTcpStatus(output);
                if (status != null) {
                    tcpStatus = status;
                }
            }
            if (servers.isEmpty()) {
                log.warn("没有探测到云机的 DNS 服务器，本次不自动放行 DNS；"
                        + "可以在 callfans.cloud.proxy.bypass-destinations 里配置");
            }
            log.info("云机容器内实测代理 {}:{} 的连通性：{}", host, port, tcpStatus);
        } catch (Exception e) {
            log.warn("探测云机的 DNS 服务器与代理连通性失败：{}", e.getMessage());
        }
        return new ProbeResult(new ArrayList<>(servers), tcpStatus);
    }

    /**
     * 拼探测脚本：先读 DNS 服务器，再实测代理端口能不能连上。
     * <p>
     * 判断的是**TCP 能不能建连**，与平台的预探测同一层级：平台的预探测报的
     * 「代理连接超时」就是 TCP 建连超时（来源 IP 不在白名单时，服务商会直接丢包，
     * 表现也是建连超时）。这里不能改成「按协议握手成功才算通」——代理是 HTTP 时，
     * SOCKS5 握手拿不到 {@code 05}，会被误判成连不通。
     * <p>
     * {@code nc} 的行为在各实现之间不统一：有的读到 stdin 的 EOF 就退出，有的会一直挂着，
     * 所以外面套一层 {@code timeout}（有的话），并且显式识别「参数不支持」这类
     * 命令用错的情况（判成测不了，而不是连不通）。
     *
     * @param protocol 平台协议编码（SOCKS5 / HTTP）
     * @param host     代理主机
     * @param port     代理端口
     * @return 脚本内容
     */
    private static String buildProbeScript(int protocol, String host, int port) {
        String scheme = protocol == PROTOCOL_HTTP ? "http" : "socks5";
        return DNS_SERVER_SCRIPT + "; "
                + "if command -v nc >/dev/null 2>&1; then "
                + "if command -v timeout >/dev/null 2>&1; then "
                + "E=$(timeout 6 nc -w 5 " + host + " " + port + " </dev/null 2>&1 >/dev/null); RC=$?; "
                + "else "
                + "E=$(printf '' | nc -w 5 " + host + " " + port + " 2>&1 >/dev/null); RC=$?; "
                + "fi; "
                + "case \"$E\" in "
                + "*invalid*option*|*unrecognized*option*|*illegal*option*) echo " + TCP_UNKNOWN + " ;; "
                + "*) if [ \"$RC\" = \"0\" ]; then echo " + TCP_OK + "; else echo " + TCP_FAIL + "; fi ;; "
                + "esac; "
                + "elif command -v curl >/dev/null 2>&1; then "
                + "curl -s -m 8 -x " + scheme + "://" + host + ":" + port
                + " -o /dev/null http://cp.cloudflare.com/generate_204; "
                + "case $? in 7|28) echo " + TCP_FAIL + " ;; *) echo " + TCP_OK + " ;; esac; "
                + "else echo " + TCP_UNKNOWN + "; fi";
    }

    /**
     * 从脚本输出里解析连通性结论。
     *
     * @param output 脚本输出
     * @return {@link #TCP_OK} / {@link #TCP_FAIL} / {@link #TCP_UNKNOWN}；取不到返回 null
     */
    private static String parseTcpStatus(String output) {
        for (String token : output.split("[\\s]+")) {
            String value = token.trim();
            if (TCP_OK.equals(value) || TCP_FAIL.equals(value) || TCP_UNKNOWN.equals(value)) {
                return value;
            }
        }
        return null;
    }

    /**
     * 把平台的失败信息翻译成能直接动手排查的说明。
     * <p>
     * 平台开启代理前会做一次预探测，**从板卡**去连代理，连不上就直接判失败，
     * 消息是「启动代理前预探测：代理连接超时，请检查代理地址、端口及板卡出口网络」。
     * 这种失败绝大多数不是我们代码的问题，而是**代理那边够不到**：
     * 代理服务商常按来源 IP 做白名单，没在名单里的来源会被直接丢包，
     * 表现就是连接超时（而不是拒绝）。所以这里把云机的出口 IP 一起带出来。
     *
     * @param state    平台任务终态
     * @param phoneCode 云机编号
     * @param probe    容器内实测结果
     * @return 失败说明
     */
    private String describeFailure(TaskState state, String phoneCode, ProbeResult probe) {
        StringBuilder text = new StringBuilder();
        text.append(StrUtil.blankToDefault(state.failureMessage(), state.message()));
        if (state.failureCode() != null) {
            text.append("（平台错误码 ").append(state.failureCode()).append("）");
        }
        if (isConnectivityFailure(state)) {
            text.append("；平台是从板卡侧发起预探测的，说明板卡出口连不上这个代理");
            if (probe != null) {
                if (TCP_FAIL.equals(probe.tcpStatus())) {
                    text.append("，云机容器内实测也连不上（这个代理入口对这块板的出口不可达）");
                } else if (TCP_OK.equals(probe.tcpStatus())) {
                    text.append("，但云机容器内实测能连上（板卡侧出口与容器出口不同，板卡那边被拦了）");
                }
            }
            String egress = resolveEgressIp(phoneCode, state.boardCode());
            if (StrUtil.isNotBlank(egress)) {
                text.append("；云机出口 IP 是 ").append(egress)
                        .append("，代理服务商若按来源 IP 白名单放行，请把它加进白名单"
                                + "（不在名单里的来源会被直接丢包，表现就是连接超时）");
            }
        }
        if (state.cleanupFailed()) {
            text.append("；平台自带的清理也失败了，云机里可能还留着透明代理规则，"
                    + "已自动关闭一次代理清残留并重试");
        }
        return text.toString();
    }

    /**
     * 是否是连通性类的失败（代理连不上）。
     *
     * @param state 平台任务终态
     * @return 是返回 true
     */
    private static boolean isConnectivityFailure(TaskState state) {
        String code = state.failureCode();
        if (code != null && (code.contains("TIMEOUT") || code.contains("CONNECTION")
                || code.contains("UNREACHABLE") || code.contains("REFUSED"))) {
            return true;
        }
        String message = StrUtil.blankToDefault(state.failureMessage(), state.message());
        return message != null
                && (message.contains("连接超时") || message.contains("连接失败")
                || message.contains("无法连接") || message.contains("出口网络"));
    }

    /**
     * 是否是「预探测」阶段的失败。
     * <p>
     * 平台的预探测发生在**保存代理状态、重启容器之前**：连不上就当场判失败，
     * 云机里既没有代理配置也没有透明代理规则残留，所以这种情况**不需要**再去做
     * 「关闭代理清残留 + 重新开启」——重试必然同样失败，而关闭代理会让平台
     * 停启容器并按直连出口重置定位、时区、语言与 SIM，代价很大。
     *
     * @param state 平台任务终态
     * @return 是返回 true
     */
    private static boolean isPreflightFailure(TaskState state) {
        String code = state.failureCode();
        if (code != null && code.contains("PREFLIGHT")) {
            return true;
        }
        String message = StrUtil.blankToDefault(state.failureMessage(), state.message());
        return message != null && message.contains("预探测");
    }

    /**
     * 查云机的出口 IP（代理服务商白名单要用）与所在机房。
     * <p>
     * 优先用平台的出口 IP 查询任务（要求云机在运行），查不到就退回云机列表里的
     * {@code egressIp} 字段（列表里就有，不要求云机在线）；机房名从列表里的
     * {@code idcName} 取，用来判断「代理入口与云机出口是不是隔了地域」。
     *
     * @param phoneCode 云机编号
     * @param boardCode 板卡编号，取不到时传 null
     * @return 出口 IP（带地域与机房），取不到返回 null
     */
    private String resolveEgressIp(String phoneCode, String boardCode) {
        String ip = null;
        String region = null;
        try {
            CloudPhoneTaskData taskData = cloudApiService.unwrap(cloudClient.createEgressIpTask(
                    CloudPhoneEgressIpRequest.builder().phoneCodes(List.of(phoneCode)).build()));
            Map<String, String> taskIdByPhoneCode = new LinkedHashMap<>();
            for (CloudPhoneAcceptedTask accepted : acceptedTasks(taskData).values()) {
                taskIdByPhoneCode.put(accepted.getPhoneCode(), accepted.getTaskId());
            }
            Map<String, TaskState> states = awaitTasks(taskIdByPhoneCode, probeWaitMs);
            for (TaskState state : states.values()) {
                String egressIp = state.resultText("egressIp");
                if (StrUtil.isNotBlank(egressIp)) {
                    ip = egressIp;
                    region = state.resultText("egressIpRegion");
                    break;
                }
            }
        } catch (Exception e) {
            log.warn("查询云机 {} 的出口 IP 失败：{}", phoneCode, e.getMessage());
        }
        // 云机列表里还有出口 IP 与机房名（不要求云机在线）
        String idc = null;
        try {
            CloudPhoneQueryVO page = phoneQueryService.query(null, 200, null, null, null, boardCode);
            if (page != null && CollUtil.isNotEmpty(page.getItems())) {
                for (CloudPhoneItemVO item : page.getItems()) {
                    if (phoneCode.equals(item.getPhoneCode())) {
                        if (ip == null) {
                            ip = item.getEgressIp();
                        }
                        idc = item.getIdcName();
                        break;
                    }
                }
            }
        } catch (Exception e) {
            log.warn("从云机列表里取 {} 的出口 IP 失败：{}", phoneCode, e.getMessage());
        }
        if (StrUtil.isBlank(ip)) {
            return null;
        }
        StringBuilder text = new StringBuilder(ip);
        if (StrUtil.isNotBlank(region) || StrUtil.isNotBlank(idc)) {
            text.append("（");
            if (StrUtil.isNotBlank(region)) {
                text.append(region);
            }
            if (StrUtil.isNotBlank(idc)) {
                if (StrUtil.isNotBlank(region)) {
                    text.append("，");
                }
                text.append("机房 ").append(idc);
            }
            text.append("）");
        }
        return text.toString();
    }

    /**
     * 解析脚本输出里的 IPv4 地址。
     *
     * @param output 脚本输出
     * @return IPv4 地址列表
     */
    private static List<String> parseDnsServers(String output) {
        Set<String> servers = new LinkedHashSet<>();
        for (String token : output.split("[\\s]+")) {
            String value = token.trim();
            if (IPV4_PATTERN.matcher(value).matches()) {
                servers.add(value);
            }
        }
        return new ArrayList<>(servers);
    }

    /**
     * 后台跟踪一个还没结束的「关闭代理」任务：确认终态并记录。
     * <p>
     * 关闭代理失败不做自动重试（平台语义是关不掉就还是开着，重试意义不大，
     * 而且平台失败会按直连出口重置定位、时区、语言与 SIM，代价大），
     * 这里只把终态记录下来，别让结果没人知道。
     *
     * @param taskId    平台任务编号
     * @param phoneCode 云机编号
     */
    private void watchStopAsync(String taskId, String phoneCode) {
        taskExecutor.execute(() -> {
            TaskState state = awaitTask(taskId, taskWatchMs);
            if (state == null) {
                log.warn("云机 {} 关闭代理任务[{}]在 {}ms 内没有结束，放弃跟踪", phoneCode, taskId, taskWatchMs);
                return;
            }
            if (state.success()) {
                log.info("云机 {} 关闭代理任务[{}]执行成功", phoneCode, taskId);
                return;
            }
            log.error("云机 {} 关闭代理任务[{}]执行失败：{}，云机上可能还留着代理", phoneCode, taskId, state.message());
        });
    }

    /**
     * 后台跟踪一个还没结束的任务：确认终态，失败就自动清理残留并重试。
     * <p>
     * <b>跟踪不受自愈开关影响</b>：同步等待很短（见 {@code task-wait-ms}），
     * 大部分任务都靠这里确认最终结果；关掉自愈只是不再自动清理重试，
     * 跟踪本身必须留着，否则任务失败就没人知道了。
     *
     * @param taskId    平台任务编号
     * @param phoneCode 云机编号
     * @param protocol  平台协议编码
     * @param host      代理主机
     * @param port      代理端口
     * @param username  代理用户名
     * @param password  代理密码
     * @param bypass    放行直连的目标 IPv4 名单
     */
    private void watchAsync(String taskId, String phoneCode, int protocol, String host, Integer port,
                            String username, String password, List<String> bypass) {
        taskExecutor.execute(() -> {
            TaskState state = awaitTask(taskId, taskWatchMs);
            if (state == null) {
                log.warn("云机 {} 代理任务[{}]在 {}ms 内没有结束，放弃跟踪", phoneCode, taskId, taskWatchMs);
                return;
            }
            if (state.success()) {
                log.info("云机 {} 代理任务[{}]执行成功", phoneCode, taskId);
                return;
            }
            log.error("云机 {} 代理任务[{}]执行失败：{}", phoneCode, taskId, state.message());
            if (!selfHeal) {
                log.warn("云机 {} 代理任务[{}]失败，自愈开关已关闭，只记录不重试。"
                        + "注意：平台失败后会清掉代理，云机此时是没有代理的", phoneCode, taskId);
                return;
            }
            if (!state.cleanupFailed() && (isPreflightFailure(state) || isConnectivityFailure(state))) {
                // 预探测阶段就没连上代理：云机里没有残留可清，重试也必然失败
                log.warn("云机 {} 是代理连不上的失败（预探测/连通性），不做自动清理重试", phoneCode);
                return;
            }
            healAsync(List.of(phoneCode), protocol, host, port, username, password, bypass);
        });
    }

    /**
     * 后台清理残留并重试开启代理。
     * <p>
     * 平台开启代理失败时会尝试回滚，回滚不干净就会在云机里留下透明代理规则与
     * 持久化的代理配置（平台自己的提示是「代理清理未完成，请检查配置及规则残留」），
     * 残留规则会让下一次开启代理在验证阶段就挂掉。所以这里先关一次代理
     * （平台语义就是清规则 + 清持久化配置），再重新开启一次；
     * 还失败就再放宽一次放行名单（加上公共 DNS）重试。
     *
     * @param phoneCodes 需要清理并重试的云机编号
     * @param protocol   平台协议编码
     * @param host       代理主机
     * @param port       代理端口
     * @param username   代理用户名
     * @param password   代理密码
     * @param bypass     放行直连的目标 IPv4 名单
     */
    private void healAsync(List<String> phoneCodes, int protocol, String host, Integer port,
                           String username, String password, List<String> bypass) {
        if (CollUtil.isEmpty(phoneCodes)) {
            return;
        }
        if (!selfHeal) {
            log.error("云机 {} 开启代理失败：{}", phoneCodes, "已关闭自愈开关，不再自动清理重试");
            return;
        }
        taskExecutor.execute(() -> {
            try {
                log.warn("云机 {} 开启代理失败，先关闭代理清理残留再重试一次", phoneCodes);
                if (!cleanupResidual(phoneCodes)) {
                    log.error("云机 {} 清理代理残留失败，放弃重试", phoneCodes);
                    return;
                }
                if (startAndWait(phoneCodes, protocol, host, port, username, password, bypass)) {
                    return;
                }
                log.warn("云机 {} 清理残留后重新开启代理仍然失败，放宽放行名单再试一次", phoneCodes);
                if (!cleanupResidual(phoneCodes)) {
                    log.error("云机 {} 清理代理残留失败，放弃重试", phoneCodes);
                    return;
                }
                // 重新探一次 DNS（刚才那轮可能探不到），再加上公共 DNS
                // 这里已经在后台线程里了，不用受接口的同步等待预算限制
                Set<String> retryBypass = mergeBypass(bypass, retryBypassDestinations);
                if (bypassDns) {
                    retryBypass.addAll(probeCloudNetwork(phoneCodes, protocol, host, port,
                            System.currentTimeMillis() + taskWatchMs).dnsServers());
                }
                startAndWait(phoneCodes, protocol, host, port, username, password, limitBypass(retryBypass));
            } catch (Exception e) {
                log.error("云机 {} 清理残留并重试开启代理时出错：{}", phoneCodes, e.getMessage());
            }
        });
    }

    /**
     * 合并两份放行名单。
     *
     * @param first  第一份名单
     * @param second 第二份名单（逗号分隔）
     * @return 合并后的集合
     */
    private static Set<String> mergeBypass(List<String> first, String second) {
        Set<String> merged = new LinkedHashSet<>();
        if (CollUtil.isNotEmpty(first)) {
            merged.addAll(first);
        }
        for (String address : StrUtil.split(StrUtil.blankToDefault(second, ""), ',')) {
            String value = address.trim();
            if (IPV4_PATTERN.matcher(value).matches()) {
                merged.add(value);
            }
        }
        return merged;
    }

    /**
     * 关闭一次代理以清掉平台留下的残留规则与持久化配置。
     *
     * @param phoneCodes 云机编号
     * @return 是否清理成功
     */
    private boolean cleanupResidual(List<String> phoneCodes) {
        try {
            CloudPhoneTaskData taskData = submitStop(phoneCodes);
            Map<String, String> taskIdByPhoneCode = new LinkedHashMap<>();
            for (CloudPhoneAcceptedTask accepted : acceptedTasks(taskData).values()) {
                taskIdByPhoneCode.put(accepted.getPhoneCode(), accepted.getTaskId());
            }
            Map<String, TaskState> states = awaitTasks(taskIdByPhoneCode, taskWatchMs);
            if (states.isEmpty()) {
                log.warn("云机 {} 清理代理残留：没有等到任务终态", phoneCodes);
                return true;
            }
            boolean success = true;
            for (Map.Entry<String, TaskState> entry : states.entrySet()) {
                if (entry.getValue().success()) {
                    continue;
                }
                success = false;
                log.warn("云机 {} 清理代理残留失败：{}", entry.getKey(), entry.getValue().message());
            }
            return success;
        } catch (Exception e) {
            log.warn("云机 {} 清理代理残留时出错：{}", phoneCodes, e.getMessage());
            return false;
        }
    }

    /**
     * 重新开启代理并等终态。
     *
     * @param phoneCodes 云机编号
     * @param protocol   平台协议编码
     * @param host       代理主机
     * @param port       代理端口
     * @param username   代理用户名
     * @param password   代理密码
     * @param bypass     放行直连的目标 IPv4 名单
     * @return 是否全部成功
     */
    private boolean startAndWait(List<String> phoneCodes, int protocol, String host, Integer port,
                                 String username, String password, List<String> bypass) {
        try {
            CloudPhoneTaskData taskData = submitStart(phoneCodes, protocol, host, port, username, password, bypass);
            Map<String, String> taskIdByPhoneCode = new LinkedHashMap<>();
            for (CloudPhoneAcceptedTask accepted : acceptedTasks(taskData).values()) {
                taskIdByPhoneCode.put(accepted.getPhoneCode(), accepted.getTaskId());
            }
            Map<String, TaskState> states = awaitTasks(taskIdByPhoneCode, taskWatchMs);
            if (states.isEmpty()) {
                log.warn("云机 {} 重试开启代理：没有等到任务终态", phoneCodes);
                return false;
            }
            boolean success = true;
            for (Map.Entry<String, TaskState> entry : states.entrySet()) {
                if (entry.getValue().success()) {
                    log.info("云机 {} 重新开启代理成功，任务编号：{}", entry.getKey(), entry.getValue().taskId());
                    continue;
                }
                success = false;
                log.error("云机 {} 重新开启代理仍然失败：{}", entry.getKey(), entry.getValue().message());
            }
            return success;
        } catch (Exception e) {
            log.error("云机 {} 重试开启代理时出错：{}", phoneCodes, e.getMessage());
            return false;
        }
    }

    /**
     * 等一批任务都进入终态。
     *
     * @param taskIdByPhoneCode 云机编号 → 任务编号
     * @param timeoutMs         最长等待时长（毫秒）
     * @return 云机编号 → 终态；没等到终态的云机不在结果里
     */
    /**
     * 这次还能同步等多久：既不超过单步上限，也不超过整次调用的总预算。
     *
     * @param deadline 本次调用的同步等待截止时间
     * @param capMs    单步上限（毫秒）
     * @return 实际可等待的时长（毫秒），0 表示预算用完了
     */
    private long remainingWait(long deadline, long capMs) {
        long remain = deadline - System.currentTimeMillis();
        return Math.max(0L, Math.min(capMs, remain));
    }

    private Map<String, TaskState> awaitTasks(Map<String, String> taskIdByPhoneCode, long timeoutMs) {
        return awaitTasks(taskIdByPhoneCode, timeoutMs, pollIntervalMs);
    }

    private Map<String, TaskState> awaitTasks(Map<String, String> taskIdByPhoneCode, long timeoutMs, long pollMs) {
        Map<String, TaskState> states = new LinkedHashMap<>();
        if (taskIdByPhoneCode.isEmpty()) {
            return states;
        }
        Map<String, String> pending = new LinkedHashMap<>(taskIdByPhoneCode);
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (!pending.isEmpty()) {
            Iterator<Map.Entry<String, String>> iterator = pending.entrySet().iterator();
            while (iterator.hasNext()) {
                Map.Entry<String, String> entry = iterator.next();
                CloudTaskInfoItem info = taskInfo(entry.getValue());
                if (info == null || info.getStatus() == null) {
                    continue;
                }
                if (info.getStatus() == TASK_STATUS_SUCCESS || TASK_FINAL_STATUS.contains(info.getStatus())) {
                    states.put(entry.getKey(), new TaskState(entry.getValue(), info));
                    iterator.remove();
                }
            }
            if (pending.isEmpty() || System.currentTimeMillis() >= deadline) {
                break;
            }
            sleep(pollMs);
        }
        return states;
    }

    /**
     * 等一个任务进入终态。
     *
     * @param taskId    平台任务编号
     * @param timeoutMs 最长等待时长（毫秒）
     * @return 终态；超时返回 null
     */
    private TaskState awaitTask(String taskId, long timeoutMs) {
        if (StrUtil.isBlank(taskId)) {
            return null;
        }
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (true) {
            CloudTaskInfoItem info = taskInfo(taskId);
            if (info != null && info.getStatus() != null
                    && (info.getStatus() == TASK_STATUS_SUCCESS || TASK_FINAL_STATUS.contains(info.getStatus()))) {
                return new TaskState(taskId, info);
            }
            if (System.currentTimeMillis() >= deadline) {
                return null;
            }
            sleep(pollIntervalMs);
        }
    }

    /**
     * 查询任务信息。
     *
     * @param taskId 任务编号
     * @return 任务信息；查询失败返回 null
     */
    private CloudTaskInfoItem taskInfo(String taskId) {
        try {
            return cloudApiService.unwrap(cloudClient.getTaskInfo(
                    CloudTaskInfoRequest.builder().taskId(taskId).build()));
        } catch (Exception e) {
            log.warn("查询云平台任务[{}]失败：{}", taskId, e.getMessage());
            return null;
        }
    }

    /**
     * 平台受理结果里的已受理任务。
     *
     * @param taskData 平台受理结果
     * @return 云机编号 → 已受理任务
     */
    private static Map<String, CloudPhoneAcceptedTask> acceptedTasks(CloudPhoneTaskData taskData) {
        Map<String, CloudPhoneAcceptedTask> acceptedByPhoneCode = new LinkedHashMap<>();
        if (taskData != null && CollUtil.isNotEmpty(taskData.getAcceptedTasks())) {
            for (CloudPhoneAcceptedTask task : taskData.getAcceptedTasks()) {
                acceptedByPhoneCode.put(task.getPhoneCode(), task);
            }
        }
        return acceptedByPhoneCode;
    }

    /**
     * 平台受理结果里的未受理任务。
     *
     * @param taskData 平台受理结果
     * @return 云机编号 → 未受理任务
     */
    private static Map<String, CloudPhoneRejectedTask> rejectedTasks(CloudPhoneTaskData taskData) {
        Map<String, CloudPhoneRejectedTask> rejectedByPhoneCode = new LinkedHashMap<>();
        if (taskData != null && CollUtil.isNotEmpty(taskData.getRejectedTasks())) {
            for (CloudPhoneRejectedTask task : taskData.getRejectedTasks()) {
                rejectedByPhoneCode.put(task.getPhoneCode(), task);
            }
        }
        return rejectedByPhoneCode;
    }

    /**
     * 整批失败时的结果。
     *
     * @param batch   本批的「设备编号 → 云机编号」
     * @param message 失败原因
     * @return 结果列表
     */
    private static List<CloudProxyResultVO> failedResults(List<Map.Entry<String, String>> batch, String message) {
        List<CloudProxyResultVO> results = new ArrayList<>();
        for (Map.Entry<String, String> entry : batch) {
            results.add(CloudProxyResultVO.builder()
                    .deviceId(entry.getKey())
                    .phoneCode(entry.getValue())
                    .accepted(Boolean.FALSE)
                    .success(Boolean.FALSE)
                    .message(message)
                    .remark(message)
                    .build());
        }
        return results;
    }

    /**
     * 取一批的云机编号。
     *
     * @param batch 本批的「设备编号 → 云机编号」
     * @return 云机编号列表
     */
    private static List<String> phoneCodes(List<Map.Entry<String, String>> batch) {
        List<String> phoneCodes = new ArrayList<>();
        for (Map.Entry<String, String> entry : batch) {
            phoneCodes.add(entry.getValue());
        }
        return phoneCodes;
    }

    /**
     * 把我们的协议名换算成平台协议编码。
     *
     * @param protocol 协议名
     * @return 平台协议编码
     */
    private int toPlatformProtocol(String protocol) {
        if (StrUtil.isBlank(protocol)) {
            throw new BusinessException("代理协议不可为空");
        }
        String value = protocol.trim().toLowerCase(Locale.ROOT);
        // 兼容 i18n key 形态（protocol.socks5 / protocol.http）
        if (value.startsWith("protocol.")) {
            value = value.substring("protocol.".length());
        }
        if ("socks5".equals(value) || "socks".equals(value)) {
            return PROTOCOL_SOCKS5;
        }
        if ("http".equals(value) || "https".equals(value)) {
            return PROTOCOL_HTTP;
        }
        throw new BusinessException("云机代理只支持 SOCKS5 与 HTTP 代理，当前协议：" + protocol);
    }

    /**
     * 校验代理主机。
     *
     * @param host 代理主机
     */
    private void validateHost(String host) {
        if (StrUtil.isBlank(host)) {
            throw new BusinessException("代理主机不可为空");
        }
        String value = host.trim();
        if (value.length() > MAX_HOST_LENGTH) {
            throw new BusinessException("代理主机过长");
        }
        if (!HOST_PATTERN.matcher(value).matches()) {
            throw new BusinessException("代理主机只能是 IPv4 或 DNS 主机名，不能带协议前缀与路径");
        }
    }

    /**
     * 校验代理端口。
     *
     * @param port 代理端口
     */
    private void validatePort(Integer port) {
        if (port == null || port < 1 || port > 65535) {
            throw new BusinessException("代理端口必须在 1 到 65535 之间");
        }
    }

    /**
     * 校验代理凭据：用户名与密码同有同无，且不能含控制字符。
     *
     * @param username 用户名
     * @param password 密码
     */
    private void validateCredential(String username, String password) {
        boolean hasUser = StrUtil.isNotBlank(username);
        boolean hasPass = StrUtil.isNotBlank(password);
        if (hasUser != hasPass) {
            throw new BusinessException("代理用户名与密码必须同时提供或同时为空");
        }
        if (!hasUser) {
            return;
        }
        if (username.length() > MAX_CREDENTIAL_LENGTH || password.length() > MAX_CREDENTIAL_LENGTH) {
            throw new BusinessException("代理用户名或密码过长");
        }
        if (hasControlChar(username) || hasControlChar(password)) {
            throw new BusinessException("代理用户名或密码不能包含控制字符");
        }
    }

    /**
     * 是否包含控制字符。
     *
     * @param text 文本
     * @return 包含返回 true
     */
    private static boolean hasControlChar(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (Character.isISOControl(text.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    /**
     * 内网代理地址直接拒绝。
     * <p>
     * 云机跑在云平台自己的容器里，只能访问公网可达的代理地址；指向内网的代理
     * （我们自己的协议服务入口、机房内网 IP）云机连不上。与其让平台跑一趟
     * 「重启容器 + 校验 + 回滚」再失败，不如在下发前就说清楚。
     *
     * @param host 代理主机
     */
    private void rejectPrivateHost(String host) {
        if (!isPrivateIpv4(host)) {
            return;
        }
        throw new BusinessException("云机只能使用公网可达的代理地址，当前代理主机 " + host
                + " 是内网地址；云机跑在云平台容器里，连不上机房内网的代理，"
                + "请改用公网代理，或把代理服务暴露到公网后再下发");
    }

    /**
     * 是否是内网 IPv4 地址。
     *
     * @param host 主机
     * @return 是内网地址返回 true
     */
    private static boolean isPrivateIpv4(String host) {
        String[] parts = host.split("\\.");
        if (parts.length != 4) {
            return false;
        }
        int[] numbers = new int[4];
        for (int i = 0; i < 4; i++) {
            try {
                numbers[i] = Integer.parseInt(parts[i]);
            } catch (NumberFormatException e) {
                return false;
            }
        }
        if (numbers[0] == 10 || numbers[0] == 127) {
            return true;
        }
        if (numbers[0] == 172 && numbers[1] >= 16 && numbers[1] <= 31) {
            return true;
        }
        if (numbers[0] == 192 && numbers[1] == 168) {
            return true;
        }
        return numbers[0] == 169 && numbers[1] == 254;
    }

    /**
     * 按平台单次上限分批。
     *
     * @param phoneCodeByDeviceId 设备编号 → 云机编号
     * @return 分批结果
     */
    private List<List<Map.Entry<String, String>>> partition(Map<String, String> phoneCodeByDeviceId) {
        List<List<Map.Entry<String, String>>> batches = new ArrayList<>();
        List<Map.Entry<String, String>> batch = new ArrayList<>();
        for (Map.Entry<String, String> entry : phoneCodeByDeviceId.entrySet()) {
            batch.add(entry);
            if (batch.size() >= MAX_PHONE_CODES_PER_REQUEST) {
                batches.add(batch);
                batch = new ArrayList<>();
            }
        }
        if (!batch.isEmpty()) {
            batches.add(batch);
        }
        return batches;
    }

    /**
     * 等待一段时间。
     *
     * @param millis 等待毫秒数
     */
    private static void sleep(long millis) {
        try {
            Thread.sleep(Math.max(0, millis));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * 任务终态。
     *
     * @param taskId 平台任务编号
     * @param info   平台任务信息
     */
    private record TaskState(String taskId, CloudTaskInfoItem info) {

        /**
         * 任务状态。
         *
         * @return 状态码
         */
        Integer status() {
            return info == null ? null : info.getStatus();
        }

        /**
         * 是否执行成功。
         *
         * @return 成功返回 true
         */
        boolean success() {
            Integer status = status();
            return status != null && status == TASK_STATUS_SUCCESS;
        }

        /**
         * 平台给的任务消息（失败时是失败原因）。
         *
         * @return 任务消息
         */
        String message() {
            return info == null ? null : info.getMessage();
        }

        /**
         * 任务结果里的脚本输出。
         *
         * @return 输出内容，取不到返回 null
         */
        String output() {
            if (info == null || info.getResult() == null) {
                return null;
            }
            Object value = info.getResult().get("output");
            return value == null ? null : String.valueOf(value);
        }

        /**
         * 任务结果里的某个文本字段。
         *
         * @param key 字段名
         * @return 字段值，取不到返回 null
         */
        String resultText(String key) {
            if (info == null || info.getResult() == null) {
                return null;
            }
            Object value = info.getResult().get(key);
            return value == null ? null : String.valueOf(value);
        }

        /**
         * 平台给的失败结构：{@code result.failure}。
         *
         * @return 失败信息，取不到返回 null
         */
        @SuppressWarnings("unchecked")
        private Map<String, Object> failure() {
            if (info == null || info.getResult() == null) {
                return null;
            }
            Object value = info.getResult().get("failure");
            return value instanceof Map ? (Map<String, Object>) value : null;
        }

        /**
         * 平台给的失败业务码。
         *
         * @return 失败码，取不到返回 null
         */
        String failureCode() {
            Map<String, Object> failure = failure();
            if (failure == null) {
                return null;
            }
            Object value = failure.get("errorCode");
            return value == null ? null : String.valueOf(value);
        }

        /**
         * 平台给的失败说明。
         *
         * @return 失败说明，取不到返回 null
         */
        String failureMessage() {
            Map<String, Object> failure = failure();
            if (failure == null) {
                return null;
            }
            Object value = failure.get("errorMsg");
            return value == null ? null : String.valueOf(value);
        }

        /**
         * 平台自己回滚时是否也没清干净。
         *
         * @return 没清干净返回 true
         */
        boolean cleanupFailed() {
            Map<String, Object> failure = failure();
            if (failure == null) {
                return false;
            }
            Object value = failure.get("cleanupFailed");
            return value instanceof Boolean && (Boolean) value;
        }

        /**
         * 任务所属的板卡编号。
         *
         * @return 板卡编号，取不到返回 null
         */
        String boardCode() {
            return info == null ? null : info.getBoardCode();
        }
    }

    /**
     * 云机网络探测结果。
     *
     * @param dnsServers 云机自己的 DNS 服务器
     * @param tcpStatus  容器内实测代理的连通性
     */
    private record ProbeResult(List<String> dnsServers, String tcpStatus) {
    }

    /**
     * 探测到的 DNS 服务器（带缓存时间）。
     *
     * @param servers  DNS 服务器地址
     * @param cachedAt 缓存时间戳（毫秒）
     */
    private record DnsServers(List<String> servers, long cachedAt) {
    }
}

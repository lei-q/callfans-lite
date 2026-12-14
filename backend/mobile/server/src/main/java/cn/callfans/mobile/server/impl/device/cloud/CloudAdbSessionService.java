package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiClient;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiService;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbConnection;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbCreateRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbPhoneCodesRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbCreateTaskRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbCreateTaskResult;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbCredentials;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbGateway;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbScrollRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbScrollResult;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbSessionIdRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbSessionItem;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudApiResponse;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudScroller;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudTaskInfoItem;
import cn.callfans.commons.exception.BusinessException;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.alibaba.fastjson.JSON;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 云平台 ADB 会话服务。
 * <p>
 * 平台侧的 ADB 会话是「一台云机一个会话」，会话凭据里带 SSH 用户名、一次性密码与网关地址，
 * 用原生 SSH 建立本地端口转发后即可操作云机容器内的 ADB 服务。相关约束：
 * <ul>
 *     <li>password 只在「创建会话」和「重签凭据」这两次响应里返回，平台只保存摘要，
 *     幂等重试时返回 null，必须在本地留存；重签后旧密码立即失效；</li>
 *     <li>首次连接截止时间上限 1 小时，成功首连之后的重连不再受它限制；</li>
 *     <li>通道截止时间上限 2 天，开启「允许业务活动续期」后只有通道最后 10% 窗口内
 *     产生客户端业务通信才会自动延长；</li>
 *     <li>绝对授权截止时间上限 7 天，到期只能作废会话后重建；</li>
 *     <li>租户有并发会话额度，超额创建返回 HTTP 409。</li>
 * </ul>
 *
 * @author everyBody
 */
@Slf4j
@Service
public class CloudAdbSessionService {

    /**
     * 平台返回时间的兜底时区：平台文档标注 RFC 3339，实际响应可能不带时区偏移，
     * 这种情况下按平台所在时区（东八区）解读。
     */
    private static final ZoneId DEFAULT_ZONE = ZoneId.of("Asia/Shanghai");

    /**
     * 日志里代替会话密码的占位符：密码是一次性的，打印任务结果时必须先抹掉
     */
    private static final String PASSWORD_MASK = "***";

    @Resource
    private CloudOpenApiClient cloudClient;

    @Resource
    private CloudOpenApiService cloudApiService;

    /**
     * 每台云机一把锁：同一台云机的创建任务要串行（平台对同一台云机的
     * 34001 / 34002 / 34003 是互斥受理的）
     */
    private final Map<String, Object> createLocks = new ConcurrentHashMap<>();

    /**
     * 平台默认时区，可通过配置覆盖。
     */
    @Value("${callfans.cloud.time-zone:Asia/Shanghai}")
    private String timeZone;

    /**
     * 创建 ADB 会话。
     *
     * @param phoneCode         云机业务编号（{@code mobile_device.device_code}）
     * @param connectDurationMs 首次连接截止时长（毫秒），平台上限 1 小时
     * @param channelDurationMs 通道时长（毫秒），平台上限 2 天
     * @param slidingEnabled    是否允许在通道最后 10% 窗口内凭业务活动续期
     * @param idempotencyKey    幂等标识，长度 16～64 位
     * @return 会话凭据（含一次性密码）
     */
    public CloudAdbCredentials createSession(String phoneCode, int connectDurationMs, int channelDurationMs,
                                             boolean slidingEnabled, String idempotencyKey) {
        CloudAdbCreateRequest request = CloudAdbCreateRequest.builder()
                .phoneCode(phoneCode)
                .connectDurationMs(connectDurationMs)
                .channelDurationMs(channelDurationMs)
                .slidingEnabled(slidingEnabled)
                .idempotencyKey(idempotencyKey)
                .build();
        CloudAdbCredentials credentials = cloudApiService.unwrap(cloudClient.createAdbSession(request));
        log.info("云机[{}]创建 ADB 会话成功，会话编号：[{}]，会话状态：[{}]，通道截止：[{}]，绝对截止：[{}]",
                phoneCode, credentials.getId(), credentials.getStatus(),
                credentials.getChannelExpiresAt(), credentials.getHardExpiresAt());
        return credentials;
    }

    /**
     * 异步创建 ADB 会话（平台任务 34001）。
     * <p>
     * 平台侧的创建是异步任务：受理即返回任务号与会话号，连接信息要等任务进入终态后
     * 从 {@code task/info} 的 {@code result.connection} 取 —— 跟老的同步接口相比，
     * 凭据不再在创建响应里。
     * <p>
     * <b>坑一：同一台云机的 34001 / 34002 / 34003 互斥受理</b> ——
     * 平台发现未结束的前置任务时会把后续任务持续性化为失败并上报。
     * 保活任务每分钟一轮、重建会话时还会重试创建，直接并发提交就会出现
     * 「上一条创建任务还没结束就又提一条，被平台判死」。所以这里按云机编号加锁，
     * <b>「提交 + 等终态」整段串行</b>：上一条没出终态时这一轮只能等着，绝不并排再提一条。
     *
     * @param phoneCode         云机业务编号（{@code mobile_device.device_code}）
     * @param connectDurationMs 首次连接截止时长（毫秒）
     * @param channelDurationMs 通道时长（毫秒）
     * @param slidingEnabled    是否允许在通道最后 10% 窗口内凭业务活动续期
     * @param taskTimeoutMs     等创建任务终态的最长时长（毫秒）
     * @param pollIntervalMs    轮询任务状态的间隔（毫秒）
     * @return 会话凭据（含一次性密码）
     */
    public CloudAdbCredentials createSessionAsync(String phoneCode, int connectDurationMs, int channelDurationMs,
                                                   boolean slidingEnabled, long taskTimeoutMs, long pollIntervalMs) {
        Object lock = createLocks.computeIfAbsent(phoneCode, key -> new Object());
        // 坑一：同一台云机的 34001 / 34002 / 34003 是互斥受理的 ——
        // 平台发现未结束的前置任务时会把后续任务持续性化为失败并上报。
        // 所以同一台云机的「提交 + 等终态」整段都要串行：保活任务每分钟一轮，
        // 上一轮创建还没出终态时这一轮只能等着，绝不能并排再提一条。
        synchronized (lock) {
            CloudAdbCreateTaskRequest request = CloudAdbCreateTaskRequest.builder()
                    .phoneCodes(List.of(phoneCode))
                    .connectDurationMs(connectDurationMs)
                    .channelDurationMs(channelDurationMs)
                    .slidingEnabled(slidingEnabled)
                    .build();
            CloudAdbCreateTaskResult result = cloudApiService.unwrap(cloudClient.createAdbSessionTask(request));
            String taskId = extractTaskId(result, phoneCode);
            String sessionId = extractSessionId(result, phoneCode);
            if (StrUtil.isBlank(taskId)) {
                // 平台拒绝的同时会把「已有未结束会话」的编号带回来，交给调用方去接管/清理，
                // 不要把这一轮直接判死（否则每个保活周期都卡在同一条会话上）
                throw new CloudAdbSessionConflictException(
                        "云机[" + phoneCode + "]创建 ADB 会话任务未被受理："
                                + StrUtil.blankToDefault(rejectedReason(result, phoneCode),
                                JSON.toJSONString(result)),
                        rejectedSessionId(result, phoneCode));
            }
            CloudAdbCredentials credentials =
                    awaitCreateResult(taskId, phoneCode, sessionId, taskTimeoutMs, pollIntervalMs);
            if (credentials == null) {
                throw new BusinessException("云机[" + phoneCode + "]创建 ADB 会话任务[" + taskId
                        + "]等待终态超时（" + taskTimeoutMs + "ms）");
            }
            return credentials;
        }
    }

    /**
     * 等创建任务出终态，并把连接信息装配成会话凭据。
     *
     * @param taskId         任务编号
     * @param phoneCode      云机编号
     * @param sessionIdHint  创建响应里带回来的会话编号（没有时按云机编号反查）
     * @param timeoutMs      最长等待时长（毫秒）
     * @param pollIntervalMs 轮询间隔（毫秒）
     * @return 会话凭据；没拿到终态或连接信息时返回 null
     */
    private CloudAdbCredentials awaitCreateResult(String taskId, String phoneCode, String sessionIdHint,
                                                  long timeoutMs, long pollIntervalMs) {
        CloudTaskInfoItem info =
                CloudPlatformTaskAwaiter.awaitTask(cloudClient, cloudApiService, taskId, timeoutMs, pollIntervalMs);
        if (info == null) {
            log.warn("云机[{}]的 ADB 会话创建任务[{}]等待 {}ms 仍没有终态", phoneCode, taskId, timeoutMs);
            return null;
        }
        if (!CloudPlatformTaskAwaiter.isSuccess(info)) {
            // 任务明确失败了：把平台给的原因带出去，别当成「超时」上报
            String reason = StrUtil.blankToDefault(info.getMessage(), "平台任务状态 " + info.getStatus());
            log.warn("云机[{}]的 ADB 会话创建任务[{}]失败，状态[{}]，平台消息：[{}]",
                    phoneCode, taskId, info.getStatus(), reason);
            throw new BusinessException("云机[" + phoneCode + "]创建 ADB 会话任务[" + taskId + "]失败：" + reason);
        }
        CloudAdbConnection connection = extractConnection(info);
        if (connection == null || !connection.usable()) {
            log.error("云机[{}]的 ADB 会话创建任务[{}]没有拿到可用的连接信息，任务结果：{}",
                    phoneCode, taskId, JSON.toJSONString(redactResult(info.getResult())));
            return null;
        }
        String sessionId = StrUtil.isNotBlank(sessionIdHint)
                ? sessionIdHint
                : resolveSessionId(phoneCode, info);
        // 会话截止时间在会话视图里，任务结果里没有，这里顺手补一下
        CloudAdbSessionItem session = null;
        if (StrUtil.isNotBlank(sessionId)) {
            try {
                session = getSession(sessionId);
            } catch (Exception e) {
                log.debug("云机[{}]查询 ADB 会话[{}]信息失败：{}", phoneCode, sessionId, e.getMessage());
            }
        }
        return buildCredentials(sessionId, connection, session);
    }

    /**
     * 任务结果里带着会话的一次性密码，打印之前必须先把密码抹掉。
     * <p>
     * 只抹 {@code connection.password} 这一处，别的字段原样保留（排查时要看得到）。
     */
    private Map<String, Object> redactResult(Map<String, Object> result) {
        if (result == null || result.isEmpty()) {
            return result;
        }
        Map<String, Object> copy = new HashMap<>(result);
        Object connection = copy.get("connection");
        if (connection instanceof Map<?, ?> map) {
            Map<String, Object> connectionCopy = new HashMap<>((Map<String, Object>) map);
            if (connectionCopy.containsKey("password")) {
                connectionCopy.put("password", PASSWORD_MASK);
            }
            copy.put("connection", connectionCopy);
        }
        return copy;
    }

    /**
     * 从任务结果里取出连接信息。
     * <p>
     * 平台把连接信息放在 {@code result.connection}；个别情况下也放在会话信息里，
     * 两处都取不到就返回 null。
     */
    private CloudAdbConnection extractConnection(CloudTaskInfoItem info) {
        Map<String, Object> result = info == null ? null : info.getResult();
        if (result == null || result.isEmpty()) {
            return null;
        }
        Object connection = result.get("connection");
        if (connection instanceof Map<?, ?> map) {
            return CloudAdbConnection.from((Map<String, Object>) map);
        }
        return null;
    }

    /**
     * 反查会话编号：创建响应没带回来时，按云机编号取当前最新的一条会话。
     */
    private String resolveSessionId(String phoneCode, CloudTaskInfoItem info) {
        Map<String, Object> result = info == null ? null : info.getResult();
        if (result != null) {
            Object sessionId = result.get("sessionId");
            if (sessionId != null && StrUtil.isNotBlank(String.valueOf(sessionId))) {
                return String.valueOf(sessionId);
            }
        }
        try {
            List<CloudAdbSessionItem> sessions = listSessions(phoneCode);
            return sessions.stream()
                    .map(CloudAdbSessionItem::getId)
                    .filter(StrUtil::isNotBlank)
                    .max((a, b) -> Long.compare(parseLong(a), parseLong(b)))
                    .orElse(null);
        } catch (Exception e) {
            log.warn("云机[{}]反查 ADB 会话编号失败：{}", phoneCode, e.getMessage());
            return null;
        }
    }

    /**
     * 把连接信息装配成会话凭据（与老接口的返回结构一致，下游不用改）。
     */
    private CloudAdbCredentials buildCredentials(String sessionId, CloudAdbConnection connection,
                                                 CloudAdbSessionItem session) {
        CloudAdbGateway gateway = CloudAdbGateway.builder()
                .host(connection.getHost())
                .port(connection.getPort())
                .hostKey(connection.getHostKey())
                .build();
        CloudAdbCredentials credentials = new CloudAdbCredentials();
        credentials.setId(sessionId);
        credentials.setUsername(connection.getUsername());
        credentials.setPassword(connection.getPassword());
        credentials.setGateway(gateway);
        credentials.setCreated(Boolean.TRUE);
        if (session != null) {
            credentials.setStatus(session.getStatus());
            credentials.setConnectExpiresAt(session.getConnectExpiresAt());
            credentials.setChannelExpiresAt(session.getChannelExpiresAt());
            credentials.setHardExpiresAt(session.getHardExpiresAt());
        }
        return credentials;
    }

    /**
     * 从受理结果里取任务编号。
     */
    private String extractTaskId(CloudAdbCreateTaskResult result, String phoneCode) {
        if (result == null) {
            return null;
        }
        if (CollUtil.isNotEmpty(result.getAcceptedTasks())) {
            for (CloudAdbCreateTaskResult.AcceptedTask accepted : result.getAcceptedTasks()) {
                if (StrUtil.isBlank(phoneCode) || phoneCode.equals(accepted.getPhoneCode())) {
                    return accepted.getTaskId();
                }
            }
        }
        return result.getTaskId();
    }

    /**
     * 从受理结果里取会话编号。
     */
    private String extractSessionId(CloudAdbCreateTaskResult result, String phoneCode) {
        if (result == null) {
            return null;
        }
        if (CollUtil.isNotEmpty(result.getAcceptedTasks())) {
            for (CloudAdbCreateTaskResult.AcceptedTask accepted : result.getAcceptedTasks()) {
                if (StrUtil.isBlank(phoneCode) || phoneCode.equals(accepted.getPhoneCode())) {
                    return accepted.getSessionId();
                }
            }
        }
        return result.getSessionId();
    }

    /**
     * 取未受理的原因（给日志用）。
     */
    private String rejectedReason(CloudAdbCreateTaskResult result, String phoneCode) {
        CloudAdbCreateTaskResult.RejectedTask rejected = findRejected(result, phoneCode);
        if (rejected == null) {
            return null;
        }
        // 平台实际把原因放在 reasonMessage（例如「云机已有未结束的ADB会话，请读取已有会话信息」），
        // message / reason 只是兼容老格式
        return StrUtil.blankToDefault(rejected.getReasonMessage(),
                StrUtil.blankToDefault(rejected.getMessage(), rejected.getReason()));
    }

    /**
     * 取平台指出的、这台云机上已存在的 ADB 会话编号。
     *
     * @param result    受理结果
     * @param phoneCode 云机编号
     * @return 已有会话编号；没有返回 null
     */
    private String rejectedSessionId(CloudAdbCreateTaskResult result, String phoneCode) {
        CloudAdbCreateTaskResult.RejectedTask rejected = findRejected(result, phoneCode);
        return rejected == null ? null : rejected.getSessionId();
    }

    /**
     * 按云机编号找未受理的那条记录。
     *
     * @param result    受理结果
     * @param phoneCode 云机编号
     * @return 未受理记录；没有返回 null
     */
    private CloudAdbCreateTaskResult.RejectedTask findRejected(CloudAdbCreateTaskResult result, String phoneCode) {
        if (result == null || CollUtil.isEmpty(result.getRejectedTasks())) {
            return null;
        }
        for (CloudAdbCreateTaskResult.RejectedTask rejected : result.getRejectedTasks()) {
            if (StrUtil.isBlank(phoneCode) || phoneCode.equals(rejected.getPhoneCode())) {
                return rejected;
            }
        }
        return null;
    }

    /**
     * 字符串转 long，失败按 0 算
     */
    private long parseLong(String value) {
        try {
            return Long.parseLong(value);
        } catch (Exception e) {
            return 0L;
        }
    }

    /**
     * 查询 ADB 会话信息。
     *
     * @param sessionId 会话编号
     * @return 会话信息
     */
    public CloudAdbSessionItem getSession(String sessionId) {
        CloudApiResponse<CloudAdbSessionItem> response =
                cloudClient.getAdbSession(CloudAdbSessionIdRequest.builder().id(sessionId).build());
        return cloudApiService.unwrap(response);
    }

    /** ADB 控制任务（重签、停止）等终态的最长时长 */
    @Value("${callfans.cloud.adb.control-task-timeout-ms:60000}")
    private long controlTaskTimeoutMs;

    /** ADB 控制任务轮询间隔 */
    @Value("${callfans.cloud.adb.control-task-poll-ms:1000}")
    private long controlTaskPollMs;

    /**
     * 重新签发 ADB 凭据。
     * <p>
     * 平台现在的重签是异步任务（{@code POST /open-api/phone/adb/credentials}，只带 phoneCodes）：
     * 受理后等任务终态，成功后再用 {@code adb-sessions/info} 取新密码；不延长期限，旧密码随之失效。
     * 同一台云机有未终态的 ADB 任务时平台会拒绝，所以按云机编号串行。
     *
     * @param sessionId 会话编号
     * @return 新的会话凭据（含密码）
     */
    public CloudAdbCredentials renewCredentials(String sessionId) {
        CloudAdbSessionItem session = getSession(sessionId);
        String phoneCode = session == null ? null : session.getPhoneCode();
        if (StrUtil.isBlank(phoneCode)) {
            throw new BusinessException("ADB 会话[" + sessionId + "]查不到所属云机，无法重签凭据");
        }
        Object lock = createLocks.computeIfAbsent(phoneCode, key -> new Object());
        synchronized (lock) {
            CloudAdbCreateTaskResult accepted = cloudApiService.unwrap(cloudClient.renewAdbCredentialsTask(
                    CloudAdbPhoneCodesRequest.builder().phoneCodes(List.of(phoneCode)).build()));
            String taskId = extractTaskId(accepted, phoneCode);
            if (StrUtil.isBlank(taskId)) {
                throw new BusinessException("云机[" + phoneCode + "]重签 ADB 凭据未被受理："
                        + StrUtil.blankToDefault(rejectedReason(accepted, phoneCode), JSON.toJSONString(accepted)));
            }
            CloudTaskInfoItem info = CloudPlatformTaskAwaiter.awaitTask(
                    cloudClient, cloudApiService, taskId, controlTaskTimeoutMs, controlTaskPollMs);
            if (info == null) {
                throw new BusinessException("云机[" + phoneCode + "]重签 ADB 凭据任务[" + taskId + "]等待终态超时");
            }
            if (!CloudPlatformTaskAwaiter.isSuccess(info)) {
                throw new BusinessException("云机[" + phoneCode + "]重签 ADB 凭据任务[" + taskId + "]失败："
                        + StrUtil.blankToDefault(info.getMessage(), "平台任务状态 " + info.getStatus()));
            }
        }
        // 密码不写进任务结果，要用 info 现取
        CloudAdbConnection connection = fetchConnection(sessionId);
        if (connection == null || !connection.usable()) {
            throw new BusinessException("ADB 会话[" + sessionId + "]重签成功，但没有取到可用的连接信息");
        }
        CloudAdbSessionItem fresh = getSession(sessionId);
        CloudAdbCredentials credentials = buildCredentials(sessionId, connection, fresh);
        log.info("ADB 会话[{}]重签凭据成功，通道截止：[{}]，绝对截止：[{}]",
                sessionId, credentials.getChannelExpiresAt(), credentials.getHardExpiresAt());
        return credentials;
    }

    /**
     * 用 {@code adb-sessions/info} 取会话当前的连接信息（含密码、网关）。
     */
    CloudAdbConnection fetchConnection(String sessionId) {
        CloudApiResponse<Map<String, Object>> response =
                cloudClient.getAdbSessionRaw(CloudAdbSessionIdRequest.builder().id(sessionId).build());
        Map<String, Object> raw = cloudApiService.unwrap(response);
        return CloudAdbConnection.from(raw);
    }

    /**
     * 取消待连接的 ADB 会话。平台现在没有单独的「取消」，统一走停止任务。
     *
     * @param sessionId 会话编号
     * @return 会话信息（取不到时为 null）
     */
    public CloudAdbSessionItem cancelSession(String sessionId) {
        return stopSession(sessionId);
    }

    /**
     * 中断 ADB 会话。明确取消或中断都会结束授权；网络异常断开时在通道期限内仍可重新认证连接。
     *
     * @param sessionId 会话编号
     * @return 会话信息（取不到时为 null）
     */
    public CloudAdbSessionItem interruptSession(String sessionId) {
        return stopSession(sessionId);
    }

    /**
     * 停止 ADB 会话（{@code POST /open-api/phone/adb/stop}，异步任务）。
     * <p>
     * 会话已停止或授权已过期时平台直接成功；同一台云机有未终态的 ADB 任务时会拒绝，
     * 拒绝只记日志不抛：调用方是清理路径，不能因为停不掉让主流程跟着失败。
     */
    private CloudAdbSessionItem stopSession(String sessionId) {
        CloudAdbSessionItem session = null;
        try {
            session = getSession(sessionId);
        } catch (Exception e) {
            log.debug("停止 ADB 会话[{}]前查询会话失败：{}", sessionId, e.getMessage());
        }
        String phoneCode = session == null ? null : session.getPhoneCode();
        if (StrUtil.isBlank(phoneCode)) {
            log.warn("ADB 会话[{}]查不到所属云机，无法停止（可能已不存在）", sessionId);
            return session;
        }
        Object lock = createLocks.computeIfAbsent(phoneCode, key -> new Object());
        synchronized (lock) {
            try {
                CloudAdbCreateTaskResult accepted = cloudApiService.unwrap(cloudClient.stopAdbSessionTask(
                        CloudAdbPhoneCodesRequest.builder().phoneCodes(List.of(phoneCode)).build()));
                String taskId = extractTaskId(accepted, phoneCode);
                if (StrUtil.isBlank(taskId)) {
                    log.warn("云机[{}]停止 ADB 会话[{}]未被受理：{}", phoneCode, sessionId,
                            StrUtil.blankToDefault(rejectedReason(accepted, phoneCode), JSON.toJSONString(accepted)));
                    return session;
                }
                CloudTaskInfoItem info = CloudPlatformTaskAwaiter.awaitTask(
                        cloudClient, cloudApiService, taskId, controlTaskTimeoutMs, controlTaskPollMs);
                if (info == null || !CloudPlatformTaskAwaiter.isSuccess(info)) {
                    log.warn("云机[{}]停止 ADB 会话[{}]任务[{}]没有成功：{}", phoneCode, sessionId, taskId,
                            info == null ? "等待终态超时" : info.getMessage());
                }
            } catch (BusinessException e) {
                log.warn("云机[{}]停止 ADB 会话[{}]失败：{}", phoneCode, sessionId, e.getMessage());
            }
        }
        try {
            return getSession(sessionId);
        } catch (Exception e) {
            return session;
        }
    }

    /**
     * 滚动查询当前租户的 ADB 会话。
     *
     * @param phoneCode 云机业务编号，为空则不过滤
     * @return 全部会话
     */
    public List<CloudAdbSessionItem> listSessions(String phoneCode) {
        return cloudApiService.scrollAll(scroller -> cloudClient.queryAdbSessions(
                CloudAdbScrollRequest.builder().scroller(scroller).phoneCode(phoneCode).build()));
    }

    /**
     * 解析平台返回的时间。
     * <p>
     * 平台文档标注 RFC 3339（带时区偏移），实际响应可能是不带偏移的本地时间，
     * 两种格式都要能解析，解析不出来返回 null（按「无截止时间」处理）。
     *
     * @param value 平台返回的时间字符串
     * @return 时间点，解析失败为 null
     */
    public Instant parseTime(String value) {
        if (StrUtil.isBlank(value)) {
            return null;
        }
        try {
            return OffsetDateTime.parse(value).toInstant();
        } catch (DateTimeParseException ignored) {
            // 不带时区偏移，按平台时区解读
        }
        try {
            ZoneId zone = StrUtil.isBlank(timeZone) ? DEFAULT_ZONE : ZoneId.of(timeZone);
            return LocalDateTime.parse(value).atZone(zone).toInstant();
        } catch (Exception e) {
            log.warn("无法解析云平台返回的时间：[{}]", value);
            return null;
        }
    }
}

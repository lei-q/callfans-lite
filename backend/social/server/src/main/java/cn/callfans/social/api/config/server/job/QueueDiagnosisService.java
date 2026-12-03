package cn.callfans.social.api.config.server.job;

import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.mobile.server.impl.device.AiboxTraceRecorder;
import cn.callfans.social.api.config.api.dto.task.SystemTaskMessageDTO;
import cn.callfans.social.api.config.api.entities.SystemTaskLog;
import cn.callfans.social.api.config.api.enums.TaskQueueReasonEnum;
import cn.callfans.social.api.config.api.repository.SystemTaskLogRepository;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 排队诊断：把"为什么还没起来"写进任务的 AI 诊断日志（{@code ai_log}）。
 * <p>
 * 背景：任务一直显示"队列中"时，用户只能看到状态，看不到
 * <ul>
 *     <li>本次尝试开启的是哪个卡槽</li>
 *     <li>该卡槽当前被哪个设备 IP 占用</li>
 *     <li>下一次什么时候再试</li>
 * </ul>
 * 本组件在每次调度尝试（入队 / 扫描巡检）时追加一条记录，内容取自：
 * <ul>
 *     <li>{@code boardInflight:{nodeIp}}：当前占槽设备（{@link BoardQueueService#describeInflight}）</li>
 *     <li>{@code aibox:trace:device:{deviceId}}：盒子实况 + 开机/换机轨迹（{@link AiboxTraceRecorder}）</li>
 *     <li>设备快照：phoneSN / vmSN / 设备 IP / 槽位序号</li>
 * </ul>
 * 约束：诊断只用于观测，任何异常都吞掉只 warn，绝不影响调度主流程；
 * 同一任务 60 秒内最多写一条，避免排队期间把 {@code ai_log} 刷爆。
 *
 * @author everyBody
 */
@Slf4j
@Service
public class QueueDiagnosisService {

    /** 诊断节流 key 前缀：aibox:queueDiag:{logId} */
    private static final String THROTTLE_KEY_PREFIX = "aibox:queueDiag:";
    /** 同一任务两次诊断的最小间隔（秒） */
    private static final long THROTTLE_SECONDS = 60L;
    /** 扫描间隔（秒），用于展示"下次尝试时间" */
    private static final long SCAN_INTERVAL_SECONDS = 10L;
    /** 单条诊断文本最大长度，避免超长文本撑大 ai_log */
    private static final int MAX_TEXT_LENGTH = 1500;

    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm:ss");

    @Resource
    private BoardQueueService boardQueueService;

    @Resource
    private IMobileDeviceService mobileDeviceService;

    @Resource
    private SystemTaskLogRepository systemTaskLogRepository;

    @Resource
    private RedisTemplate<String, Object> redisTemplate;

    @Resource
    private AiboxTraceRecorder aiboxTraceRecorder;

    /**
     * 记录一次"排队中"诊断。
     *
     * @param nodeIp    板卡 IP
     * @param msg       排队中的任务消息
     * @param reason    本次未启动的原因
     * @param lastError 盒子最近一次拒绝的原始报文（可为空）
     */
    public void diagnoseQueued(String nodeIp, SystemTaskMessageDTO msg,
                               TaskQueueReasonEnum reason, String lastError) {
        diagnoseQueued(nodeIp, msg, reason, lastError, null);
    }

    /**
     * 记录一次"排队中"诊断，并带上板卡容量。
     * <p>调用方已算出容量时传入，诊断即可写成"板卡占槽 1/5 个"，避免出现
     * "只占 1 个却说槽位已满"这种自相矛盾的记录。
     *
     * @param capacity 板卡槽位容量，未知时传 null
     */
    public void diagnoseQueued(String nodeIp, SystemTaskMessageDTO msg,
                               TaskQueueReasonEnum reason, String lastError, Integer capacity) {
        if (msg == null) {
            return;
        }
        SystemTaskLog taskLog = msg.getSystemTaskLog();
        if (taskLog == null) {
            return;
        }
        Long logId = parseLogId(taskLog.getId());
        if (logId == null) {
            return;
        }
        try {
            if (!acquireThrottle(logId)) {
                return;
            }
            systemTaskLogRepository.appendAiLog(logId, buildText(nodeIp, msg, logId, reason, lastError, capacity));
        } catch (Exception e) {
            log.warn("写排队诊断日志失败(不影响调度), logId={}, nodeIp={}", logId, nodeIp, e);
        }
    }

    /** SystemTaskLog.id 是字符串主键，转 Long 失败时放弃诊断（只影响观测） */
    private static Long parseLogId(String id) {
        if (StrUtil.isBlank(id)) {
            return null;
        }
        try {
            return Long.valueOf(id);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 同一任务 60 秒内只写一条，避免排队期间刷爆 ai_log */
    private boolean acquireThrottle(Long logId) {
        Boolean acquired = redisTemplate.opsForValue()
                .setIfAbsent(THROTTLE_KEY_PREFIX + logId, "1", THROTTLE_SECONDS, TimeUnit.SECONDS);
        return Boolean.TRUE.equals(acquired);
    }

    private String buildText(String nodeIp, SystemTaskMessageDTO msg, Long logId,
                             TaskQueueReasonEnum reason, String lastError, Integer capacity) {
        MobileDevice device = resolveDevice(msg);
        long queueSize = safeQueueSize(nodeIp);
        int position = safePosition(nodeIp, logId);
        long inflight = safeInflight(nodeIp);
        String inflightDetail = describeInflight(nodeIp);

        StringBuilder sb = new StringBuilder(256);
        sb.append("【排队诊断】").append(LocalDateTime.now().format(TIME_FORMATTER));
        sb.append(" 本次未启动原因=").append(reason == null ? "-" : reason.getCode());
        sb.append("；本设备槽位=").append(describeDeviceSlot(device));
        sb.append("；板卡占槽 ").append(inflight);
        if (capacity != null && capacity > 0) {
            // 带上容量，避免"只占 1 个却报槽位已满"这种看不出问题的诊断
            sb.append("/").append(capacity);
        }
        sb.append(" 个")
                .append(StrUtil.isBlank(inflightDetail) ? "" : "，占用明细=" + inflightDetail);
        sb.append("；队列位置=").append(position <= 0 ? "-" : position + "/" + queueSize);
        String trace = describeRecentTrace(device);
        if (StrUtil.isNotBlank(trace)) {
            sb.append("；最近开机轨迹=").append(trace);
        }
        if (StrUtil.isNotBlank(lastError)) {
            sb.append("；盒子报错=").append(StrUtil.maxLength(lastError, 300));
        }
        sb.append("；下次尝试=").append(LocalDateTime.now().plusSeconds(SCAN_INTERVAL_SECONDS).format(TIME_FORMATTER))
                .append("（每 ").append(SCAN_INTERVAL_SECONDS).append(" 秒扫描；槽位释放时立即唤醒）");
        return StrUtil.maxLength(sb.toString(), MAX_TEXT_LENGTH);
    }

    private MobileDevice resolveDevice(SystemTaskMessageDTO msg) {
        try {
            return msg.getDeviceId() == null ? null : mobileDeviceService.getById(msg.getDeviceId());
        } catch (Exception e) {
            log.warn("排队诊断读取设备失败, deviceId={}", msg.getDeviceId(), e);
            return null;
        }
    }

    private String describeDeviceSlot(MobileDevice device) {
        if (device == null) {
            return "-";
        }
        return "phoneSN=" + safeValue(device.getConIdx())
                + "/vmSN=" + safeValue(device.getDeviceCode())
                + "/槽位=" + safeValue(device.getDeviceIdx())
                + "/ip=" + safeValue(device.getDeviceIp());
    }

    /**
     * 取最近 3 条开机/换机轨迹，压成一行；轨迹里已含
     * {@code slots=vm1<-phone58/ip(RUNNING), ...} 的卡槽占用实况。
     */
    private String describeRecentTrace(MobileDevice device) {
        if (device == null || device.getId() == null) {
            return null;
        }
        List<String> lines = aiboxTraceRecorder.recentForDevice(String.valueOf(device.getId()), 3);
        if (lines == null || lines.isEmpty()) {
            return null;
        }
        return String.join(" ⟶ ", lines);
    }

    private long safeQueueSize(String nodeIp) {
        try {
            return boardQueueService.queueSize(nodeIp);
        } catch (Exception e) {
            return 0L;
        }
    }

    private int safePosition(String nodeIp, Long logId) {
        try {
            return boardQueueService.positionOf(nodeIp, logId);
        } catch (Exception e) {
            return 0;
        }
    }

    private long safeInflight(String nodeIp) {
        try {
            return boardQueueService.inflightCount(nodeIp);
        } catch (Exception e) {
            return 0L;
        }
    }

    private String describeInflight(String nodeIp) {
        try {
            return boardQueueService.describeInflight(nodeIp);
        } catch (Exception e) {
            return null;
        }
    }

    private static String safeValue(Object value) {
        return value == null ? "-" : String.valueOf(value);
    }
}

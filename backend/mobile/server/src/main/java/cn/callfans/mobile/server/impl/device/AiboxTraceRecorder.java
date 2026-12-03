package cn.callfans.mobile.server.impl.device;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * AIBOX 开机 / 换机轨迹记录器（仅 Redis，不改表、不改状态机）。
 * <p>
 * 背景：开机和换机牵扯盒子实况、分布式锁、Redis 忙闲占位、DB 快照四份数据，
 * 出问题时只能从散落的多行日志里人工拼时间线，很难回答"这次为什么排队 / 为什么关了别人"。
 * 本组件在关键分支各记一条带耗时和判定依据的轨迹，按设备与按盒子分别落 Redis List：
 * <pre>
 * aibox:trace:device:{deviceId}   —— 单台设备的完整开机/换机时间线（保留 3 天，最多 200 条）
 * aibox:trace:node:{nodeIp}      —— 同一盒子上所有设备的交错时间线（保留 1 天，最多 500 条）
 * </pre>
 * 查看方式：
 * <pre>
 * redis-cli LRANGE aibox:trace:device:123 0 49
 * redis-cli LRANGE aibox:trace:node:172.25.0.55 0 99
 * </pre>
 * 约束：
 * <ul>
 *     <li>仅用于观测：任何 Redis 异常都吞掉只 warn，绝不影响开机/换机主流程</li>
 *     <li>轨迹内容以 {@code key=value} 平铺，一行一条，方便 redis-cli 直接阅读</li>
 *     <li>上下文绑定线程（ThreadLocal），由 {@code acquireDeviceSlot} 开启并在 finally 清理</li>
 * </ul>
 */
@Slf4j
@Component
public class AiboxTraceRecorder {

    /* ==================== 阶段常量 ==================== */
    public static final String STAGE_ACQUIRE_BEGIN = "ACQUIRE_BEGIN";
    public static final String STAGE_ACQUIRE_END = "ACQUIRE_END";
    public static final String STAGE_BOX_SNAPSHOT = "BOX_SNAPSHOT";
    public static final String STAGE_SELF_RUNNING = "SELF_RUNNING";
    public static final String STAGE_CAPACITY = "CAPACITY";
    public static final String STAGE_START_ATTEMPT = "START_ATTEMPT";
    public static final String STAGE_START_REJECT = "START_REJECT";
    public static final String STAGE_START_ADOPTED = "START_ADOPTED";
    public static final String STAGE_START_OK = "START_OK";
    public static final String STAGE_SWITCH_START = "SWITCH_START";
    public static final String STAGE_SWITCH_EVICT = "SWITCH_EVICT";
    public static final String STAGE_SWITCH_OK = "SWITCH_OK";
    public static final String STAGE_SWITCH_FAIL = "SWITCH_FAIL";
    public static final String STAGE_SWAP_START = "SWAP_START";
    public static final String STAGE_SWAP_SKIP = "SWAP_SKIP";
    public static final String STAGE_SWAP_EVICT = "SWAP_EVICT";
    public static final String STAGE_SWAP_OK = "SWAP_OK";
    public static final String STAGE_SWAP_FAIL = "SWAP_FAIL";
    public static final String STAGE_ROLLBACK = "ROLLBACK";
    public static final String STAGE_QUEUE = "QUEUE";
    public static final String STAGE_FAILURE = "FAILURE";
    public static final String STAGE_POWER_ON_REQ = "POWER_ON_REQ";
    public static final String STAGE_POWER_ON_OK = "POWER_ON_OK";
    public static final String STAGE_POWER_ON_FAIL = "POWER_ON_FAIL";
    public static final String STAGE_POWER_ON_TIMEOUT = "POWER_ON_TIMEOUT";
    public static final String STAGE_POWER_ON_BOX_BUSY = "POWER_ON_BOX_BUSY";
    public static final String STAGE_POWER_OFF_REQ = "POWER_OFF_REQ";
    public static final String STAGE_POWER_OFF_OK = "POWER_OFF_OK";
    public static final String STAGE_POWER_OFF_FAIL = "POWER_OFF_FAIL";

    /* ==================== 结果常量 ==================== */
    public static final String RESULT_INFO = "INFO";
    public static final String RESULT_OK = "OK";
    public static final String RESULT_FAIL = "FAIL";
    public static final String RESULT_QUEUE = "QUEUE";
    public static final String RESULT_SKIP = "SKIP";

    /** 单设备最多保留的轨迹条数 */
    private static final int DEVICE_MAX_ENTRIES = 200;
    /** 单盒子最多保留的轨迹条数 */
    private static final int NODE_MAX_ENTRIES = 500;
    /** 单设备轨迹保留时长 */
    private static final long DEVICE_TTL_SECONDS = TimeUnit.DAYS.toSeconds(3);
    /** 单盒子轨迹保留时长 */
    private static final long NODE_TTL_SECONDS = TimeUnit.DAYS.toSeconds(1);
    private static final String DEVICE_KEY_PREFIX = "aibox:trace:device:";
    private static final String NODE_KEY_PREFIX = "aibox:trace:node:";
    private static final int MAX_DETAIL_LENGTH = 800;
    private static final DateTimeFormatter TIME_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    private final ThreadLocal<TraceContext> current = new ThreadLocal<>();

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    /**
     * 开启一次抢占轨迹，绑定到当前线程。
     *
     * @param deviceId 设备 ID
     * @param deviceIp 设备 IP（可为空，新设备尚未开机时天然为空）
     * @param phoneSN  盒子侧 phoneSN（conIdx）
     * @param nodeIp   盒子 IP
     * @return 轨迹上下文（调用方无需使用，结束时 {@link #clear()} 即可）
     */
    public TraceContext begin(String deviceId, String deviceIp, Integer phoneSN, String nodeIp) {
        TraceContext ctx = new TraceContext(UUID.randomUUID().toString().substring(0, 8),
                deviceId, nodeIp, System.currentTimeMillis());
        current.set(ctx);
        record(ctx, STAGE_ACQUIRE_BEGIN, RESULT_INFO,
                "dbIp=" + safe(deviceIp) + ", phoneSN=" + safe(phoneSN) + ", nodeIp=" + safe(nodeIp));
        return ctx;
    }

    /**
     * 在当前线程的轨迹上记一条；没有上下文时静默忽略。
     *
     * @param stage  阶段，见本类 {@code STAGE_*} 常量
     * @param result 结果：INFO/OK/FAIL/QUEUE/SKIP
     * @param detail 判定依据（key=value 平铺，可为 null）
     */
    public void record(String stage, String result, String detail) {
        TraceContext ctx = current.get();
        if (ctx == null) {
            return;
        }
        record(ctx, stage, result, detail);
    }

    /**
     * 结束轨迹（记录总耗时与最终结果）。
     */
    public void end(String result, String detail) {
        record(STAGE_ACQUIRE_END, result, detail);
    }

    /**
     * 解除当前线程的轨迹绑定，必须在 finally 里调用。
     */
    public void clear() {
        current.remove();
    }

    /**
     * 读取某台设备最近的轨迹（按时间正序返回，最新一条在最后）。
     * <p>
     * 供调度侧把"卡槽被谁占用 / 上次为什么没起来"同步到任务 AI 诊断日志，
     * 让用户在前端直接看到排队原因。只读，任何异常降级为空列表。
     *
     * @param deviceId 设备 ID
     * @param count    最多读取条数
     * @return 轨迹行，时间正序
     */
    public List<String> recentForDevice(String deviceId, int count) {
        if (deviceId == null || deviceId.isBlank() || count <= 0) {
            return Collections.emptyList();
        }
        try {
            List<String> newestFirst = stringRedisTemplate.opsForList()
                    .range(DEVICE_KEY_PREFIX + deviceId, 0, count - 1L);
            if (newestFirst == null || newestFirst.isEmpty()) {
                return Collections.emptyList();
            }
            List<String> ordered = new ArrayList<>(newestFirst);
            // leftPush 写入，读出是倒序，反转成时间正序便于阅读
            Collections.reverse(ordered);
            return ordered;
        } catch (Exception e) {
            log.warn("读取 AIBOX 轨迹失败(不影响主流程), deviceId={}", deviceId, e);
            return Collections.emptyList();
        }
    }

    private void record(TraceContext ctx, String stage, String result, String detail) {
        long now = System.currentTimeMillis();
        long deltaMs = Math.max(0L, now - ctx.lastMillis);
        ctx.lastMillis = now;
        long elapsedMs = Math.max(0L, now - ctx.startMillis);
        String safeDetail = sanitize(detail);
        String line = LocalDateTime.now().format(TIME_FORMATTER)
                + " [trace=" + ctx.traceId + "] +" + elapsedMs + "ms(d" + deltaMs + "ms)"
                + " | " + stage + " | " + result
                + (safeDetail.isEmpty() ? "" : " | " + safeDetail);
        // 固定前缀便于 grep：grep '\[AIBOX-TRACE\]\[abc123\]'
        log.info("[AIBOX-TRACE][{}][dev={}][node={}] {} {} +{}ms | {}",
                ctx.traceId, ctx.deviceId, ctx.nodeIp, stage, result, elapsedMs, safeDetail);
        writeRedis(ctx, line);
    }

    private void writeRedis(TraceContext ctx, String line) {
        try {
            String deviceKey = DEVICE_KEY_PREFIX + ctx.deviceId;
            stringRedisTemplate.opsForList().leftPush(deviceKey, line);
            stringRedisTemplate.opsForList().trim(deviceKey, 0, DEVICE_MAX_ENTRIES - 1L);
            stringRedisTemplate.expire(deviceKey, DEVICE_TTL_SECONDS, TimeUnit.SECONDS);
            if (ctx.nodeIp != null && !ctx.nodeIp.isBlank()) {
                String nodeKey = NODE_KEY_PREFIX + ctx.nodeIp;
                stringRedisTemplate.opsForList().leftPush(nodeKey, line);
                stringRedisTemplate.opsForList().trim(nodeKey, 0, NODE_MAX_ENTRIES - 1L);
                stringRedisTemplate.expire(nodeKey, NODE_TTL_SECONDS, TimeUnit.SECONDS);
            }
        } catch (Exception e) {
            // 轨迹仅用于观测，Redis 抖动不能影响开机/换机
            log.warn("写 AIBOX 轨迹失败(不影响主流程), traceId={}, deviceId={}, nodeIp={}",
                    ctx.traceId, ctx.deviceId, ctx.nodeIp, e);
        }
    }

    private static String sanitize(String detail) {
        if (detail == null) {
            return "";
        }
        String text = detail.replace('\r', ' ').replace('\n', ' ').trim();
        return text.length() > MAX_DETAIL_LENGTH ? text.substring(0, MAX_DETAIL_LENGTH) + "..." : text;
    }

    private static String safe(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    /**
     * 一次抢占的轨迹上下文。
     */
    public static final class TraceContext {
        private final String traceId;
        private final String deviceId;
        private final String nodeIp;
        private final long startMillis;
        private long lastMillis;

        TraceContext(String traceId, String deviceId, String nodeIp, long startMillis) {
            this.traceId = traceId;
            this.deviceId = deviceId;
            this.nodeIp = nodeIp;
            this.startMillis = startMillis;
            this.lastMillis = startMillis;
        }
    }
}
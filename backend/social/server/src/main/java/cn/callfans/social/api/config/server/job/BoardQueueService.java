package cn.callfans.social.api.config.server.job;

import cn.callfans.social.api.config.api.dto.task.SystemTaskMessageDTO;
import cn.callfans.social.api.config.api.entities.SystemTaskLog;
import cn.callfans.social.api.config.api.enums.ScriptPriorityEnum;
import cn.callfans.social.api.config.api.enums.TaskQueueReasonEnum;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.Resource;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.connection.DataType;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.ZSetOperations.TypedTuple;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * 板卡优先级队列服务。
 * <p>
 * 以板卡 {@code nodeIp} 为维度维护排队任务，槽位释放时优先唤醒高优先级任务，
 * 同一优先级内按入队先后顺序（FIFO）执行。
 * <p>
 * Redis 结构：
 * <ul>
 *   <li>{@code boardQueue:{nodeIp}}：ZSet，元素为 {@link SystemTaskMessageDTO}，
 *       score = 优先级(1~7) * 1e13 + 入队毫秒；score 越小越先出队</li>
 *   <li>{@code boardInflight:{nodeIp}}：Hash，{@code deviceIp -> markedAtMillis|logId}，当前占槽设备
 *       （带占槽时间，超过阈值未释放的视为僵尸记录，不计入占槽数）</li>
 *   <li>{@code taskQueueMeta:{logId}}：Hash，排队元信息（reason / since / nodeIp / latestStart）</li>
 * </ul>
 *
 * @author everyBody
 */
@Slf4j
@Service
public class BoardQueueService {

    public static final String BOARD_QUEUE_KEY_PREFIX = "boardQueue:";

    /**
     * 优先级分数区间。score = 优先级 * 1e13 + 入队毫秒，
     * 保证高优先级一定排在前、同优先级按时间先后；1e13 远大于毫秒时间戳（约 1.7e12）。
     */
    private static final long PRIORITY_SCORE_BAND = 10_000_000_000_000L;
    public static final String BOARD_INFLIGHT_KEY_PREFIX = "boardInflight:";
    public static final String TASK_QUEUE_META_KEY_PREFIX = "taskQueueMeta:";

    /** 排队兜底超时时长（分钟），默认 60 */
    @Value("${callfans.task.queue.deadline-minutes:60}")
    private int deadlineMinutes;

    /**
     * 占槽记录（inflight）的僵尸阈值（分钟），默认 180。
     * <p>
     * 正常任务的占槽记录会在任务终态/取消时清除；超过此阈值仍未清除的记录视为泄漏
     * （典型场景：开机换 IP 后旧 IP 字段无人清理），不再计入占槽数并顺手清掉，
     * 避免累计到容量上限后整块板卡永远无法准入。
     */
    @Value("${callfans.task.inflight-stale-minutes:180}")
    private int inflightStaleMinutes;

    /** inflight value 分隔符：{@code markedAtMillis|logId} */
    private static final String INFLIGHT_SEP = "|";

    @Resource
    private RedisTemplate<String, Object> redisTemplate;

    // ==================== 入队 ====================

    /**
     * 入队。先按 logId 去重再 RPUSH，保证同一任务不会重复入队。
     */
    public void enqueue(String nodeIp, SystemTaskMessageDTO msg, TaskQueueReasonEnum reason) {
        enqueue(nodeIp, msg, reason, null);
    }

    /**
     * 入队，并记录盒子最近一次拒绝的原始报文（供排队提示与排障）。
     */
    public void enqueue(String nodeIp, SystemTaskMessageDTO msg, TaskQueueReasonEnum reason, String lastError) {
        if (StrUtil.isBlank(nodeIp) || msg == null) {
            return;
        }
        Long logId = extractLogId(msg);
        if (logId == null) {
            log.warn("[board-queue enqueue] logId 为空, 跳过入队, nodeIp={}", nodeIp);
            return;
        }
        // 去重：先移除已存在的同 logId 元素
        remove(nodeIp, logId);
        String queueKey = BOARD_QUEUE_KEY_PREFIX + nodeIp;
        long now = System.currentTimeMillis();
        int priority = resolvePriority(msg);
        redisTemplate.opsForZSet().add(queueKey, msg, scoreOf(priority, now));
        writeMeta(logId, nodeIp, reason, now, lastError);
        log.info("[board-queue enqueue] logId={}, nodeIp={}, priority={}, reason={}, queueSize={}, 兜底超时={}min, 最晚启动={}, 盒子报错={}",
                logId, nodeIp, priority, reason.getCode(), queueSize(nodeIp), deadlineMinutes,
                formatEpoch(now + deadlineMinutes * 60_000L), StrUtil.blankToDefault(lastError, "-"));
    }

    private void writeMeta(Long logId, String nodeIp, TaskQueueReasonEnum reason, long now, String lastError) {
        String metaKey = TASK_QUEUE_META_KEY_PREFIX + logId;
        redisTemplate.opsForHash().put(metaKey, "reason", reason.getCode());
        redisTemplate.opsForHash().put(metaKey, "nodeIp", nodeIp);
        redisTemplate.opsForHash().put(metaKey, "since", String.valueOf(now));
        redisTemplate.opsForHash().put(metaKey, "latestStart", String.valueOf(now + deadlineMinutes * 60_000L));
        if (StrUtil.isBlank(lastError)) {
            // 本次没有盒子报错时清掉旧值，避免排队提示展示过期的失败原因
            redisTemplate.opsForHash().delete(metaKey, "lastError");
        } else {
            redisTemplate.opsForHash().put(metaKey, "lastError", StrUtil.maxLength(lastError, 1000));
        }
        redisTemplate.expire(metaKey, 7, TimeUnit.DAYS);
    }

    // ==================== 出队 ====================

    /**
     * 取出当前分数最小（即最高优先级、同优先级最早入队）的任务。
     */
    public SystemTaskMessageDTO poll(String nodeIp) {
        if (StrUtil.isBlank(nodeIp)) return null;
        TypedTuple<Object> tuple = redisTemplate.opsForZSet().popMin(BOARD_QUEUE_KEY_PREFIX + nodeIp);
        if (tuple == null) return null;
        Object raw = tuple.getValue();
        if (raw instanceof SystemTaskMessageDTO) {
            return (SystemTaskMessageDTO) raw;
        }
        log.warn("[board-queue pop] 元素类型不匹配, raw={}", raw);
        return null;
    }

    /**
     * 出队失败时把元素放回本优先级队首：不越过更高优先级任务，但优先于同优先级其它任务。
     */
    public void requeueHead(String nodeIp, SystemTaskMessageDTO msg) {
        if (StrUtil.isBlank(nodeIp) || msg == null) return;
        Long logId = extractLogId(msg);
        boolean hasMeta = logId != null
                && Boolean.TRUE.equals(redisTemplate.hasKey(TASK_QUEUE_META_KEY_PREFIX + logId));
        if (logId != null) {
            // 只摘元素、保留 taskQueueMeta：任务仍在排队，排队原因/盒子报错要一直在
            removeFromQueue(nodeIp, logId);
        }
        int priority = resolvePriority(msg);
        redisTemplate.opsForZSet().add(BOARD_QUEUE_KEY_PREFIX + nodeIp, msg, headScoreOf(priority));
        log.info("[board-queue requeue] logId={}, nodeIp={}, priority={}, 已放回本优先级队首, queueSize={}, 占槽={}, 占槽明细={}, meta存在={}",
                logId, nodeIp, priority, queueSize(nodeIp), inflightCount(nodeIp), describeInflight(nodeIp), hasMeta);
    }

    /**
     * 出队后执行失败时把元素放到队尾。
     * <p>
     * 放回队首会让"某台设备本身起不来"的任务一直占着队首，把同一板卡上其它可执行的任务
     * 全部饿死（每次扫描都只消耗到它）。移到队尾后其它任务能先跑，它等下一轮再试。
     * 与 {@link #remove} 不同，这里<b>保留</b> {@code taskQueueMeta}：任务仍在排队，排队信息不能丢。
     */
    public void requeueTail(String nodeIp, SystemTaskMessageDTO msg) {
        if (StrUtil.isBlank(nodeIp) || msg == null) return;
        Long logId = extractLogId(msg);
        removeFromQueue(nodeIp, logId);
        int priority = resolvePriority(msg);
        redisTemplate.opsForZSet().add(
                BOARD_QUEUE_KEY_PREFIX + nodeIp, msg, scoreOf(priority, System.currentTimeMillis()));
        log.info("[board-queue requeue-tail] logId={}, nodeIp={}, priority={}, 已移到本优先级队尾, queueSize={}, 占槽明细={}",
                logId, nodeIp, priority, queueSize(nodeIp), describeInflight(nodeIp));
    }

    // ==================== 派发窗口 ====================

    /**
     * 派发窗口：ZSet，member = nodeIp，score = 窗口到期毫秒。
     * <p>
     * 任务入队后不立刻派发，而是开一个短窗口收集同一批到达的任务，到期后统一按优先级出队，
     * 解决"最先到达的任务直接抢占空闲设备、绕过优先级"的问题。
     * key 不含冒号，不会被 {@link #migrateLegacyBoardQueueLists()} 的 {@code boardQueue:*} 扫描命中。
     */
    public static final String DISPATCH_HOLD_KEY = "boardDispatchHold";

    /**
     * 开启/延长板卡的派发窗口：每次有新任务入队都刷新到期时间，窗口从最后一个任务到达开始算。
     *
     * @param windowMillis 窗口时长（毫秒），非正数表示不开窗口
     */
    public void holdDispatch(String nodeIp, long windowMillis) {
        if (StrUtil.isBlank(nodeIp) || windowMillis <= 0) {
            return;
        }
        redisTemplate.opsForZSet().add(DISPATCH_HOLD_KEY, nodeIp, System.currentTimeMillis() + windowMillis);
    }

    /**
     * 该板卡是否仍在派发窗口内。窗口内不允许派发：
     * 否则"槽位先释放、高优先级任务后到"时，低优先级任务会被当场放行。
     */
    public boolean isDispatchHeld(String nodeIp) {
        if (StrUtil.isBlank(nodeIp)) {
            return false;
        }
        Double expireAt = redisTemplate.opsForZSet().score(DISPATCH_HOLD_KEY, nodeIp);
        return expireAt != null && expireAt > System.currentTimeMillis();
    }

    /**
     * 取出已到期的派发窗口并清除。
     * <p>
     * 先删除再返回：同一板卡的同一个窗口只会被一个调用方拿到，避免多实例重复派发。
     */
    public List<String> takeDueDispatchHolds() {
        Set<Object> due = redisTemplate.opsForZSet()
                .rangeByScore(DISPATCH_HOLD_KEY, 0, System.currentTimeMillis());
        if (due == null || due.isEmpty()) {
            return new ArrayList<>();
        }
        List<String> nodeIps = new ArrayList<>();
        for (Object member : due) {
            if (!(member instanceof String)) {
                continue;
            }
            Long removed = redisTemplate.opsForZSet().remove(DISPATCH_HOLD_KEY, member);
            if (removed != null && removed > 0) {
                nodeIps.add((String) member);
            }
        }
        return nodeIps;
    }

    // ==================== 移除 ====================

    /**
     * 任务被取消 / 终态时从队列中移除。
     */
    public void remove(String nodeIp, Long logId) {
        if (StrUtil.isBlank(nodeIp) || logId == null) return;
        removeFromQueue(nodeIp, logId);
        redisTemplate.delete(TASK_QUEUE_META_KEY_PREFIX + logId);
    }

    /** 只从队列里摘掉元素，保留 {@code taskQueueMeta}（任务仍排队时元信息不能丢） */
    private void removeFromQueue(String nodeIp, Long logId) {
        if (StrUtil.isBlank(nodeIp) || logId == null) return;
        String queueKey = BOARD_QUEUE_KEY_PREFIX + nodeIp;
        Set<Object> all = redisTemplate.opsForZSet().range(queueKey, 0, -1);
        if (all == null) return;
        for (Object raw : all) {
            if (raw instanceof SystemTaskMessageDTO) {
                SystemTaskMessageDTO m = (SystemTaskMessageDTO) raw;
                if (logId.equals(extractLogId(m))) {
                    redisTemplate.opsForZSet().remove(queueKey, raw);
                    break;
                }
            }
        }
    }

    public void clearMeta(Long logId) {
        if (logId != null) {
            redisTemplate.delete(TASK_QUEUE_META_KEY_PREFIX + logId);
        }
    }

    // ==================== 槽位占用 ====================

    public void markInflight(String nodeIp, String deviceIp, Long logId) {
        if (StrUtil.isBlank(nodeIp) || StrUtil.isBlank(deviceIp)) return;
        // value 带占槽时间戳，供 inflightCount 判定僵尸记录
        long now = System.currentTimeMillis();
        String value = now + INFLIGHT_SEP + (logId == null ? "" : String.valueOf(logId));
        redisTemplate.opsForHash().put(BOARD_INFLIGHT_KEY_PREFIX + nodeIp, deviceIp, value);
        log.info("[board-inflight] 占槽, nodeIp={}, deviceIp={}, logId={}, 占槽时间={}, 占槽明细={}",
                nodeIp, deviceIp, logId == null ? "-" : logId, formatEpoch(now), describeInflight(nodeIp));
    }

    /**
     * 设备 IP 变化时平移占槽记录（AIBOX 开机后容器 IP 会变）。
     * <p>
     * 准入预占用的是<b>开机前</b> IP，而 RPA 回调释放用的是<b>开机后</b> IP。
     * 不平移就会留下永远清不掉的旧 IP 字段，累计到容量上限后该板卡所有排队任务
     * 既无法准入也无法被唤醒。
     */
    public void migrateInflight(String nodeIp, String oldDeviceIp, String newDeviceIp) {
        if (StrUtil.isBlank(nodeIp) || StrUtil.isBlank(oldDeviceIp) || StrUtil.isBlank(newDeviceIp)
                || oldDeviceIp.equals(newDeviceIp)) {
            return;
        }
        String key = BOARD_INFLIGHT_KEY_PREFIX + nodeIp;
        Object oldValue = redisTemplate.opsForHash().get(key, oldDeviceIp);
        if (oldValue == null) {
            // 准入预占必然写过旧 IP，这里没命中说明记录已被清理，打印现场便于对照
            log.warn("[board-inflight] 换 IP 平移未命中(旧 IP 无占槽记录), nodeIp={}, oldDeviceIp={}, newDeviceIp={}, 当前占槽明细={}",
                    nodeIp, oldDeviceIp, newDeviceIp, describeInflight(nodeIp));
            return;
        }
        // 保留原始占槽时间，避免僵尸记录靠换 IP 无限续命
        String value = oldValue.toString();
        if (parseMarkedAt(value) == null) {
            value = System.currentTimeMillis() + INFLIGHT_SEP;
        }
        redisTemplate.opsForHash().put(key, newDeviceIp, value);
        redisTemplate.opsForHash().delete(key, oldDeviceIp);
        log.info("[board-inflight] 占槽记录随 IP 平移, nodeIp={}, oldDeviceIp={}, newDeviceIp={}, 记录值={}, 平移后明细={}",
                nodeIp, oldDeviceIp, newDeviceIp, value, describeInflight(nodeIp));
    }

    public void clearInflight(String nodeIp, String deviceIp) {
        if (StrUtil.isBlank(nodeIp) || StrUtil.isBlank(deviceIp)) return;
        String key = BOARD_INFLIGHT_KEY_PREFIX + nodeIp;
        Object removed = redisTemplate.opsForHash().get(key, deviceIp);
        if (removed == null) {
            // 没有对应记录也要留痕：典型泄漏就是"用新 IP 去清旧 IP"，这里能直接看出来
            log.info("[board-inflight] 清理占槽未命中(该 IP 无占槽记录), nodeIp={}, deviceIp={}, 前占槽明细={}",
                    nodeIp, deviceIp, describeInflight(nodeIp));
            return;
        }
        redisTemplate.opsForHash().delete(key, deviceIp);
        log.info("[board-inflight] 清理占槽, nodeIp={}, deviceIp={}, 原记录={}, 清理后明细={}",
                nodeIp, deviceIp, removed, describeInflight(nodeIp));
    }

    /**
     * 幂等清理占槽：无记录时静默返回 false。
     * <p>
     * 供"入队 / 异常兜底"这类高频且大部分时候本就没有占槽记录的路径使用，
     * 避免每轮都刷一条"清理占槽未命中"，同时保证占槽记录不会随任务回队而泄漏。
     *
     * @return true 表示确实清掉了一条占槽记录
     */
    public boolean clearInflightIfPresent(String nodeIp, String deviceIp) {
        if (StrUtil.isBlank(nodeIp) || StrUtil.isBlank(deviceIp)) return false;
        Long removed = redisTemplate.opsForHash().delete(BOARD_INFLIGHT_KEY_PREFIX + nodeIp, deviceIp);
        if (removed == null || removed <= 0) {
            return false;
        }
        log.info("[board-inflight] 入队前清理占槽, nodeIp={}, deviceIp={}, 清理后明细={}",
                nodeIp, deviceIp, describeInflight(nodeIp));
        return true;
    }

    /**
     * 清理"盒子实况已无运行容器、但占槽记录还在"的虚占条目。
     * <p>
     * 准入只看 {@link #inflightCount} 计数，而这个计数靠"开机后换 IP 平移 + 任务终态释放"维护，
     * 任何一次平移或释放丢失都会留下清不掉的条目（僵尸阈值默认 180 分钟）——
     * 这段时间内该板卡明明有空闲卡槽，任务却一律排队。盒子实况才是权威：
     * 实况里没有的 IP 且存活时间已超过 {@code minAgeMillis}，就判为虚占并清掉。
     *
     * @param runningDeviceIps 盒子实况中处于 RUNNING/Up 的设备 IP 集合
     * @param minAgeMillis     最小存活时长：刚预占的记录要留给开机用（start 到 info 追平有延迟），
     *                         只清真正的僵尸，避免误清正在启动的任务
     * @return 清理的条目数
     */
    public int clearInflightNotRunning(String nodeIp, Set<String> runningDeviceIps, long minAgeMillis) {
        if (StrUtil.isBlank(nodeIp) || runningDeviceIps == null) return 0;
        String key = BOARD_INFLIGHT_KEY_PREFIX + nodeIp;
        Map<Object, Object> entries = redisTemplate.opsForHash().entries(key);
        if (entries == null || entries.isEmpty()) return 0;
        long now = System.currentTimeMillis();
        List<Object> staleFields = new ArrayList<>();
        for (Map.Entry<Object, Object> entry : entries.entrySet()) {
            String deviceIp = entry.getKey() == null ? null : entry.getKey().toString();
            if (deviceIp == null || runningDeviceIps.contains(deviceIp)) continue;
            Long markedAt = parseMarkedAt(entry.getValue());
            if (markedAt != null && now - markedAt < minAgeMillis) continue;
            staleFields.add(entry.getKey());
        }
        if (staleFields.isEmpty()) return 0;
        String detailBefore = describeInflight(entries, now);
        redisTemplate.opsForHash().delete(key, staleFields.toArray());
        log.warn("[board-inflight] 盒子实况无该设备运行, 清理虚占记录, nodeIp={}, cleared={}, 清理前明细={}, 剩余明细={}",
                nodeIp, staleFields, detailBefore, describeInflight(nodeIp));
        return staleFields.size();
    }

    /**
     * 当前占槽数（只统计未过期的记录）。
     * <p>
     * 超过 {@code callfans.task.inflight-stale-minutes}（默认 180 分钟）的记录视为僵尸，
     * 不计入占槽数并顺手删除；旧版本无时间戳的历史记录同样按僵尸处理——
     * 误清最多导致一次开机被盒子拒绝后重新排队，而漏清会让整块板卡永久无法准入。
     */
    public long inflightCount(String nodeIp) {
        if (StrUtil.isBlank(nodeIp)) return 0;
        String key = BOARD_INFLIGHT_KEY_PREFIX + nodeIp;
        Map<Object, Object> entries = redisTemplate.opsForHash().entries(key);
        if (entries == null || entries.isEmpty()) return 0;
        long now = System.currentTimeMillis();
        long staleMillis = Math.max(1, inflightStaleMinutes) * 60_000L;
        long count = 0;
        List<Object> staleFields = new ArrayList<>();
        for (Map.Entry<Object, Object> entry : entries.entrySet()) {
            Long markedAt = parseMarkedAt(entry.getValue());
            if (markedAt == null || now - markedAt > staleMillis) {
                staleFields.add(entry.getKey());
                continue;
            }
            count++;
        }
        if (!staleFields.isEmpty()) {
            // 清理前的完整现场一起打出来，便于回溯这些记录是哪次开机留下的
            String detailBefore = describeInflight(entries, now);
            redisTemplate.opsForHash().delete(key, staleFields.toArray());
            log.warn("[board-inflight] 清理僵尸占槽记录, nodeIp={}, staleFields={}, 清理前明细={}, 剩余占槽={}, 剩余明细={}",
                    nodeIp, staleFields, detailBefore, count, describeInflight(nodeIp));
        }
        return count;
    }

    /**
     * 占槽明细（每次实时查 Redis），格式：{@code [1.2.3.4{logId=123, 已占=5min}, ...]}。
     * <p>
     * 出现「盒子有空槽但任务进不去」时，看这条日志就能知道是哪些 IP 占着槽、占了多久。
     */
    public String describeInflight(String nodeIp) {
        if (StrUtil.isBlank(nodeIp)) return "[]";
        Map<Object, Object> entries = redisTemplate.opsForHash()
                .entries(BOARD_INFLIGHT_KEY_PREFIX + nodeIp);
        return describeInflight(entries, System.currentTimeMillis());
    }

    private static String describeInflight(Map<Object, Object> entries, long now) {
        if (entries == null || entries.isEmpty()) return "[]";
        StringBuilder sb = new StringBuilder("[");
        boolean first = true;
        for (Map.Entry<Object, Object> entry : entries.entrySet()) {
            if (!first) sb.append(", ");
            first = false;
            String text = entry.getValue() == null ? "" : entry.getValue().toString();
            int idx = text.indexOf(INFLIGHT_SEP);
            String logId = idx >= 0 ? text.substring(idx + 1) : "";
            Long markedAt = parseMarkedAt(text);
            sb.append(entry.getKey())
                    .append("{logId=").append(StrUtil.isBlank(logId) ? "-" : logId)
                    .append(", 已占=").append(markedAt == null ? "未知(旧格式)" : (now - markedAt) / 60_000L + "min")
                    .append('}');
        }
        return sb.append(']').toString();
    }

    /** 毫秒时间戳转可读时间，仅用于日志 */
    private static String formatEpoch(long millis) {
        return Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDateTime().toString();
    }

    /** 解析 inflight value 中的占槽时间戳；无时间戳（历史格式）返回 null */
    private static Long parseMarkedAt(Object value) {
        if (value == null) return null;
        String text = value.toString();
        int idx = text.indexOf(INFLIGHT_SEP);
        if (idx <= 0) return null;
        return parseLong(text.substring(0, idx));
    }

    // ==================== 查询 ====================

    public long queueSize(String nodeIp) {
        if (StrUtil.isBlank(nodeIp)) return 0;
        Long size = redisTemplate.opsForZSet().size(BOARD_QUEUE_KEY_PREFIX + nodeIp);
        return size == null ? 0 : size;
    }

    /**
     * 查看下一个将要执行的任务（最高优先级、同优先级最早入队），不消费。
     */
    public SystemTaskMessageDTO peek(String nodeIp) {
        if (StrUtil.isBlank(nodeIp)) return null;
        Set<TypedTuple<Object>> tuples = redisTemplate.opsForZSet()
                .rangeWithScores(BOARD_QUEUE_KEY_PREFIX + nodeIp, 0, 0);
        if (tuples == null || tuples.isEmpty()) return null;
        Object raw = tuples.iterator().next().getValue();
        return raw instanceof SystemTaskMessageDTO ? (SystemTaskMessageDTO) raw : null;
    }

    /**
     * 计算某任务在队列中的位置（从 1 开始）。不在队列中返回 0。
     */
    public int positionOf(String nodeIp, Long logId) {
        if (StrUtil.isBlank(nodeIp) || logId == null) return 0;
        Set<Object> all = redisTemplate.opsForZSet().range(BOARD_QUEUE_KEY_PREFIX + nodeIp, 0, -1);
        if (all == null) return 0;
        int index = 0;
        for (Object raw : all) {
            index++;
            if (raw instanceof SystemTaskMessageDTO) {
                SystemTaskMessageDTO m = (SystemTaskMessageDTO) raw;
                if (logId.equals(extractLogId(m))) {
                    return index;
                }
            }
        }
        return 0;
    }

    /**
     * 前方还有多少任务（含正在占槽的任务数）。
     */
    public int aheadCount(String nodeIp, Long logId) {
        int pos = positionOf(nodeIp, logId);
        if (pos <= 0) return 0;
        return (pos - 1) + (int) inflightCount(nodeIp);
    }

    public QueueMeta getMeta(Long logId) {
        if (logId == null) return null;
        Object reason = redisTemplate.opsForHash().get(TASK_QUEUE_META_KEY_PREFIX + logId, "reason");
        Object nodeIp = redisTemplate.opsForHash().get(TASK_QUEUE_META_KEY_PREFIX + logId, "nodeIp");
        Object since = redisTemplate.opsForHash().get(TASK_QUEUE_META_KEY_PREFIX + logId, "since");
        Object latestStart = redisTemplate.opsForHash().get(TASK_QUEUE_META_KEY_PREFIX + logId, "latestStart");
        Object lastError = redisTemplate.opsForHash().get(TASK_QUEUE_META_KEY_PREFIX + logId, "lastError");
        if (reason == null && nodeIp == null && lastError == null) return null;
        QueueMeta meta = new QueueMeta();
        meta.setReason(reason == null ? null : reason.toString());
        meta.setNodeIp(nodeIp == null ? null : nodeIp.toString());
        meta.setSince(parseLong(since));
        meta.setLatestStart(parseLong(latestStart));
        meta.setLastError(lastError == null ? null : lastError.toString());
        return meta;
    }

    private static Long extractLogId(SystemTaskMessageDTO msg) {
        SystemTaskLog log = msg.getSystemTaskLog();
        return log != null ? parseLong(log.getId()) : null;
    }

    private static Long parseLong(Object v) {
        if (v == null) return null;
        try {
            return Long.parseLong(v.toString());
        } catch (Exception e) {
            return null;
        }
    }

    // ==================== 优先级 ====================

    /**
     * 解析消息的执行优先级（1 最高 ~ 7 最低），未设置时按默认中级（4）。
     * <p>
     * 优先取任务快照 {@code systemTask.priority}；旧消息没有该字段时回退到脚本配置。
     */
    public static int resolvePriority(SystemTaskMessageDTO msg) {
        Integer priority = null;
        if (msg != null) {
            if (msg.getSystemTask() != null) {
                priority = msg.getSystemTask().getPriority();
            }
            if (priority == null && msg.getDynamicForm() != null) {
                priority = msg.getDynamicForm().getPriority();
            }
        }
        return ScriptPriorityEnum.normalizeOrDefault(priority);
    }

    /** 优先级 + 入队时间 -> ZSet score，数值越小越先出队 */
    private static double scoreOf(int priority, long timestamp) {
        return (double) priority * PRIORITY_SCORE_BAND + timestamp;
    }

    /** 同优先级队首：落在本优先级区间起点之前，但不会越过更高优先级 */
    private static double headScoreOf(int priority) {
        return (double) priority * PRIORITY_SCORE_BAND - 1;
    }

    // ==================== 旧队列迁移 ====================

    /**
     * 启动时把历史版本遗留的 List 队列迁移为优先级 ZSet。
     * <p>
     * 旧数据没有优先级快照，统一按默认中级（4）迁移，并保留原 FIFO 顺序；
     * 迁移完成后同一 key 类型为 ZSet，后续启动自动跳过。
     */
    @PostConstruct
    public void migrateLegacyBoardQueueLists() {
        ScanOptions options = ScanOptions.scanOptions()
                .match(BOARD_QUEUE_KEY_PREFIX + "*").count(200).build();
        int migratedKeys = 0;
        int migratedTasks = 0;
        try (Cursor<String> cursor = redisTemplate.scan(options)) {
            while (cursor.hasNext()) {
                String key = cursor.next();
                DataType type = redisTemplate.type(key);
                if (type != DataType.LIST) {
                    continue;
                }
                List<Object> legacy = redisTemplate.opsForList().range(key, 0, -1);
                if (legacy == null || legacy.isEmpty()) {
                    redisTemplate.delete(key);
                    continue;
                }
                // 先删 List，才能在同一 key 上写入 ZSet
                redisTemplate.delete(key);
                long base = System.currentTimeMillis();
                long offset = 0;
                for (Object raw : legacy) {
                    if (!(raw instanceof SystemTaskMessageDTO)) {
                        continue;
                    }
                    SystemTaskMessageDTO msg = (SystemTaskMessageDTO) raw;
                    int priority = resolvePriority(msg);
                    redisTemplate.opsForZSet().add(key, msg, scoreOf(priority, base + offset));
                    offset++;
                    migratedTasks++;
                }
                migratedKeys++;
                log.info("[board-queue migrate] 旧 List 队列已迁移为优先级 ZSet, key={}, tasks={}", key, offset);
            }
        } catch (Exception e) {
            log.error("[board-queue migrate] 旧队列迁移异常", e);
        }
        if (migratedKeys > 0) {
            log.info("[board-queue migrate] 旧队列迁移完成, keys={}, tasks={}", migratedKeys, migratedTasks);
        }
    }

    @Data
    public static class QueueMeta {
        private String reason;
        private String nodeIp;
        private Long since;
        private Long latestStart;
        /** 盒子最近一次拒绝原因（含原始报文），用于排队提示与排障 */
        private String lastError;
    }
}

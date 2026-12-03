package cn.callfans.social.api.config.server.impl.dispatch.strategy.content;

import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.enums.ExpansionEnum;
import cn.callfans.social.api.config.api.repository.DispatchEventRepository;
import cn.callfans.social.api.config.server.impl.dispatch.rhythm.RhythmCalculator;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

/**
 * 话题内容「取文本 + 去重」组件。
 * <p>
 * 主路径：Redis Set（key = {@code dispatch:topic:used:{eventId}:{topicId}}，成员 = 虚拟行号字符串 1..M×N），
 * TTL = {@code max(60s, event.endTime - now + 1day)}。
 * Redis 读异常或缺少 eventId/topicId 时退化为进程内状态（{@link #fallbackOrderedIdx} / {@link #fallbackUsedSet}），
 * 进程重启即丢；事件取消时由 {@link #clearFallbackForEvent} 清理。
 */
@Slf4j
@Component
public class TopicContentPicker {

    /**
     * 话题内容已用行号 Redis Key 前缀。
     * <p>
     * 完整 Key = {@code dispatch:topic:used:{eventId}:{topicId}}，Set 元素是 1-based 虚拟行号字符串。
     * TTL 设置为事件 endTime + 1 天（默认 1 天），过期自动清理。
     */
    static final String TOPIC_USED_KEY_PREFIX = "dispatch:topic:used:";

    @Resource
    private RedisTemplate<String, Object> redisTemplate;
    @Resource
    private DispatchEventRepository dispatchEventRepository;

    /** fallback 内容选取的有序计数器（仅 Redis 不可用时使用），key = "eventId:topicId"。 */
    private final ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicInteger> fallbackOrderedIdx =
            new ConcurrentHashMap<>();
    /** fallback 内容选取的无序已用集合（仅 Redis 不可用 + CONTINUOUS_RANDOM 时使用）。 */
    private final ConcurrentHashMap<String, Set<Integer>> fallbackUsedSet = new ConcurrentHashMap<>();

    /** 清理某事件的进程内降级状态（cursor / usedSet）。 */
    void clearFallbackForEvent(Long eventId) {
        String eventPrefix = String.valueOf(eventId) + ":";
        fallbackOrderedIdx.keySet().removeIf(k -> k.startsWith(eventPrefix));
        fallbackUsedSet.keySet().removeIf(k -> k.startsWith(eventPrefix));
    }

    /**
     * 霸屏派单专用：从话题内容池选一行 {@code 1-based} 行号的内容，已用过的行号跳过；
     * <p>
     * 行号定义：{@code raw.split("\n")} 后下标 +1。
     * 即使两行文本完全相同（如"嘿嘿嘿"和"嘿嘿嘿"），它们仍然是不同的行号 = 不同的内容，<b>都会被派发</b>。
     * <p>
     * <b>行号去重维度：按 (eventId, topicId, deviceId) 划分</b>（每台设备独立循环自己的内容池）。
     * 这样：
     * <ul>
     *     <li>同一设备的多次派单不会发同一行（行号独立计数）</li>
     *     <li>不同设备之间允许发同一行（不强求跨设备去重）</li>
     *     <li>支持业务诉求：1 话题 × 2 设备 × expansion=2 → 4 次 fire（每设备各 2 次）</li>
     * </ul>
     * 不做跨话题文本去重：每行号独立计数。
     * <p>
     * 内容池耗尽（所有行号都已用）→
     * <ul>
     *   <li>allowReuseAfterExhausted=true（霸屏派单）：清空 Redis Set 复用一遍</li>
     *   <li>allowReuseAfterExhausted=false（普通派单 / 续派 watcher）：返回 null，watcher 据此取消</li>
     * </ul>
     * <p>
     * Redis Key = {@code dispatch:topic:used:{eventId}:{topicId}:{deviceId}}，Set 存行号字符串；
     * TTL = {@code max(60s, event.endTime - now + 1day)}，自然过期。
     *
     * @param row          一行 = 一个话题 + 绑定的设备（可能为 null，用于弱绑路径）
     * @param deviceId     实际派发的设备 ID（必传，弱绑路径 row.topicDevice 为 null 时由此传）
     * @param eventId      事件 ID（用于 Redis Key）
     * @param allowReuseAfterExhausted true=池子耗尽时清空 Redis Set 复用（霸屏派单专用）；
     *                              false=池子耗尽时返回 null（普通派单，watcher 据此取消）
     * @return 选中的内容文本；Redis 不可用时 fallback 到 {@link #pickContent}；
     *         池子已耗尽且 allowReuseAfterExhausted=false 时返回 null
     */
    String pickUnusedContentLine(LegacyTopicRow row, String deviceId, Long eventId, int expansionCount,
                                         boolean allowReuseAfterExhausted) {
        PickedContent picked = pickUnusedContent(row, deviceId, eventId, expansionCount, allowReuseAfterExhausted);
        return picked == null ? null : picked.content();
    }

    /**
     * 一次选取的结果：文本 + 被占用的虚拟行号（用于「未派出」时撤销）。
     *
     * @param content     选中的文本（可能为 null = 池子耗尽）
     * @param virtualLine 被占用的虚拟行号；null = 未占用任何行号（空内容 / 缺参数且无游标等）
     * @param fallbackKey 非 null = 占用发生在进程内降级状态（key = "eventId:topicId"）；null = 占用发生在 Redis Set
     */
    record PickedContent(String content, Integer virtualLine, String fallbackKey) {
        static PickedContent none(String content) {
            return new PickedContent(content, null, null);
        }
    }

    /** 同 {@link #pickUnusedContentLine}，但返回被占用的虚拟行号，供未派出时 {@link #releasePickedLine} 撤销。 */
    PickedContent pickUnusedContent(LegacyTopicRow row, String deviceId, Long eventId, int expansionCount,
                                    boolean allowReuseAfterExhausted) {
        String raw = StrUtil.isNotBlank(row.getPresetTopicPoolContent())
                ? row.getPresetTopicPoolContent() : row.getContent();
        if (StrUtil.isBlank(raw)) {
            return PickedContent.none(row.getTopicName() != null ? row.getTopicName() : "");
        }
        String[] lines = raw.split("\n");
        if (lines.length == 0) {
            return PickedContent.none(row.getTopicName() != null ? row.getTopicName() : "");
        }

        if (eventId == null || row.topic() == null || StrUtil.isBlank(row.topic().getTopicId())) {
            // 参数缺失：fallback 到旧实现（不去重模式），避免破坏
            return pickContent(row);
        }

        // ★ 改动：Redis key 改为 per-topic 维度（去掉 :deviceId）。
        //   原 per-device 实现会让不同设备 fire 同一行号（每台设备各自独立 Set 互不感知），
        //   用户场景：a 3 行 × 2 循环 → 设备A round 0 fire a 行 1、设备B round 0 fire a 行 1，
        //   两台设备同 round 拿到完全相同的内容 → 「内容重复」。
        //   改为 per-topic 后，所有设备共享同一 Set（eventId:topicId），
        //   round 0 设备A SADD 1 → 设备B 读 Set {1} 只能选 2 → 多设备全局不重复。
        //   退路：deviceId 仅保留作日志/调试上下文，不再参与 key 拼接。
        String key = TOPIC_USED_KEY_PREFIX + eventId + ":" + row.topic().getTopicId();
        Set<Object> used;
        try {
            used = redisTemplate.opsForSet().members(key);
        } catch (Exception ex) {
            log.warn("读取话题已用行号失败, fallback 到普通选内容, key={}", key, ex);
            return pickContent(row);
        }
        Set<Integer> usedIdx = used == null ? Collections.emptySet()
                : used.stream()
                        .map(RhythmCalculator::toInt)
                        .filter(Objects::nonNull)
                        .collect(Collectors.toSet());

        ExpansionEnum mode = ExpansionEnum.MAX_CYCLE;
        if (StrUtil.isNotBlank(row.getExpansionMode())) {
            try {
                mode = ExpansionEnum.valueOf(row.getExpansionMode().toUpperCase());
            } catch (IllegalArgumentException ignore) {
                // 退化为 MAX_CYCLE
            }
        }

        // ★ 改动：池子大小 = M × N（虚拟行号 1..M×N），把"循环 N 次"理解为"内容池扩展 N 倍"。
        //   例：a 3 行 × 2 循环 → 虚拟行号 1..6（1/2/3 → 物理行 1,  4/5/6 → 物理行 1, 2, 3）
        //   → 6 个 fire 全部不同虚拟行号；行 1 在物理上 fire 2 次，但每次都是"独立槽位"，
        //   满足"使用一次记一次，保证不重复"语义（一共 8 条虚拟内容，每条用 1 次）。
        int M = lines.length;
        int N = Math.max(1, expansionCount);
        int totalVirtual = M * N;

        List<Integer> virtualAvailable = new ArrayList<>();
        for (int i = 1; i <= totalVirtual; i++) {
            if (!usedIdx.contains(i)) virtualAvailable.add(i);
        }

        // 计算"可用行号"列表
        int chosenVirtual;
        if (virtualAvailable.isEmpty()) {
            if (allowReuseAfterExhausted) {
                // 霸屏派单场景：池子已耗尽 → 清空 Redis Set 复用一遍
                log.warn("话题内容池已耗尽, 清空已用记录复用, eventId={}, topicId={}, M={}, N={}, totalVirtual={}",
                        eventId, row.topic().getTopicId(), M, N, totalVirtual);
                try { redisTemplate.delete(key); } catch (Exception ignored) {}
                virtualAvailable = new ArrayList<>();
                for (int i = 1; i <= totalVirtual; i++) virtualAvailable.add(i);
            } else {
                // 普通派单 / 续派场景：池子真的空了 → 返回 null 通知上层取消 watcher
                log.debug("话题内容池已耗尽, 不再复用, eventId={}, topicId={}, M={}, N={}, totalVirtual={}",
                        eventId, row.topic().getTopicId(), M, N, totalVirtual);
                return PickedContent.none(null);
            }
        }

        if (mode == ExpansionEnum.CONTINUOUS_RANDOM) {
            chosenVirtual = virtualAvailable.get(ThreadLocalRandom.current().nextInt(virtualAvailable.size()));
        } else {
            // MAX_CYCLE / 默认：按顺序取第一个未用虚拟行号
            chosenVirtual = virtualAvailable.get(0);
        }

        // 防御：虚拟行号越界保护（外部直接改 content 后 M 变小）
        if (chosenVirtual < 1 || chosenVirtual > totalVirtual) {
            log.warn("选出的虚拟行号越界, fallback 到第 1 行, eventId={}, topicId={}, chosenVirtual={}, totalVirtual={}",
                    eventId, row.topic().getTopicId(), chosenVirtual, totalVirtual);
            chosenVirtual = 1;
        }

        // 虚拟行号 → 物理行号：physical = ((virtual - 1) % M) + 1
        int physicalLine = ((chosenVirtual - 1) % M) + 1;

        // 原子写入 Redis（多线程并发 SADD 同一虚拟行号时 Set 自带去重）
        try {
            redisTemplate.opsForSet().add(key, String.valueOf(chosenVirtual));
            setTopicKeyTtl(key, eventId);
        } catch (Exception ex) {
            log.warn("记录话题已用行号失败, 不影响本次 fire, key={}, virtualLine={}, deviceId={}",
                    key, chosenVirtual, deviceId, ex);
        }
        return new PickedContent(lines[physicalLine - 1], chosenVirtual, null);
    }

    /**
     * 撤销一次已占用但最终没派出的内容行：Redis 路径 SREM 该虚拟行号；降级路径回退游标 / 已用集合。
     * 任何异常只记日志不外抛；对已不在集合里的行号幂等（SREM 无副作用）。
     * <p>
     * 调用方需保证「同一次占用只撤销一次」（见 ContentScheduleService 的 plan 一次性标记）。
     *
     * @param eventId     事件 ID
     * @param topicId     话题业务 ID（与 Redis key 中的 topicId 一致，即 {@code DispatchTopic.topicId}）
     * @param virtualLine 被占用的虚拟行号（null 则忽略）
     * @param fallbackKey 降级占用的状态 key（null = Redis 占用）
     * @return true 表示执行了撤销动作（Redis SREM 调用成功 / 降级状态已回退）
     */
    boolean releasePickedLine(Long eventId, String topicId, Integer virtualLine, String fallbackKey) {
        if (virtualLine == null) return false;
        try {
            if (fallbackKey != null) {
                return releaseFallback(fallbackKey, virtualLine);
            }
            if (eventId == null || StrUtil.isBlank(topicId)) return false;
            String key = TOPIC_USED_KEY_PREFIX + eventId + ":" + topicId;
            redisTemplate.opsForSet().remove(key, String.valueOf(virtualLine));
            return true;
        } catch (Exception ex) {
            log.warn("撤销话题已用行号失败(忽略), eventId={}, topicId={}, virtualLine={}",
                    eventId, topicId, virtualLine, ex);
            return false;
        }
    }

    private boolean releaseFallback(String stateKey, int virtualLine) {
        boolean done = false;
        Set<Integer> usedFallback = fallbackUsedSet.get(stateKey);
        if (usedFallback != null) {
            done = usedFallback.remove(virtualLine);
        }
        java.util.concurrent.atomic.AtomicInteger cursor = fallbackOrderedIdx.get(stateKey);
        // 仅当游标仍停在本次占用的行号上才回退（CAS）；期间被别的线程推进则不动，避免计数错乱
        if (cursor != null && cursor.compareAndSet(virtualLine, virtualLine - 1)) {
            done = true;
        }
        return done;
    }

    /**
     * 内容池选一条 —— 按 expansionMode 决定 ORDERED / RANDOM，扩 expansionCount 倍后按行号去重。
     * <p>
     * 这是 {@link #pickUnusedContentLine} 在 Redis 不可用时的 fallback 实现，
     * <b>行号去重</b>改用进程内 {@link #fallbackOrderedIdx}（AtomicInteger 单调递增）维持有序进度，
     * 与 Redis Set 持久化的"虚拟行号 1..M×N 不重复"语义一致。
     * <p>
     * <b>修复</b>（之前）：{@code Collections.shuffle(expanded)} 每次重新洗 → 无序模式短时间内多台
     * 设备 fire 同一行；MAX_CYCLE 直接 {@code expanded.get(0)} → 永远返回第一行。
     * <p>
     * <b>当前行为</b>：
     * <ul>
     *     <li>MAX_CYCLE：按虚拟行号 1..M×N 顺序取，耗尽返回第一行（与主路径 allowReuse=true 复用对齐）</li>
     *     <li>CONTINUOUS_RANDOM：先取"未用虚拟行号"集合，再随机挑；空集时回退 MAX_CYCLE 复用逻辑</li>
     * </ul>
     * 进程内状态仅 fallback 使用；主路径仍走 Redis Set，TTL 与事件 endTime 对齐。
     *
     * @param topic 话题行（含内容池、expansionCount、expansionMode）
     */
    private PickedContent pickContent(LegacyTopicRow topic) {
        String raw = StrUtil.isNotBlank(topic.getPresetTopicPoolContent())
                ? topic.getPresetTopicPoolContent() : topic.getContent();
        if (StrUtil.isBlank(raw)) {
            return PickedContent.none(topic.getTopicName() != null ? topic.getTopicName() : "");
        }
        List<String> pool = new ArrayList<>(Arrays.asList(raw.split("\n")));
        if (pool.isEmpty()) {
            return PickedContent.none(topic.getTopicName() != null ? topic.getTopicName() : "");
        }

        int M = pool.size();
        int N = topic.getExpansionCount() != null && topic.getExpansionCount() > 0
                ? topic.getExpansionCount() : 1;
        int totalVirtual = M * N;

        ExpansionEnum mode = ExpansionEnum.MAX_CYCLE;
        if (StrUtil.isNotBlank(topic.getExpansionMode())) {
            try {
                mode = ExpansionEnum.valueOf(topic.getExpansionMode().toUpperCase());
            } catch (IllegalArgumentException ignore) {
                // 退化为 MAX_CYCLE
            }
        }

        // fallback 状态 key：与主路径 Redis Set 一致（eventId:topicId），但 topicId 可能为空
        String stateKey = (topic.topic() != null && topic.topic().getEventId() != null
                ? String.valueOf(topic.topic().getEventId()) : "0")
                + ":" + (topic.topic() != null && StrUtil.isNotBlank(topic.topic().getTopicId())
                ? topic.topic().getTopicId() : "");
        java.util.concurrent.atomic.AtomicInteger cursor =
                fallbackOrderedIdx.computeIfAbsent(stateKey, k -> new java.util.concurrent.atomic.AtomicInteger(0));

        // 1-based 虚拟行号（1..totalVirtual），耗尽回到 1 形成循环复用
        int virtualLine;
        if (mode == ExpansionEnum.CONTINUOUS_RANDOM) {
            // 无序：使用"已用过"集合 + 随机挑。fallback 场景下进程内 ConcurrentHashMap 维护 used Set。
            Set<Integer> usedFallback = fallbackUsedSet.computeIfAbsent(stateKey, k -> ConcurrentHashMap.newKeySet());
            // 从 1..totalVirtual 选未用项
            List<Integer> available = new ArrayList<>(totalVirtual);
            for (int i = 1; i <= totalVirtual; i++) {
                if (!usedFallback.contains(i)) available.add(i);
            }
            if (available.isEmpty()) {
                // 全部用过 → 清空复用（与 Redis Set DELETE 后复用语义一致）
                usedFallback.clear();
                for (int i = 1; i <= totalVirtual; i++) available.add(i);
                log.warn("fallback pickContent: 虚拟池已耗尽, 清空复用, key={}, M={}, N={}", stateKey, M, N);
            }
            virtualLine = available.get(ThreadLocalRandom.current().nextInt(available.size()));
            usedFallback.add(virtualLine);
        } else {
            // MAX_CYCLE：单调递增，耗尽回到 1 形成循环复用
            int next = cursor.incrementAndGet();
            if (next > totalVirtual) {
                log.warn("fallback pickContent: 有序计数器已耗尽, 回到第 1 行复用, key={}, totalVirtual={}",
                        stateKey, totalVirtual);
                cursor.set(1);
                virtualLine = 1;
            } else {
                virtualLine = next;
            }
        }

        int physicalLine = ((virtualLine - 1) % M) + 1;
        return new PickedContent(pool.get(physicalLine - 1), virtualLine, stateKey);
    }

    /**
     * 设置话题已用 key 的 TTL：默认 1 天，事件有 endTime 时取 {@code max(60s, endTime - now + 1天)}。
     * 自然过期无需显式清理（事件结束时 Redis 也会自动回收）。
     */
    private void setTopicKeyTtl(String key, Long eventId) {
        try {
            long ttlSec = 86400L; // 默认 1 天
            DispatchEvent ev = eventId != null ? dispatchEventRepository.getService().getById(eventId) : null;
            if (ev != null && ev.getEndTime() != null) {
                long remaining = Duration.between(LocalDateTime.now(), ev.getEndTime()).getSeconds();
                ttlSec = Math.max(60L, remaining + 86400L);
            }
            redisTemplate.expire(key, Duration.ofSeconds(ttlSec));
        } catch (Exception ex) {
            log.warn("设置话题已用key TTL失败, key={}", key, ex);
        }
    }
}

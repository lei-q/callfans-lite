package cn.callfans.social.api.config.server.impl.dispatch.strategy.content;

import cn.callfans.social.api.config.api.dto.dispatch.ContentScheduleConfig;
import cn.callfans.social.api.config.api.dto.dispatch.FirePlan;
import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.entities.DispatchTopic;
import cn.callfans.social.api.config.api.entities.DispatchTopicDevice;
import cn.callfans.social.api.config.server.impl.dispatch.DispatchConstants;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import lombok.extern.slf4j.Slf4j;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.IntUnaryOperator;

/**
 * 内容策略「计划生成」纯逻辑：话题行展开 → 设备分配到话题 → 每话题/每设备派单数 → FirePlan 列表。
 * <p>
 * 无 I/O 副作用（不读库、不碰 Redis）；取文本通过 {@link ContentPicker}、设备 IP 通过函数、
 * 延迟秒数通过 {@link IntUnaryOperator} 注入，便于单测。逻辑从 {@code ContentScheduleService.schedule}
 * 原样搬出，不改行为。
 */
@Slf4j
final class ContentFirePlanner {

    private static final int DEFAULT_INTERACTION_DENSITY_INT = DispatchConstants.DEFAULT_INTERACTION_DENSITY;

    private ContentFirePlanner() {
    }

    /** 取一条内容的回调：assignment 为 (话题, 设备) 行，physicalN 为话题循环次数，allowReuse 表示耗尽后是否清空复用。 */
    @FunctionalInterface
    interface ContentPicker {
        String pick(LegacyTopicRow assignment, String deviceId, int physicalN, boolean allowReuse);
    }

    /** 带行号的取内容回调：与 {@link ContentPicker} 相同，但返回被占用的虚拟行号，供未派出时撤销。 */
    @FunctionalInterface
    interface TrackedContentPicker {
        TopicContentPicker.PickedContent pick(LegacyTopicRow assignment, String deviceId, int physicalN,
                                              boolean allowReuse);
    }

    /** 每个 (设备:话题主键) 的派单次数分配结果。 */
    record Allocation(Map<String, Integer> expansionByDeviceTopic, int totalToFire) {
    }

    /**
     * 笛卡尔展开为"一行 = 话题的一台设备"；没有绑设备的话题也产出一行（topicDevice=null），保留按占比分配的语义。
     */
    static List<LegacyTopicRow> expandRows(List<DispatchTopic> topics,
                                           Map<Long, List<DispatchTopicDevice>> deviceByTopicPk) {
        List<LegacyTopicRow> topicPools = new ArrayList<>();
        for (DispatchTopic t : topics) {
            List<DispatchTopicDevice> devs = deviceByTopicPk.getOrDefault(t.getId(), List.of());
            if (devs.isEmpty()) {
                topicPools.add(new LegacyTopicRow(t, null));
            } else {
                for (DispatchTopicDevice td : devs) {
                    topicPools.add(new LegacyTopicRow(t, td));
                }
            }
        }
        return topicPools;
    }

    /**
     * 为每个 (设备, 话题) 分配派单次数。
     * <p>
     * 命中 quantityOverride（JSON 里的话题派单数）→ 直接用；未命中但 override 整体非空 → 按密度公式重算
     * （并回写到 quantityOverride）；override 整体为空 → M × N 兜底。话题总数按关联设备均分，余数补前几台。
     */
    static Allocation allocate(List<Map.Entry<String, LegacyTopicRow>> deviceToTopic,
                               Map<String, Integer> quantityOverride,
                               ContentScheduleConfig config, DispatchEvent event) {
        // 按 topicPkId 分组（device, topic）对，便于把 totalForTopic 派单数均分到该 topic 关联的设备上
        Map<Long, List<Map.Entry<String, LegacyTopicRow>>> groupedByTopicPkId = new LinkedHashMap<>();
        for (Map.Entry<String, LegacyTopicRow> e : deviceToTopic) {
            DispatchTopic t = e.getValue().topic();
            if (t == null || t.getId() == null) continue;
            groupedByTopicPkId.computeIfAbsent(t.getId(), k -> new ArrayList<>()).add(e);
        }

        Map<String, Integer> expansionByDeviceTopic = new HashMap<>();
        int expansionTotal = 0;
        boolean overrideActive = quantityOverride != null && !quantityOverride.isEmpty();
        for (Map.Entry<Long, List<Map.Entry<String, LegacyTopicRow>>> group : groupedByTopicPkId.entrySet()) {
            List<Map.Entry<String, LegacyTopicRow>> pairs = group.getValue();
            if (CollUtil.isEmpty(pairs)) continue;
            DispatchTopic t = pairs.get(0).getValue().topic();
            // 双 key 命中：业务 topicId / 主键 id 都能命中 quantityOverride
            Integer overrideVal = lookupOverride(quantityOverride, t);
            int N = resolveLoopCount(t, quantityOverride);
            int M = countContentLines(t);
            int totalForTopic;
            String allocMode;
            if (overrideActive && overrideVal != null && overrideVal > 0) {
                // 命中 quantityOverride → 直接用 N（不再 × M）
                totalForTopic = overrideVal;
                allocMode = "N(topic_content_quantity)";
            } else if (overrideActive) {
                // 未命中（topicId 失配 / ratio=0 等）→ 用 density 公式重算：floor(density × period × ratio / 100)
                int quantity = computeSingleTopicQuantityByDensity(t, config, event);
                if (quantity > 0) {
                    totalForTopic = quantity;
                    allocMode = "N(density_recompute)";
                    // 回写 quantityOverride：本事件后续循环能命中
                    quantityOverride.put(t.getTopicId(), quantity);
                    log.warn("内容策略[topic未命中quantityOverride·density重算], eventId={}, topicId={}, topicPkId={}, "
                                    + "ratio={}, M={}, N={}, 重算quantity={}, quantityOverride keys={}",
                            event.getId(), t.getTopicId(), group.getKey(),
                            t.getTopicRatio(), M, N, quantity, quantityOverride.keySet());
                } else {
                    totalForTopic = 0;
                    allocMode = "skip(无ratio且无法重算)";
                    log.warn("内容策略[topic未命中且无法重算·按 0 派单], eventId={}, topicId={}, topicPkId={}, "
                                    + "ratio={}, M={}, N={}",
                            event.getId(), t.getTopicId(), group.getKey(),
                            t.getTopicRatio(), M, N);
                }
            } else {
                // quantityOverride 整体为空 → M × N（内容行数 × expansionCount），保留历史行为
                totalForTopic = Math.max(1, M) * Math.max(1, N);
                allocMode = "M×N(fallback)";
            }
            int numDevices = pairs.size();
            int basePerDevice = totalForTopic / numDevices;
            int remainder = totalForTopic % numDevices;
            for (int i = 0; i < pairs.size(); i++) {
                String deviceId = pairs.get(i).getKey();
                int loops = basePerDevice + (i < remainder ? 1 : 0);
                expansionByDeviceTopic.put(deviceId + ":" + group.getKey(), loops);
                expansionTotal += loops;
            }
            log.info("内容策略[派单分配], eventId={}, topicId={}, M={}, N={}, mode={}, 总派单={}, 关联设备数={}",
                    event.getId(), t.getTopicId(), M, N, allocMode, totalForTopic, numDevices);
        }
        return new Allocation(expansionByDeviceTopic, expansionTotal);
    }

    /**
     * 按 round-robin 生成 FirePlan：先打乱 (设备, 话题) 顺序，再按轮嵌套设备，每轮每台设备 fire 一次
     * （如果还有剩余次数），实现"设备 A → B → C → D → A → ..."的轮询分布；累计达到 totalToFire 即停。
     *
     * @param ipResolver 设备 IP 解析：(deviceId, assignment) → ip（优先 topicDevice 声明的 IP，回退设备池）
     * @param delayOf    第 idx 条计划的延迟秒数
     * @param picker     取内容回调；返回空白则跳过该 (device, round)
     */
    static List<FirePlan> buildPlans(List<Map.Entry<String, LegacyTopicRow>> deviceToTopic,
                                     Map<String, Integer> expansionByDeviceTopic, int totalToFire, Long eventId,
                                     java.util.function.BiFunction<String, LegacyTopicRow, String> ipResolver,
                                     IntUnaryOperator delayOf, ContentPicker picker, Random random) {
        return buildPlansTracked(deviceToTopic, expansionByDeviceTopic, totalToFire, eventId, ipResolver, delayOf,
                (a, d, n, r) -> TopicContentPicker.PickedContent.none(picker.pick(a, d, n, r)), random);
    }

    /** 同 {@link #buildPlans}，但 picker 返回占用的虚拟行号并回填到 FirePlan（未派出时撤销用）。 */
    static List<FirePlan> buildPlansTracked(List<Map.Entry<String, LegacyTopicRow>> deviceToTopic,
                                     Map<String, Integer> expansionByDeviceTopic, int totalToFire, Long eventId,
                                     java.util.function.BiFunction<String, LegacyTopicRow, String> ipResolver,
                                     IntUnaryOperator delayOf, TrackedContentPicker picker, Random random) {
        int maxExpansion = 0;
        for (Map.Entry<String, LegacyTopicRow> e : deviceToTopic) {
            DispatchTopic topic = e.getValue().topic();
            // 跳过无主键 ID 的 topic（分组阶段已被过滤）
            if (topic == null || topic.getId() == null) continue;
            int expansion = expansionByDeviceTopic.getOrDefault(e.getKey() + ":" + topic.getId(), 0);
            if (expansion > maxExpansion) maxExpansion = expansion;
        }
        // 打乱设备顺序，让轮询顺序也带随机性
        List<Map.Entry<String, LegacyTopicRow>> shuffled = new ArrayList<>(deviceToTopic);
        Collections.shuffle(shuffled, random);

        List<FirePlan> plans = new ArrayList<>(totalToFire);
        int idx = 0;
        // 派单数达上限（Σ topic_content_quantity）即停止，避免超出目标次数
        boolean targetReached = false;
        for (int round = 0; round < maxExpansion && !targetReached; round++) {
            for (Map.Entry<String, LegacyTopicRow> e : shuffled) {
                String deviceId = e.getKey();
                LegacyTopicRow assignment = e.getValue();
                DispatchTopic topic = assignment.topic();
                if (topic == null || topic.getId() == null) continue;
                // 不在 expansionByDeviceTopic 内的 entry 视为 0（跳过）
                int expansion = expansionByDeviceTopic.getOrDefault(deviceId + ":" + topic.getId(), 0);
                if (round >= expansion) continue;
                int M = Math.max(1, countContentLines(topic));
                String deviceIp = ipResolver.apply(deviceId, assignment);

                // 内容耗尽兜底：round >= M 时允许复用（清空已用行号），保证实际派单数等于期望派单数
                boolean allowReuse = round >= M;
                int physicalN = topic.getExpansionCount() != null ? topic.getExpansionCount() : 1;
                TopicContentPicker.PickedContent picked = picker.pick(assignment, deviceId, physicalN, allowReuse);
                String content = picked == null ? null : picked.content();
                if (StrUtil.isBlank(content)) {
                    log.warn("schedule: 话题内容池空或已耗尽, 跳过该 (device, round) 派单, " +
                                    "eventId={}, deviceId={}, topicId={}, expansion={}, 当前轮={}",
                            eventId, deviceId, topic.getTopicId(), expansion, round);
                    continue;
                }

                int delaySec = delayOf.applyAsInt(idx);
                plans.add(FirePlan.builder()
                        .deviceId(deviceId)
                        .deviceIp(deviceIp)
                        .topicId(topic.getTopicId())
                        .topicName(topic.getTopicName())
                        .dispatchContent(content)
                        .interactionIntimacy(topic.getInteractionIntimacy())
                        .topicRatio(topic.getTopicRatio())
                        .delaySeconds(delaySec)
                        .pickedVirtualLine(picked.virtualLine())
                        .pickedFallbackKey(picked.fallbackKey())
                        .build());
                idx++;
                if (idx >= totalToFire) {
                    log.info("内容策略[派单达目标值·停止], eventId={}, totalToFire={}, 当前 round={}, deviceId={}",
                            eventId, totalToFire, round, deviceId);
                    targetReached = true;
                    break;
                }
            }
        }
        return plans;
    }

    /**
     * 设备分配 —— 优先强绑定（topic.deviceId 不空），剩余设备按 topic_ratio 分配。
     * <p>
     * 返回有序的 {@code List<Map.Entry<deviceId, row>>}，<b>允许同一 deviceId 出现在多个话题里</b>。
     * 例如话题1绑了 [A,B,C]、话题2绑了 [C,D,E]，本方法返回 6 条 entry，其中 deviceId=C 出现两次
     * （话题1 和 话题2 各一次），由 {@link #schedule} 按节奏各派一单；
     * 与原 {@code Map<String, LegacyTopicRow>}（deviceId 当 key 会去重）相比，保留重复设备在多话题中的派单。
     * <p>
     * "按比例分配"阶段（弱绑）仍按 deviceId 去重：同一台设备在弱绑阶段只分到一个 topic，
     * 避免一台设备被同时分到两个弱绑 topic 各派一单。
     */
    static List<Map.Entry<String, LegacyTopicRow>> assignDevicesToTopics(
            List<LegacyTopicRow> topicPools, List<String> deviceIds) {
        List<Map.Entry<String, LegacyTopicRow>> result = new ArrayList<>();
        Set<String> assigned = new HashSet<>();

        // 1) 强绑定：保留同一 deviceId 跨多话题的派单行（即不按 deviceId 去重）
        for (LegacyTopicRow t : topicPools) {
            if (StrUtil.isNotBlank(t.getDeviceId()) && deviceIds.contains(t.getDeviceId())) {
                result.add(new java.util.AbstractMap.SimpleEntry<>(t.getDeviceId(), t));
                assigned.add(t.getDeviceId());
            }
        }

        // 2) 剩余设备（未出现在任何强绑定里），按 topic_ratio 占比分配
        List<String> remaining = deviceIds.stream().filter(d -> !assigned.contains(d)).toList();
        if (remaining.isEmpty()) return result;

        // ★ 关键修改：剩余设备只分给"弱绑 topic"（deviceId 全空的话题）。
        //   混合场景：事件 totalDevices=4 + 话题 b 强绑 2 台 → 剩余 2 台应分给话题 a（弱绑），
        //   不应分给话题 b（已强绑，不该再接受 random 设备，否则 b 会被多分配到不属于它的设备）。
        //   原实现"按 ratio 分给所有 topic"会让弱绑设备被均分到强弱 topic，破坏"强绑独占"语义。
        Map<String, LegacyTopicRow> topicById = new LinkedHashMap<>();
        for (LegacyTopicRow t : topicPools) {
            if (t.getTopicId() != null && StrUtil.isBlank(t.getDeviceId())) {
                topicById.putIfAbsent(t.getTopicId(), t);
            }
        }
        List<LegacyTopicRow> topics = new ArrayList<>(topicById.values());
        if (topics.isEmpty()) {
            // 全是强绑 topic，剩余设备没地方分配（异常路径，理论上不会出现）
            log.warn("assignDevicesToTopics: 剩余设备{}台无处分配（全部话题都是强绑），已忽略",
                    remaining.size());
            return result;
        }

        int totalRatio = 0;
        for (LegacyTopicRow t : topics) {
            totalRatio += t.getTopicRatio() != null ? t.getTopicRatio() : 0;
        }
        if (totalRatio <= 0) totalRatio = topics.size();

        List<String> shuffled = new ArrayList<>(remaining);
        Collections.shuffle(shuffled);
        int idx = 0;
        for (LegacyTopicRow t : topics) {
            int ratio = t.getTopicRatio() != null ? t.getTopicRatio() : 0;
            int share = ratio * shuffled.size() / totalRatio;
            for (int i = 0; i < share && idx < shuffled.size(); i++) {
                String d = shuffled.get(idx++);
                result.add(new java.util.AbstractMap.SimpleEntry<>(d, t));
                assigned.add(d);
            }
        }
        // 余数塞最后一个 topic
        if (idx < shuffled.size() && !topics.isEmpty()) {
            LegacyTopicRow last = topics.get(topics.size() - 1);
            for (; idx < shuffled.size(); idx++) {
                result.add(new java.util.AbstractMap.SimpleEntry<>(shuffled.get(idx), last));
                assigned.add(shuffled.get(idx));
            }
        }
        return result;
    }

    /**
     * 统计话题内容池的"行数"（即不重复内容条数）。
     * <p>
     * 与 {@link #pickUnusedContentLine} / {@link #pickContent} 使用同一取内容口径：
     * <ul>
     *     <li>优先 {@code presetTopicPoolContent}（非空时）</li>
     *     <li>否则 {@code content}</li>
     *     <li>都为空但 topicName 非空 → 返回 1（pickUnusedContentLine 在该情况下回退到 topicName）</li>
     *     <li>都为空且 topicName 也空 → 返回 0</li>
     * </ul>
     * <p>
     * 用于实现"M × N"派单数计算：M = 内容行数，N = 循环次数，总派单数 = M × N。
     */
    static int countContentLines(DispatchTopic topic) {
        if (topic == null) return 0;
        String raw = StrUtil.isNotBlank(topic.getPresetTopicPoolContent())
                ? topic.getPresetTopicPoolContent() : topic.getContent();
        if (StrUtil.isBlank(raw)) {
            return StrUtil.isNotBlank(topic.getTopicName()) ? 1 : 0;
        }
        String[] lines = raw.split("\n");
        return lines.length;
    }

    /**
     * 兜底计算每个话题的内容数量（topicContentQuantity 缺失时用）。
     * <p>
     * 公式与 addEvent 的 {@code applyContentQuantity} 一致：
     * <pre>{@code quantity = floor(density × periodMinutes × topicRatio / 100)}</pre>
     * <ul>
     *   <li>density 来自 {@code taskData.contentSchedule.interactionDensity}（默认 10/分钟）</li>
     *   <li>periodMinutes 来自 event.startTime/endTime（任一为空 → 默认 10 分钟）</li>
     *   <li>topicRatio 来自 {@link DispatchTopic#getTopicRatio()}（0-100 百分比）</li>
     * </ul>
     * 任一 topic 算出 quantity &lt;=0 → 不写入（外层走 M×N 兜底）。
     */
    static Map<String, Integer> computeQuantityByDensity(ContentScheduleConfig config, List<DispatchTopic> topics, DispatchEvent event) {
        Map<String, Integer> result = new LinkedHashMap<>();
        if (topics == null || topics.isEmpty()) return result;
        Integer densityCfg = config != null ? config.getInteractionDensity() : null;
        int density = (densityCfg != null && densityCfg > 0) ? densityCfg : DEFAULT_INTERACTION_DENSITY_INT;
        // ★ 关键：必须传 event，不能传 null。
        //   之前传 null 时 computeTopicPeriodMinutes 硬编码返回 10 分钟兜底，
        //   但用户实际周期可能是 2/5/10 分钟——硬编码导致 quantity 严重偏离 addEvent 计算结果
        //   （如 density=3/分钟, ratio=50%, 实际 period=2 → 期望 quantity=3，传 null → quantity=15）。
        int periodMinutes = computeTopicPeriodMinutes(event);
        if (periodMinutes <= 0) periodMinutes = 10;
        for (DispatchTopic t : topics) {
            if (t == null || StrUtil.isBlank(t.getTopicId())) continue;
            int quantity = computeSingleTopicQuantityByDensity(t, density, periodMinutes);
            if (quantity > 0) {
                result.put(t.getTopicId(), quantity);
            }
        }
        return result;
    }

    /**
     * 单 topic 密度公式重算：{@code floor(density × periodMinutes × topicRatio / 100)}。
     * <p>
     * 用于 {@code expansionByDeviceTopic} 分配阶段——quantityOverride 命中失败的 topic 实时重算，
     * 避免上一版"按 0 派单"导致 topicId 失配时整个事件 0 fire 的问题。
     * <p>
     * ★ topicRatio 兜底 weight：DTO 上 {@code percentage}/{@code weight} 经常被存到 weight 字段而非
     *   topicRatio（如 saveTopicPoolsToNewTables 早期版本 / DTO 直接走 percentage 没经过封装），
     *   topicRatio 是 null 但 weight 有值 → 仍要能算出 quantity，避免错走 M×N 兜底。
     * <p>
     * 任一入参缺失 / ratio &lt;=0 / density &lt;=0 → 返回 0（外层据此按 0 派单并 warn）。
     *
     * @param t 话题行（含 ratio / weight）
     * @param config 节奏配置（含 interactionDensity；可为 null）
     */
    static int computeSingleTopicQuantityByDensity(DispatchTopic t, ContentScheduleConfig config, DispatchEvent event) {
        if (t == null || StrUtil.isBlank(t.getTopicId())) return 0;
        Integer densityCfg = config != null ? config.getInteractionDensity() : null;
        int density = (densityCfg != null && densityCfg > 0) ? densityCfg : DEFAULT_INTERACTION_DENSITY_INT;
        // ★ 关键：必须传 event，不能传 null（与 computeQuantityByDensity 同因）。
        int periodMinutes = computeTopicPeriodMinutes(event);
        if (periodMinutes <= 0) periodMinutes = 10;
        return computeSingleTopicQuantityByDensity(t, density, periodMinutes);
    }

    /**
     * 单 topic 密度公式重算（内部版，参数已规范化）。
     */
    static int computeSingleTopicQuantityByDensity(DispatchTopic t, int density, int periodMinutes) {
        if (t == null || StrUtil.isBlank(t.getTopicId())) return 0;
        // ★ 兜底：topicRatio 为 null/0 时回退到 weight（DTO percentage 字段）
        Integer ratio = t.getTopicRatio();
        if (ratio == null || ratio <= 0) {
            ratio = t.getWeight();
        }
        if (ratio == null || ratio <= 0) return 0;
        if (density <= 0) density = DEFAULT_INTERACTION_DENSITY_INT;
        if (periodMinutes <= 0) periodMinutes = 10;
        double raw = (double) density * periodMinutes * ratio / 100.0;
        if (raw < 0) raw = 0;
        return (int) Math.floor(raw);
    }

    /**
     * 计算话题派发周期（分钟）。当前简化版本：固定 10 分钟，
     * 后续若需要按事件起止时间计算，可在此扩展。
     */
    static int computeTopicPeriodMinutes(DispatchEvent event) {
        if (event != null && event.getStartTime() != null && event.getEndTime() != null) {
            long sec = Duration.between(event.getStartTime(), event.getEndTime()).getSeconds();
            if (sec > 0) return Math.max(1, (int) (sec / 60));
        }
        return 10;
    }

    /**
     * 决定 (device, topic) 的循环派发次数。
     * 优先级：
     * <ol>
     *   <li>event.topicContentQuantity 中的 topicBizId 命中值（来自 addEvent 密度公式）</li>
     *   <li>topic.expansionCount（DB 字段，社会_dispatch_topic.expansion_count）</li>
     *   <li>默认 1（不循环）</li>
     * </ol>
     */
    static int resolveLoopCount(DispatchTopic topic, Map<String, Integer> overrideByTopic) {
        if (topic != null && StrUtil.isNotBlank(topic.getTopicId()) && overrideByTopic != null) {
            Integer override = overrideByTopic.get(topic.getTopicId());
            if (override != null && override > 0) {
                return override;
            }
        }
        if (topic != null && topic.getExpansionCount() != null && topic.getExpansionCount() > 0) {
            return topic.getExpansionCount();
        }
        return 1;
    }

    /**
     * 从 quantityOverride（{@code event.topicContentQuantity} JSON Map）查指定话题的派单数。
     * <p>
     * <b>双 key 兜底</b>（根治事件1489 失配）：
     * <ol>
     *   <li>业务字段 {@link DispatchTopic#getTopicId()}
     *       （addEvent / updateEvent / batchUpdateEvent / saveTopicPoolsSync 当前写入路径）</li>
     *   <li>主键 {@link DispatchTopic#getId()}
     *       （历史 addEvent 路径曾用主键当 JSON key，需兼容）</li>
     * </ol>
     * 两者都 miss → 返回 null（外层走 density 重算或 M×N 兜底）。
     *
     * @param quantityOverride {@code event.topicContentQuantity} 解析后的 Map
     * @param t                话题
     * @return 派单数（正整数）；null/&lt;=0 视为未命中
     */
    static Integer lookupOverride(Map<String, Integer> quantityOverride, DispatchTopic t) {
        if (quantityOverride == null || quantityOverride.isEmpty() || t == null) return null;
        if (StrUtil.isNotBlank(t.getTopicId())) {
            Integer v = quantityOverride.get(t.getTopicId());
            if (v != null && v > 0) return v;
        }
        if (t.getId() != null) {
            Integer v = quantityOverride.get(String.valueOf(t.getId()));
            if (v != null && v > 0) return v;
        }
        return null;
    }
}

package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.social.api.config.api.dispatch.model.behavior.OperationFrequencyConfig;
import cn.callfans.social.api.config.api.entities.DispatchDevicePool;
import cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum;
import cn.hutool.core.collection.CollUtil;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 选设备的无状态纯函数集合：排序、按状态/冷却/异常/已分配过滤、抽取、冷却计算。
 * <p>
 * 第 2 阶段从 {@code DeviceAssignmentService} / {@code EventExecutionService} 原样抽出，逻辑不变；
 * 需要随机性的函数都显式接收 {@link Random}，便于用固定种子单测。不访问 DB / Redis / 时钟（时间由调用方传入）。
 */
public final class DeviceSelectionPolicy {

    private DeviceSelectionPolicy() {
    }

    /** 抽取模式；未知 / null 一律回落 RANDOM（与原 switch default 一致，例如 "RANDOM_DEVICE" 也落到这里）。 */
    enum ExtractMode {
        RANDOM, WEIGHTED, ROUND_ROBIN;

        static ExtractMode parse(String raw) {
            if (DispatchConstants.EXTRACT_MODE_WEIGHTED.equals(raw)) return WEIGHTED;
            if (DispatchConstants.EXTRACT_MODE_ROUND_ROBIN.equals(raw)) return ROUND_ROBIN;
            return RANDOM;
        }
    }

    // ------------------------------------------------------------------ 排序

    private static int opNum(DispatchDevicePool d) {
        return d.getOperationNum() != null ? d.getOperationNum() : 0;
    }

    /**
     * 按 {@code operationNum} 升序；相同次数的设备在组内随机打散后拼接。不修改入参。
     * <p>
     * 背景：水位入场同批设备 operationNum 全部相等，稳定排序会按 DB 顺序（deviceId 升序）反复选同一批，
     * 导致 deviceId 小的设备执行 13 次而大的只有 1 次。组内 shuffle 使长期分布均匀；跨组仍保持「次数少优先」。
     */
    public static List<DispatchDevicePool> sortByOperationNumWithShuffle(List<DispatchDevicePool> candidates, Random random) {
        if (CollUtil.isEmpty(candidates)) {
            return new ArrayList<>();
        }
        Map<Integer, List<DispatchDevicePool>> grouped = candidates.stream()
                .collect(Collectors.groupingBy(DeviceSelectionPolicy::opNum));
        List<DispatchDevicePool> result = new ArrayList<>(candidates.size());
        grouped.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry -> {
                    List<DispatchDevicePool> bucket = new ArrayList<>(entry.getValue());
                    Collections.shuffle(bucket, random);
                    result.addAll(bucket);
                });
        return result;
    }

    /** ACTIVE 且未在执行的设备（各自按 operationNum 排序 + 组内打散），排在前面。 */
    static List<DispatchDevicePool> activeNotExecutingSorted(List<DispatchDevicePool> pool, Set<String> executingIds, Random random) {
        return sortByOperationNumWithShuffle(
                pool.stream()
                        .filter(d -> ProjectAccountStatusEnum.ACTIVE == d.getAccountStatus())
                        .filter(d -> !executingIds.contains(d.getDeviceId()))
                        .collect(Collectors.toList()), random);
    }

    /** 候选顺序：ACTIVE 且无 IN_EXECUTION 在前，IDLE 兜底在后；两组各自「次数少优先 + 组内打散」。 */
    static List<DispatchDevicePool> activeThenIdle(List<DispatchDevicePool> pool, Set<String> executingIds, Random random) {
        List<DispatchDevicePool> result = activeNotExecutingSorted(pool, executingIds, random);
        result.addAll(sortByOperationNumWithShuffle(
                pool.stream()
                        .filter(d -> ProjectAccountStatusEnum.IDLE == d.getAccountStatus())
                        .collect(Collectors.toList()), random));
        return result;
    }

    /** 话题候选顺序：ACTIVE 且无 IN_EXECUTION 在前，其余（IDLE/QUEUE/ACTIVE 执行中…）在后；两组各自排序打散。 */
    static List<DispatchDevicePool> activeThenRest(List<DispatchDevicePool> pool, Set<String> executingIds, Random random) {
        List<DispatchDevicePool> sorted = new ArrayList<>(activeNotExecutingSorted(pool, executingIds, random));
        List<DispatchDevicePool> first = new ArrayList<>(sorted);
        sorted.addAll(sortByOperationNumWithShuffle(
                pool.stream()
                        .filter(d -> !first.contains(d))
                        .collect(Collectors.toList()), random));
        return sorted;
    }

    // ------------------------------------------------------------------ 过滤

    /** 排除本事件已分配过的设备（按设备 ID 或设备 IP）。 */
    static List<DispatchDevicePool> excludeAssigned(List<DispatchDevicePool> candidates, Set<String> assignedIds, Set<String> assignedIps) {
        return candidates.stream()
                .filter(d -> !assignedIds.contains(d.getDeviceId()) && !assignedIps.contains(d.getDeviceIp()))
                .collect(Collectors.toList());
    }

    /** 排除调用方显式指定的设备 ID。 */
    static List<DispatchDevicePool> excludeDeviceIds(List<DispatchDevicePool> candidates, Collection<String> excludeIds) {
        return candidates.stream()
                .filter(d -> !excludeIds.contains(d.getDeviceId()))
                .collect(Collectors.toList());
    }

    /** 只保留 deviceId 在 keptIds 里的设备（保持原顺序）。 */
    static List<DispatchDevicePool> retainDeviceIds(List<DispatchDevicePool> candidates, Collection<String> keptIds) {
        Set<String> kept = new HashSet<>(keptIds);
        return candidates.stream().filter(d -> kept.contains(d.getDeviceId())).collect(Collectors.toList());
    }

    /** 剔除 EXCEPTION 状态设备。 */
    static List<DispatchDevicePool> removeExceptionStatus(List<DispatchDevicePool> candidates) {
        return candidates.stream()
                .filter(d -> ProjectAccountStatusEnum.EXCEPTION != d.getAccountStatus())
                .collect(Collectors.toList());
    }

    /** 把 extras 中 deviceId 尚未出现的设备追加到 base 之后，返回新列表（不修改入参）。 */
    static List<DispatchDevicePool> appendMissing(List<DispatchDevicePool> base, List<DispatchDevicePool> extras) {
        List<DispatchDevicePool> merged = new ArrayList<>(base);
        Set<String> existing = base.stream().map(DispatchDevicePool::getDeviceId).collect(Collectors.toSet());
        for (DispatchDevicePool d : extras) {
            if (!existing.contains(d.getDeviceId())) {
                merged.add(d);
                existing.add(d.getDeviceId());
            }
        }
        return merged;
    }

    // ------------------------------------------------------------------ 冷却

    /**
     * 冷却回看窗口（秒）：{@code max(ceil(minInterval * jitterMax) + 60, 300)}。
     * jitterMax 缺省 1.3；minInterval 缺失时按 1000 估算（与 computeActualInterval 缺省值一致）。
     */
    static long cooldownLookbackSeconds(OperationFrequencyConfig freq) {
        int maxInterval;
        if (freq.getMinIntervalSeconds() != null) {
            double maxJitter = freq.getJitterMax() != null ? freq.getJitterMax() : DispatchConstants.DEFAULT_COOLDOWN_JITTER_MAX;
            maxInterval = (int) Math.ceil(freq.getMinIntervalSeconds() * maxJitter);
        } else {
            maxInterval = DispatchConstants.UNSET_COOLDOWN_INTERVAL_SECONDS;
        }
        return Math.max(maxInterval + DispatchConstants.COOLDOWN_LOOKBACK_PADDING_SECONDS,
                DispatchConstants.COOLDOWN_LOOKBACK_MIN_SECONDS);
    }

    /** 某设备本分钟的实际冷却秒数：种子 = |hash(deviceId) ^ 当前分钟|，再交给 freq 叠加抖动。 */
    static int cooldownSeconds(OperationFrequencyConfig freq, String deviceId, int minuteOfHour) {
        long seed = Math.abs(deviceId.hashCode() ^ minuteOfHour);
        return freq.computeActualInterval(seed);
    }

    /**
     * 按最近一次活动时间剔除冷却内的设备：没有记录的放行；距上次活动已达冷却秒数的放行。
     *
     * @param lastActivityByDevice deviceId -> 最近一次任务结束（或触发）时间
     */
    static List<DispatchDevicePool> filterByCooldown(List<DispatchDevicePool> candidates,
                                                     Map<String, LocalDateTime> lastActivityByDevice,
                                                     LocalDateTime now,
                                                     OperationFrequencyConfig freq) {
        List<DispatchDevicePool> filtered = new ArrayList<>();
        for (DispatchDevicePool d : candidates) {
            LocalDateTime last = lastActivityByDevice.get(d.getDeviceId());
            if (last == null) {
                filtered.add(d);
                continue;
            }
            int intervalSec = cooldownSeconds(freq, d.getDeviceId(), now.getMinute());
            if (Duration.between(last, now).getSeconds() >= intervalSec) {
                filtered.add(d);
            }
        }
        return filtered;
    }

    // ------------------------------------------------------------------ 抽取

    /** 按抽取模式取 count 台；候选数不超过 count 时原样（不排序不打散）返回全部。 */
    static List<DispatchDevicePool> select(List<DispatchDevicePool> candidates, int count, String extractMode, Random random) {
        if (candidates.size() <= count) return new ArrayList<>(candidates);
        return switch (ExtractMode.parse(extractMode)) {
            case WEIGHTED -> selectWeighted(candidates, count, random);
            case ROUND_ROBIN -> selectRoundRobin(candidates, count, null);
            case RANDOM -> selectRandom(candidates, count, random);
        };
    }

    /**
     * RANDOM：保留「ACTIVE 空闲在前 → 其余（IDLE 等）在后」的分层（候选已由调用方排除忙设备），
     * 各层内按 operationNum 升序取、同次数组内随机打散；跨层不再整体按 operationNum 重排（R16）。
     */
    static List<DispatchDevicePool> selectRandom(List<DispatchDevicePool> candidates, int count, Random random) {
        List<DispatchDevicePool> active = new ArrayList<>();
        List<DispatchDevicePool> rest = new ArrayList<>();
        for (DispatchDevicePool d : candidates) {
            (ProjectAccountStatusEnum.ACTIVE == d.getAccountStatus() ? active : rest).add(d);
        }
        List<DispatchDevicePool> ordered = new ArrayList<>(candidates.size());
        ordered.addAll(sortByOperationNumWithShuffle(active, random));
        ordered.addAll(sortByOperationNumWithShuffle(rest, random));
        return ordered.stream().limit(count).collect(Collectors.toList());
    }

    /** 设备 ID 的稳定顺序：两者都是纯数字时按数值升序，否则按字符串升序；null 排最前。 */
    static int compareDeviceId(String a, String b) {
        if (a == null || b == null) {
            return a == null ? (b == null ? 0 : -1) : 1;
        }
        try {
            return Long.compare(Long.parseLong(a.trim()), Long.parseLong(b.trim()));
        } catch (NumberFormatException e) {
            return a.compareTo(b);
        }
    }

    /**
     * ROUND_ROBIN：候选按设备 ID 升序（稳定顺序，与 operationNum / 随机无关），从 {@code lastDeviceId} 之后
     * 的第一台（= 第一个 ID 大于它的设备）开始依次取 count 台，到末尾回绕到最小 ID。
     * <ul>
     *     <li>{@code lastDeviceId == null}（无游标）→ 从 ID 最小的设备开始；</li>
     *     <li>游标设备已不在候选里（被占用 / 冷却 / 下线）或候选增减 → 仍按「大于它的下一个设备」定位，不会越界；
     *         没有比它更大的设备则回绕到开头；</li>
     *     <li>count ≥ 候选数 → 返回全部候选（顺序为轮转顺序）；候选为空 / count ≤ 0 → 空列表；</li>
     *     <li>重复 deviceId 只保留一台；deviceId 为 null 的设备被忽略。</li>
     * </ul>
     * 不修改入参；调用方负责在选中后用返回列表的最后一台更新游标。
     */
    static List<DispatchDevicePool> selectRoundRobin(List<DispatchDevicePool> candidates, int count, String lastDeviceId) {
        if (CollUtil.isEmpty(candidates) || count <= 0) {
            return new ArrayList<>();
        }
        Map<String, DispatchDevicePool> byId = new java.util.LinkedHashMap<>();
        for (DispatchDevicePool d : candidates) {
            if (d.getDeviceId() != null) byId.putIfAbsent(d.getDeviceId(), d);
        }
        List<DispatchDevicePool> sorted = new ArrayList<>(byId.values());
        sorted.sort((x, y) -> compareDeviceId(x.getDeviceId(), y.getDeviceId()));
        int start = 0;
        if (lastDeviceId != null) {
            start = sorted.size(); // 没有更大的 -> 回绕
            for (int i = 0; i < sorted.size(); i++) {
                if (compareDeviceId(sorted.get(i).getDeviceId(), lastDeviceId) > 0) {
                    start = i;
                    break;
                }
            }
            if (start >= sorted.size()) start = 0;
        }
        int take = Math.min(count, sorted.size());
        List<DispatchDevicePool> result = new ArrayList<>(take);
        for (int i = 0; i < take; i++) {
            result.add(sorted.get((start + i) % sorted.size()));
        }
        return result;
    }

    /** WEIGHTED：权重 = (maxOps + 1) - operationNum，次数越少权重越高；无放回抽取。 */
    static List<DispatchDevicePool> selectWeighted(List<DispatchDevicePool> candidates, int count, Random random) {
        int maxOps = candidates.stream().mapToInt(DeviceSelectionPolicy::opNum).max().orElse(1);
        double totalWeight = candidates.stream().mapToDouble(d -> (maxOps + 1) - opNum(d)).sum();

        List<DispatchDevicePool> result = new ArrayList<>();
        List<DispatchDevicePool> remaining = new ArrayList<>(candidates);

        for (int i = 0; i < count && !remaining.isEmpty(); i++) {
            double r = random.nextDouble() * totalWeight;
            double cumulative = 0;
            int pickIdx = 0;
            for (int j = 0; j < remaining.size(); j++) {
                cumulative += (maxOps + 1) - opNum(remaining.get(j));
                if (r <= cumulative) {
                    pickIdx = j;
                    break;
                }
            }
            DispatchDevicePool picked = remaining.remove(pickIdx);
            totalWeight -= (maxOps + 1) - opNum(picked);
            result.add(picked);
        }
        return result;
    }

    // ------------------------------------------------------------------ 风控替换（EventExecutionService 使用）

    /** 一批设备按风险拆分的结果。 */
    record RiskPartition(List<String> safe, List<String> risky) {
    }

    /**
     * 拆分「安全 / 风险」设备：DISABLED 一律风险；excludeException=true 时 EXCEPTION 也算风险。
     * 不在 statusMap 里的设备视为 IDLE（安全）。
     */
    static RiskPartition partitionByRisk(List<String> deviceIds, Map<String, ProjectAccountStatusEnum> statusMap, boolean excludeException) {
        List<String> safe = new ArrayList<>();
        List<String> risky = new ArrayList<>();
        for (String deviceId : deviceIds) {
            ProjectAccountStatusEnum status = statusMap.getOrDefault(deviceId, ProjectAccountStatusEnum.IDLE);
            if (ProjectAccountStatusEnum.DISABLED == status
                    || (excludeException && ProjectAccountStatusEnum.EXCEPTION == status)) {
                risky.add(deviceId);
            } else {
                safe.add(deviceId);
            }
        }
        return new RiskPartition(safe, risky);
    }

    /** 两个状态里风险更高的一个：DISABLED &gt; EXCEPTION &gt; 其它（同级取 a）。 */
    static ProjectAccountStatusEnum moreRisky(ProjectAccountStatusEnum a, ProjectAccountStatusEnum b) {
        return riskRank(b) > riskRank(a) ? b : a;
    }

    private static int riskRank(ProjectAccountStatusEnum s) {
        if (ProjectAccountStatusEnum.DISABLED == s) return 2;
        if (ProjectAccountStatusEnum.EXCEPTION == s) return 1;
        return 0;
    }

    /** 从候选里按顺序取最多 need 台补位设备，跳过已在安全列表里的以及重复的。 */
    static List<String> takeReplacements(List<DispatchDevicePool> candidates, int need, List<String> safeDeviceIds) {
        List<String> picked = new ArrayList<>();
        for (DispatchDevicePool pool : candidates) {
            if (picked.size() >= need) break;
            if (safeDeviceIds.contains(pool.getDeviceId()) || picked.contains(pool.getDeviceId())) continue;
            picked.add(pool.getDeviceId());
        }
        return picked;
    }
}

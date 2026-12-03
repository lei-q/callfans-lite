package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.entities.DispatchDevicePool;
import cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum;
import cn.callfans.social.api.config.api.event.DispatchEventChangedEvent;
import cn.callfans.social.api.config.api.repository.DispatchDevicePoolRepository;
import cn.hutool.core.collection.CollUtil;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import static cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum.ACTIVE;
import static cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum.DISABLED;
import static cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum.EXCEPTION;
import static cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum.IDLE;
import static cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum.QUEUE;

/**
 * 设备池设备状态（{@code DispatchDevicePool.accountStatus}）变更的<b>唯一入口</b>。
 * <p>
 * 所有写状态的地方都应调用本类的语义方法，不要再直接 {@code update(... set accountStatus ...)}：
 * <ul>
 *     <li>{@link #markQueued} / {@link #markActive} / {@link #markActiveIncludingException} /
 *         {@link #releaseToIdle} / {@link #releaseToIdleFromActiveOrQueue} / {@link #markException} /
 *         {@link #settleAfterTask} / {@link #settleBatch} / {@link #resetProjectToIdle}：任务流转；</li>
 *     <li>{@link #disable} / {@link #enable}：人工 / 风控 / 账号锁定的禁用与解除（唯一能进出 DISABLED 的方法）。</li>
 * </ul>
 * <h3>合法转换（目标状态 ← 允许的当前状态）</h3>
 * <pre>
 *  QUEUE     ← IDLE, ACTIVE, QUEUE
 *  ACTIVE    ← IDLE, QUEUE, ACTIVE            （markActiveIncludingException 额外允许 EXCEPTION）
 *  IDLE      ← IDLE, ACTIVE, QUEUE, EXCEPTION （releaseToIdleFromActiveOrQueue / resetProjectToIdle（紧急终止）仅 ACTIVE, QUEUE，
 *                                                EXCEPTION、DISABLED 都保留）
 *  EXCEPTION ← IDLE, ACTIVE, QUEUE, EXCEPTION
 *  DISABLED  ← 任意                            （disable）
 *  解除禁用   DISABLED → IDLE / EXCEPTION       （enable，且只作用于 DISABLED 行）
 * </pre>
 * <b>DISABLED 设备不会被除 {@link #enable} 以外的任何方法改成别的状态</b>（由 SQL 的 where 旧状态 in (...) 保证，
 * 一次 SQL 批量完成且天然是乐观条件：并发下被别的流程先改成 DISABLED 的行不会被覆盖）。
 * 被拒绝的行会记 WARN（含设备 ID 与当前状态）：先执行带白名单的 UPDATE，仅当影响行数小于请求的目标行数时才额外
 * SELECT 出被拒绝的设备并记录（正常路径零额外查询）；同一设备 + 同一目标状态 + 同一场景 1 分钟内只记一次。
 * <p>
 * 不负责：{@code operation_num} 累加（在任务下发时由 RpaExecutionService 完成，与状态无关）；
 * 设备禁用的 Redis 标记（{@code DeviceDisableCacheService}，调用方负责）。
 */
@Slf4j
@Service
@DS(DB.CS)
public class DeviceStatusService {

    /** IN 查询分块大小。 */
    static final int CHUNK_SIZE = 500;

    private static final Set<ProjectAccountStatusEnum> FROM_QUEUE = EnumSet.of(IDLE, ACTIVE, QUEUE);
    private static final Set<ProjectAccountStatusEnum> FROM_ACTIVE = EnumSet.of(IDLE, QUEUE, ACTIVE);
    private static final Set<ProjectAccountStatusEnum> FROM_ACTIVE_INCL_EXCEPTION = EnumSet.of(IDLE, QUEUE, ACTIVE, EXCEPTION);
    private static final Set<ProjectAccountStatusEnum> FROM_IDLE = EnumSet.of(IDLE, ACTIVE, QUEUE, EXCEPTION);
    private static final Set<ProjectAccountStatusEnum> FROM_ACTIVE_OR_QUEUE = EnumSet.of(ACTIVE, QUEUE);
    private static final Set<ProjectAccountStatusEnum> FROM_EXCEPTION = EnumSet.of(IDLE, ACTIVE, QUEUE, EXCEPTION);
    private static final Set<ProjectAccountStatusEnum> FROM_ANY = EnumSet.allOf(ProjectAccountStatusEnum.class);
    private static final Set<ProjectAccountStatusEnum> FROM_DISABLED = EnumSet.of(DISABLED);

    @Resource
    private DispatchDevicePoolRepository dispatchDevicePoolRepository;

    @Resource
    private ApplicationEventPublisher eventPublisher;

    /** 「被拒绝」日志的去重窗口。 */
    static final long REJECT_LOG_DEDUP_MILLIS = 60_000L;
    /** 去重缓存的硬上限，超过后先清过期项，仍超则整体清空，防止无界增长。 */
    private static final int REJECT_LOG_CACHE_MAX = 10_000;

    /** 时钟（可注入，便于测试去重窗口）。 */
    private Clock clock = Clock.systemUTC();
    /** key = 设备 + 目标状态 + 场景 → 上次记录时间（毫秒）。 */
    private final Map<String, Long> rejectLogLastAt = new ConcurrentHashMap<>();
    private volatile long rejectLogLastPurgeAt;

    // ====================================================================== 作用范围

    /**
     * 要改哪些设备池行。必须至少带一个限定条件（设备 / 账号 / 池行 ID）或显式 {@link #wholeProject}，
     * 否则拒绝执行（防止误刷全表）。
     */
    public static final class Scope {
        private Long projectId;
        private Collection<?> projectIds;
        private Collection<String> deviceIds;
        private Collection<String> accountIds;
        private Collection<Long> poolRowIds;
        private boolean wholeProject;

        private Scope() {
        }

        /** 某项目下的这些设备。 */
        public static Scope devices(Long projectId, Collection<String> deviceIds) {
            Scope s = new Scope();
            s.projectId = projectId;
            s.deviceIds = deviceIds;
            return s;
        }

        /** 这些设备在所有项目下的池行（全局禁用 / 解除）。 */
        public static Scope devicesInAllProjects(Collection<String> deviceIds) {
            Scope s = new Scope();
            s.deviceIds = deviceIds;
            return s;
        }

        /** 这些设备在指定的若干项目下的池行（设备锁定同步）。 */
        public static Scope devicesInProjects(Collection<String> deviceIds, Collection<?> projectIds) {
            Scope s = devicesInAllProjects(deviceIds);
            s.projectIds = projectIds;
            return s;
        }

        /** 这些账号绑定的池行（账号锁定同步）；projectIds 为 null 表示不限项目。 */
        public static Scope accounts(Collection<String> accountIds, Collection<?> projectIds) {
            Scope s = new Scope();
            s.accountIds = accountIds;
            s.projectIds = projectIds;
            return s;
        }

        /** 指定池行主键。 */
        public static Scope poolRows(Collection<Long> poolRowIds) {
            Scope s = new Scope();
            s.poolRowIds = poolRowIds;
            return s;
        }

        /** 项目下全部设备（紧急终止）。作用域内的行数事先未知，不做「被拒绝」日志。 */
        public static Scope wholeProject(Long projectId) {
            Scope s = new Scope();
            s.projectId = projectId;
            s.wholeProject = true;
            return s;
        }

        private Collection<?> primary() {
            if (deviceIds != null) return deviceIds;
            if (poolRowIds != null) return poolRowIds;
            return accountIds;
        }

        private boolean isRestricted() {
            return wholeProject ? projectId != null : primary() != null;
        }

        private boolean isEmpty() {
            return !wholeProject && CollUtil.isEmpty(primary());
        }

        /** 把限定条件加到 wrapper 上；primaryChunk 为本批 primary 集合分块。 */
        private void apply(LambdaUpdateWrapper<DispatchDevicePool> w, List<?> primaryChunk) {
            if (projectId != null) w.eq(DispatchDevicePool::getProjectId, projectId);
            if (CollUtil.isNotEmpty(projectIds)) w.in(DispatchDevicePool::getProjectId, projectIds);
            if (wholeProject) return;
            if (deviceIds != null) {
                w.in(DispatchDevicePool::getDeviceId, primaryChunk);
                if (CollUtil.isNotEmpty(accountIds)) w.in(DispatchDevicePool::getAccountId, accountIds);
            } else if (poolRowIds != null) {
                w.in(DispatchDevicePool::getId, primaryChunk);
            } else {
                w.in(DispatchDevicePool::getAccountId, primaryChunk);
            }
        }

        private void applyQuery(LambdaQueryWrapper<DispatchDevicePool> w, List<?> primaryChunk) {
            if (projectId != null) w.eq(DispatchDevicePool::getProjectId, projectId);
            if (CollUtil.isNotEmpty(projectIds)) w.in(DispatchDevicePool::getProjectId, projectIds);
            if (wholeProject) return;
            if (deviceIds != null) {
                w.in(DispatchDevicePool::getDeviceId, primaryChunk);
            } else if (poolRowIds != null) {
                w.in(DispatchDevicePool::getId, primaryChunk);
            } else {
                w.in(DispatchDevicePool::getAccountId, primaryChunk);
            }
        }
    }

    // ====================================================================== 转换表（纯函数，便于测试 / 文档）

    /** 目标状态允许的当前状态（默认口径，不含 markActiveIncludingException / FromActiveOrQueue 变体）。 */
    public static Set<ProjectAccountStatusEnum> allowedSources(ProjectAccountStatusEnum to) {
        return switch (to) {
            case QUEUE -> EnumSet.copyOf(FROM_QUEUE);
            case ACTIVE -> EnumSet.copyOf(FROM_ACTIVE);
            case IDLE -> EnumSet.copyOf(FROM_IDLE);
            case EXCEPTION -> EnumSet.copyOf(FROM_EXCEPTION);
            case DISABLED -> EnumSet.copyOf(FROM_ANY);
        };
    }

    /** from → to 在默认口径下是否合法；from 为 null（库里脏数据）视为不合法。 */
    public static boolean isAllowed(ProjectAccountStatusEnum from, ProjectAccountStatusEnum to) {
        return from != null && to != null && allowedSources(to).contains(from);
    }

    // ====================================================================== 任务流转

    /** 入队等待：IDLE / ACTIVE / QUEUE → QUEUE（EXCEPTION、DISABLED 不动）。 */
    public boolean markQueued(Long projectId, Collection<String> deviceIds) {
        return markQueued(projectId, deviceIds, null);
    }

    public boolean markQueued(Long projectId, Collection<String> deviceIds, Long eventId) {
        return transition(Scope.devices(projectId, deviceIds), QUEUE, FROM_QUEUE, "markQueued", eventId);
    }

    /** 置活动中：IDLE / QUEUE / ACTIVE → ACTIVE（EXCEPTION、DISABLED 不动）。 */
    public boolean markActive(Long projectId, Collection<String> deviceIds) {
        return markActive(projectId, deviceIds, null);
    }

    public boolean markActive(Long projectId, Collection<String> deviceIds, Long eventId) {
        return transition(Scope.devices(projectId, deviceIds), ACTIVE, FROM_ACTIVE, "markActive", eventId);
    }

    /**
     * 置活动中，且允许 EXCEPTION → ACTIVE（水位入场 / 直播间入场 / 线索转化 / 风控允许异常设备等「明确选了异常设备去干活」的场景）。
     * DISABLED 仍不动。
     */
    public boolean markActiveIncludingException(Long projectId, Collection<String> deviceIds) {
        return markActiveIncludingException(projectId, deviceIds, null);
    }

    public boolean markActiveIncludingException(Long projectId, Collection<String> deviceIds, Long eventId) {
        return transition(Scope.devices(projectId, deviceIds), ACTIVE, FROM_ACTIVE_INCL_EXCEPTION,
                "markActiveIncludingException", eventId);
    }

    /** 释放回池：IDLE / ACTIVE / QUEUE / EXCEPTION → IDLE（DISABLED 不动）。 */
    public boolean releaseToIdle(Long projectId, Collection<String> deviceIds) {
        return releaseToIdle(projectId, deviceIds, null);
    }

    public boolean releaseToIdle(Long projectId, Collection<String> deviceIds, Long eventId) {
        return transition(Scope.devices(projectId, deviceIds), IDLE, FROM_IDLE, "releaseToIdle", eventId);
    }

    /** 释放回池，仅 ACTIVE / QUEUE → IDLE（EXCEPTION、DISABLED 都保留标记）。 */
    public boolean releaseToIdleFromActiveOrQueue(Long projectId, Collection<String> deviceIds, Long eventId) {
        return transition(Scope.devices(projectId, deviceIds), IDLE, FROM_ACTIVE_OR_QUEUE,
                "releaseToIdleFromActiveOrQueue", eventId);
    }

    /** 标记异常：IDLE / ACTIVE / QUEUE / EXCEPTION → EXCEPTION（DISABLED 不动）。 */
    public boolean markException(Long projectId, Collection<String> deviceIds) {
        return markException(projectId, deviceIds, null);
    }

    public boolean markException(Long projectId, Collection<String> deviceIds, Long eventId) {
        return transition(Scope.devices(projectId, deviceIds), EXCEPTION, FROM_EXCEPTION, "markException", eventId);
    }

    /**
     * 项目紧急终止：项目下 ACTIVE / QUEUE 设备 → IDLE；EXCEPTION、DISABLED 都保留
     * （与取消、暂停流程一致：{@link #releaseToIdleFromActiveOrQueue} / {@link #settleBatch}(activeOrQueueOnly=true)）。
     * 历史行为：原来连 DISABLED 一起刷成 IDLE，P2C 起 DISABLED 保留，现在 EXCEPTION 也保留。
     */
    public boolean resetProjectToIdle(Long projectId) {
        return transition(Scope.wholeProject(projectId), IDLE, FROM_ACTIVE_OR_QUEUE, "resetProjectToIdle", null);
    }

    /** 任务结束后按失败次数落状态的判定：达到阈值 → EXCEPTION，否则 IDLE。 */
    public static ProjectAccountStatusEnum targetByFailCount(long failCount) {
        return RiskPolicy.isDeviceFailureReached(failCount) ? EXCEPTION : IDLE;
    }

    /**
     * 任务结束 / 取消 / 暂停 / 离场后按失败次数落状态：失败次数 ≥ 阈值 → EXCEPTION，否则 IDLE。
     *
     * @param activeOrQueueOnly true：只改 ACTIVE / QUEUE 的行（取消、暂停类流程，保留 EXCEPTION / IDLE / DISABLED）；
     *                          false：除 DISABLED 外都可改
     * @return 目标状态（不代表一定有行被改）
     */
    public ProjectAccountStatusEnum settleAfterTask(Long projectId, String deviceId, long failCount,
                                                    boolean activeOrQueueOnly, Long eventId) {
        ProjectAccountStatusEnum target = targetByFailCount(failCount);
        if (deviceId == null || deviceId.isBlank()) {
            return target;
        }
        transition(Scope.devices(projectId, List.of(deviceId)), target, settleSources(target, activeOrQueueOnly),
                "settleAfterTask", eventId);
        return target;
    }

    /** 批量版：按失败次数把设备分成 EXCEPTION / IDLE 两组，各一条 SQL。 */
    public void settleBatch(Long projectId, Map<String, Long> failCountByDevice, boolean activeOrQueueOnly, Long eventId) {
        if (failCountByDevice == null || failCountByDevice.isEmpty()) return;
        List<String> exceptionIds = new ArrayList<>();
        List<String> idleIds = new ArrayList<>();
        failCountByDevice.forEach((id, c) -> (targetByFailCount(c == null ? 0 : c) == EXCEPTION ? exceptionIds : idleIds).add(id));
        transition(Scope.devices(projectId, exceptionIds), EXCEPTION, settleSources(EXCEPTION, activeOrQueueOnly), "settleBatch", eventId);
        transition(Scope.devices(projectId, idleIds), IDLE, settleSources(IDLE, activeOrQueueOnly), "settleBatch", eventId);
    }

    private static Set<ProjectAccountStatusEnum> settleSources(ProjectAccountStatusEnum target, boolean activeOrQueueOnly) {
        if (activeOrQueueOnly) return FROM_ACTIVE_OR_QUEUE;
        return target == EXCEPTION ? FROM_EXCEPTION : FROM_IDLE;
    }

    /** 投递失败恢复到选中前的状态（原状态为 null 按 ACTIVE）。恢复为 ACTIVE 时允许 EXCEPTION 的行（与选中前一致）。 */
    public boolean restore(Long projectId, String deviceId, ProjectAccountStatusEnum original) {
        ProjectAccountStatusEnum target = original != null ? original : ACTIVE;
        if (deviceId == null || deviceId.isBlank()) {
            return false;
        }
        Set<ProjectAccountStatusEnum> from = switch (target) {
            case ACTIVE -> FROM_ACTIVE_INCL_EXCEPTION;
            case IDLE -> FROM_IDLE;
            case QUEUE -> FROM_QUEUE;
            case EXCEPTION -> FROM_EXCEPTION;
            case DISABLED -> FROM_ANY;
        };
        return transition(Scope.devices(projectId, List.of(deviceId)), target, from, "restore", null);
    }

    // ====================================================================== 禁用 / 解除禁用

    /** 任意状态 → DISABLED。 */
    public boolean disable(Scope scope, String scene) {
        return transition(scope, DISABLED, FROM_ANY, "disable:" + scene, null);
    }

    /** DISABLED → IDLE 或 EXCEPTION（只作用于当前为 DISABLED 的行）。 */
    public boolean enable(Scope scope, ProjectAccountStatusEnum target, String scene) {
        if (target != IDLE && target != EXCEPTION) {
            throw new IllegalArgumentException("解除禁用只能恢复为 IDLE 或 EXCEPTION: " + target);
        }
        return transition(scope, target, FROM_DISABLED, "enable:" + scene, null);
    }

    // ====================================================================== 内部：一次 SQL 的乐观转换

    /**
     * 核心：{@code UPDATE ... SET account_status = :to WHERE <scope> AND account_status IN (:allowedFrom)}。
     * 大集合按 {@link #CHUNK_SIZE} 分块；有行被改且作用域为单一项目时推送设备池变更事件。
     * <p>
     * 走 {@code getMapper().update(null, wrapper)}：返回受影响行数（用于判断是否有行被白名单拒绝），且不传 entity，
     * MP 不会把 @Version 加进 WHERE。仅当影响行数小于本批请求行数时才 SELECT 出被拒绝的设备并记 WARN（见 {@link #warnRejected}）。
     */
    boolean transition(Scope scope, ProjectAccountStatusEnum to, Set<ProjectAccountStatusEnum> allowedFrom,
                       String scene, Long eventId) {
        if (scope == null || !scope.isRestricted()) {
            log.warn("设备状态变更被拒绝：缺少作用范围, scene={}, to={}", scene, to);
            return false;
        }
        if (scope.isEmpty()) {
            return false;
        }
        List<String> fromNames = allowedFrom.stream().map(Enum::name).collect(Collectors.toList());
        boolean any = false;
        List<?> all = scope.wholeProject ? List.of() : new ArrayList<>(new LinkedHashSet<>(scope.primary()));
        int chunks = scope.wholeProject ? 1 : (all.size() + CHUNK_SIZE - 1) / CHUNK_SIZE;
        for (int i = 0; i < chunks; i++) {
            List<?> chunk = scope.wholeProject ? List.of() : all.subList(i * CHUNK_SIZE, Math.min((i + 1) * CHUNK_SIZE, all.size()));
            LambdaUpdateWrapper<DispatchDevicePool> w = new LambdaUpdateWrapper<>();
            scope.apply(w, chunk);
            w.in(DispatchDevicePool::getAccountStatus, fromNames);
            // 显式 name() 字符串，规避 MybatisEnumTypeHandler 在 set 子句上的序列化差异（同 DeviceAssignmentService 旧注释）
            w.set(DispatchDevicePool::getAccountStatus, to.name());
            int affected;
            try {
                affected = dispatchDevicePoolRepository.getMapper().update(null, w);
            } catch (Exception e) {
                log.error("设备状态更新异常, scene={}, to={}, scope.projectId={}", scene, to, scope.projectId, e);
                continue;
            }
            any |= affected > 0;
            if (affected <= 0) {
                log.debug("设备状态更新未命中任何行, scene={}, to={}, projectId={}", scene, to, scope.projectId);
            }
            // 整项目作用域事先不知道应有多少行（且 DISABLED 被保留是预期行为），不做被拒绝检查
            if (!scope.wholeProject && affected < chunk.size()) {
                warnRejected(scope, chunk, to, allowedFrom, scene);
            }
        }
        if (any && scope.projectId != null) {
            // 池状态变更后推送，使 DevicePoolWebSocketHandler 立即刷新订阅端数据
            eventPublisher.publishEvent(new DispatchEventChangedEvent(String.valueOf(scope.projectId), eventId));
        }
        return any;
    }

    /** 仅在确有行未被更新时调用：查出这些行当前状态，把「因状态不在白名单而被拒绝」的设备记 WARN（带去重）。 */
    private void warnRejected(Scope scope, List<?> chunk, ProjectAccountStatusEnum to,
                              Set<ProjectAccountStatusEnum> allowedFrom, String scene) {
        try {
            LambdaQueryWrapper<DispatchDevicePool> q = new LambdaQueryWrapper<>();
            scope.applyQuery(q, chunk);
            List<DispatchDevicePool> rows = dispatchDevicePoolRepository.getService().list(q);
            if (CollUtil.isEmpty(rows)) return;
            long now = clock.millis();
            purgeRejectLogCache(now);
            List<String> rejected = new ArrayList<>();
            for (DispatchDevicePool r : rows) {
                ProjectAccountStatusEnum cur = r.getAccountStatus();
                if (cur == null || allowedFrom.contains(cur) || cur == to) continue;
                String key = r.getProjectId() + "|" + r.getDeviceId() + "|" + to + "|" + scene;
                Long last = rejectLogLastAt.get(key);
                if (last != null && now - last < REJECT_LOG_DEDUP_MILLIS) continue;
                rejectLogLastAt.put(key, now);
                rejected.add(r.getDeviceId() + "(" + cur + ")");
            }
            if (!rejected.isEmpty()) {
                log.warn("设备状态转换被拒绝（保持原状态）: scene={}, to={}, 允许来源={}, 被拒设备={}",
                        scene, to, allowedFrom, rejected);
            }
        } catch (Exception e) {
            log.debug("统计被拒绝的设备状态转换失败, scene={}", scene, e);
        }
    }

    /** 清理过期的去重项：至多每个窗口清一次；超过硬上限时先清过期项，仍超则整体清空。 */
    private void purgeRejectLogCache(long now) {
        boolean due = now - rejectLogLastPurgeAt >= REJECT_LOG_DEDUP_MILLIS;
        if (!due && rejectLogLastAt.size() < REJECT_LOG_CACHE_MAX) return;
        rejectLogLastPurgeAt = now;
        rejectLogLastAt.values().removeIf(t -> now - t >= REJECT_LOG_DEDUP_MILLIS);
        if (rejectLogLastAt.size() >= REJECT_LOG_CACHE_MAX) {
            rejectLogLastAt.clear();
        }
    }
}

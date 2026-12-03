package cn.callfans.social.api.config.server.impl.dispatch.strategy.content;

import cn.callfans.social.api.config.api.dispatch.model.behavior.BehaviorConfig;
import cn.callfans.social.api.config.api.dispatch.model.behavior.OperationFrequencyConfig;
import cn.callfans.social.api.config.api.dto.dispatch.ContentScheduleConfig;
import cn.callfans.social.api.config.api.dto.dispatch.FirePlan;
import cn.callfans.social.api.config.api.dispatch.model.risk.RiskConfig;
import cn.callfans.social.api.config.api.entities.Account;
import cn.callfans.social.api.config.api.entities.AccountTagOrg;
import cn.callfans.social.api.config.api.entities.DispatchDevicePool;
import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.entities.DispatchEventDevice;
import cn.callfans.social.api.config.api.entities.DispatchJobTask;
import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.entities.DispatchTopic;
import cn.callfans.social.api.config.api.entities.DispatchTopicDevice;
import cn.callfans.social.api.config.api.entities.EventStrategy;
import cn.callfans.social.api.config.api.enums.ContentRhythmEnum;
import cn.callfans.social.api.config.api.enums.DeviceAssignModeEnum;
import cn.callfans.social.api.config.api.enums.EventStrategyEnum;
import cn.callfans.social.api.config.api.enums.EventTypeEnum;
import cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum;
import cn.callfans.social.api.config.api.enums.ProjectEventStatusEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.event.DispatchEventChangedEvent;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import cn.callfans.social.api.config.api.repository.AccountTagOrgRepository;
import cn.callfans.social.api.config.api.repository.DispatchDevicePoolRepository;
import cn.callfans.social.api.config.api.repository.DispatchEventDeviceRepository;
import cn.callfans.social.api.config.api.repository.DispatchEventRepository;
import cn.callfans.social.api.config.api.repository.DispatchJobTaskRepository;
import cn.callfans.social.api.config.api.repository.DispatchTopicDeviceRepository;
import cn.callfans.social.api.config.api.repository.DispatchTopicRepository;
import cn.callfans.social.api.config.api.repository.EventStrategyRepository;
import cn.callfans.social.api.config.server.impl.dispatch.EventFinalStatusPolicy;
import cn.callfans.social.api.config.server.impl.dispatch.DeviceAssignmentService;
import cn.callfans.social.api.config.server.impl.dispatch.DeviceBusyPolicy;
import cn.callfans.social.api.config.server.impl.dispatch.RiskPolicy;
import cn.callfans.social.api.config.server.impl.dispatch.DispatchConstants;
import cn.callfans.social.api.config.server.impl.dispatch.RpaExecutionService;
import cn.callfans.social.api.config.server.impl.dispatch.rhythm.RhythmCalculator;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * 内容策略节奏服务 —— 独立实现，不依赖任何入场逻辑（{@code EntryRhythmEnum}）。
 * <p>
 * 完全同步执行，不使用任何线程 / DelayQueue / 调度线程池 —— 与普通事件执行链路一致，
 * 进入即分发、调 RPA、走原有池状态发布。
 * <p>
 * 流程：
 * <ol>
 *     <li>加载话题池 {@link DispatchTopic} + 设备关联 {@link DispatchTopicDevice}</li>
 *     <li>按事件粒度筛选设备（场景 1：事件绑定；场景 2：项目池随机抽 totalDevices；场景 3：话题强绑定优先级最高）</li>
 *     <li>按话题占比把设备分配到话题，每台设备从内容池选一条 dispatch_content</li>
 *     <li>循环调 {@link RpaExecutionService#executeContentFirePlan} 同步派单</li>
 * </ol>
 * <p>
 * <b>循环数量</b>由 {@code social_dispatch_topic.expansion_count}
 * （{@link DispatchTopic#getExpansionCount()}）控制，每条 (device, topic) 派单循环 N 次
 * （默认 1，不循环）；每次循环重新调 {@link #pickUnusedContentLine} 取下一个未用行号，
 * 由 Redis Set 保证内容不重复。例：5 话题 + 每条 expansion_count=2 → 共 10 次 fire，
 * DB 话题行数仍为 5；同一设备可能被多次选中派发不同行号内容。
 */
@Slf4j
@Service
public class ContentScheduleService {

    @Resource
    private DispatchTopicRepository dispatchTopicRepository;
    @Resource
    private DispatchTopicDeviceRepository dispatchTopicDeviceRepository;
    @Resource
    private  DispatchDevicePoolRepository dispatchDevicePoolRepository;
    @Resource
    private  DeviceAssignmentService deviceAssignmentService;
    @Resource
    private DeviceBusyPolicy deviceBusyPolicy;
    @Resource
    private  RpaExecutionService rpaExecutionService;
    @Resource
    private  DispatchEventRepository dispatchEventRepository;
    @Resource
    private AccountRepository accountRepository;
    @Resource
    private AccountTagOrgRepository accountTagOrgRepository;
    @Resource
    private EventStrategyRepository eventStrategyRepository;
    /**
     * 新增注入：用于查询事件→设备绑定关系（场景1：话题未选设备但事件选设备时使用）。
     */
    @Resource
    private DispatchEventDeviceRepository dispatchEventDeviceRepository;
    /**
     * 新增注入：用于内容策略"不改状态选设备"时排除本事件已分配过的设备（deviceId / deviceIp）。
     * 不注入 {@link DeviceAssignmentService#assignRandomDevices} 复用其排除逻辑，
     * 是因为它会把全部抽中设备一次性置为 ACTIVE，与节奏错位。
     */
    @Resource
    private DispatchJobTaskRepository dispatchJobTaskRepository;
    /**
     * 项目里默认 Redis Bean 是 {@code RedisTemplate<String, Object>}，
     * 注入它即可对 String key/Set 元素直接用 {@code opsForSet()}。
     */
    @Resource
    private RedisTemplate<String, Object> redisTemplate;

    /**
     * Spring 事件发布器：本类历史上用于内容策略选内容阶段提前发布 SEND 事件，但那时
     * DispatchJobTask 还没创建，jobTaskId 留 null → SyncTaskStatusListen 兜底匹配时
     * 会被离场/RC 入场/水位入场等其他任务回调误覆盖主派单的 SEND 记录。
     * <p>
     * 现已迁到 {@code RpaExecutionService.executeContentFirePlan} 里
     * {@code createAndDispatchTaskContent} 拿到 jobTaskId 之后再发 SEND，本字段保留
     * 仅供未来其他事件发布复用。
     */
    @Resource
    private ApplicationEventPublisher eventPublisher;

    /**
     * 事件霸屏派单任务 Redis Key 前缀。
     * <p>
     * 完整 Key = {@code dispatch:event:screen-dominance:{eventId}}，Set 元素是 DispatchJobTask.id 字符串。
     * SyncTaskStatusListen 通过这个 Set 识别哪些任务是霸屏派单，**不再依赖 taskName 后缀**。
     * 霸屏开始时清空，霸屏 fire 时写入；TTL 与事件 endTime 对齐。
     */
    private static final String SCREEN_DOMINANCE_TASK_KEY_PREFIX = "dispatch:event:screen-dominance:";

    /** 进程内调度状态（线程池 / future / watcher / 计数 / 虚拟绑定）统一登记处，带生命周期管理。 */
    @Resource
    private ContentScheduleRegistry registry;
    /** 话题内容取文本 + 去重（Redis Set，异常退化进程内）。 */
    @Resource
    private TopicContentPicker topicContentPicker;

    public ContentScheduleService(DispatchTopicRepository dispatchTopicRepository,
                                  DispatchTopicDeviceRepository dispatchTopicDeviceRepository,
                                  DispatchDevicePoolRepository dispatchDevicePoolRepository,
                                  DeviceAssignmentService deviceAssignmentService,
                                  RpaExecutionService rpaExecutionService) {
        this.dispatchTopicRepository = dispatchTopicRepository;
        this.dispatchTopicDeviceRepository = dispatchTopicDeviceRepository;
        this.dispatchDevicePoolRepository = dispatchDevicePoolRepository;
        this.deviceAssignmentService = deviceAssignmentService;
        this.rpaExecutionService = rpaExecutionService;
    }

    /**
     * 调度入口：加载话题池 → 设备选取（话题强绑定优先）→ 设备→话题分配 → 按节奏延迟派单。
     * <p>
     * 设备选取规则（用户需求）：
     * <ol>
     *     <li>聚合所有 topic.deviceId 非空的设备 → 话题强绑定集合</li>
     *     <li>强绑定集合非空 → <b>只</b> 用这些设备做派单（不参考事件选设备 / 事件绑定设备）</li>
     *     <li>强绑定集合为空 → 退化原逻辑：剩余设备按 totalDevices + assignRandomDevices 从项目池随机抽</li>
     * </ol>
     * <p>
     * 设备→话题分配后按 {@link ContentScheduleConfig#getRhythm()} 节奏计算每台设备的 delaySeconds，
     * 提交到 {@link #rhythmScheduler} 延迟派单；不再同步逐台 dispatch。
     * <p>
     * <b>循环数量</b>由每个话题的 {@link DispatchTopic#getExpansionCount()} 控制，
     * 每条 (device, topic) 派单循环 N 次（默认 1）。每次循环重新调 {@link #pickUnusedContentLine}
     * 取下一个未用行号，由 Redis Set 保证每行内容只发一次。
     * Σ topic.expansionCount = 总 fire 数。
     *
     * @return 实际进入节奏派单的设备 ID 列表；任何提前结束的路径均返回空列表，
     *         由调用方（如 {@code EventExecutionService}）用于决策是否触发后续动作
     */
    public List<String> schedule(DispatchEvent event, DispatchProject project) {
        if (event == null || project == null) {
            return Collections.emptyList();
        }

        // ★ 幂等保护：同一 eventId 已 schedule 过则跳过，避免重复 fire
        //   触发场景：executeEvent() 会被多处调用（XXL-Job 周期触发 / updateEvent、resume /
        //   SyncTaskStatusListen 任务完成回调），未加幂等时每次都会生成完整 FirePlan 列表并提交，
        //   导致同一设备在时间周期末尾被多次派发。
        //   cancelForEvent() / 事件非活跃态分支会清理幂等标记，使后续 resume 时能正常重新调度。
        if (!registry.tryMarkScheduled(event.getId())) {
            log.info("内容策略调度幂等跳过, eventId={}（已 schedule 过，避免重复 fire）", event.getId());
            return Collections.emptyList();
        }

        // 事件不在活跃态直接放弃
        if (isInactiveStatus(event.getEventStatus())) {
            log.info("事件非活跃态，跳过内容策略调度, eventId={}, status={}", event.getId(), event.getEventStatus());
            registry.unmarkScheduled(event.getId());
            return Collections.emptyList();
        }

        // 1) 读配置：话题 + 话题设备关联 → "一行 = 话题的一台设备"
        List<DispatchTopic> topics = dispatchTopicRepository.getService().list(
                new LambdaQueryWrapper<DispatchTopic>()
                        .eq(DispatchTopic::getEventId, event.getId()));
        if (CollUtil.isEmpty(topics)) {
            log.warn("事件 {} 下无话题池（新表），跳过内容策略调度", event.getId());
            registry.unmarkScheduled(event.getId());
            return Collections.emptyList();
        }
        List<LegacyTopicRow> topicPools = loadTopicRows(event, project, topics);
        if (CollUtil.isEmpty(topicPools)) {
            log.warn("事件 {} 下无话题池（关联缺失），跳过内容策略调度", event.getId());
            registry.unmarkScheduled(event.getId());
            return Collections.emptyList();
        }
        ContentScheduleConfig config = parseScheduleConfig(event);

        // 2) 设备选取（强绑 / 混合 / 纯弱绑 / 事件绑定 / 池随机兜底）
        DeviceSelection selection = selectDevices(event, project, topicPools);
        List<String> deviceIds = selection.deviceIds();
        if (CollUtil.isEmpty(deviceIds)) {
            log.warn("事件 {} 下无有效设备，跳过内容策略调度", event.getId());
            return Collections.emptyList();
        }
        log.info("内容策略调度设备集确定, eventId={}, topicBoundUsed={}, 设备数={}, totalDevices={}",
                event.getId(), selection.hasStrong(), deviceIds.size(), event.getTotalDevices());

        // 项目设备池（用于派单时查 deviceIp 等）
        List<DispatchDevicePool> pools = dispatchDevicePoolRepository.getService().list(
                new LambdaQueryWrapper<DispatchDevicePool>()
                        .eq(DispatchDevicePool::getProjectId, project.getId()));

        // 3) 生成计划：设备→话题分配 → 每话题派单数 → 总时长 → FirePlan 列表
        List<Map.Entry<String, LegacyTopicRow>> deviceToTopic = assignAndFilter(event, topicPools, deviceIds, selection);
        recordVirtualBindings(event, deviceToTopic, selection.strongBoundDeviceIds());
        Map<String, Integer> quantityOverride = resolveQuantityOverride(event, config, topics);
        int baseFireCount = deviceToTopic.size();
        ContentFirePlanner.Allocation allocation =
                ContentFirePlanner.allocate(deviceToTopic, quantityOverride, config, event);
        int totalToFire = capByDbTotal(event, allocation.totalToFire());
        long totalDurationSec = computeTotalDurationSec(config, totalToFire, event);
        int durationMinutes = Math.max(1, (int) Math.ceil(totalDurationSec / 60.0));
        config.setDurationMinutes(durationMinutes);
        log.info("内容策略节奏时长确定, eventId={}, baseFireCount={}, totalToFire={}（各 topic 总派单数求和）, " +
                        "interactionDensity={}, totalDurationSec={}, durationMinutes={}",
                event.getId(), baseFireCount, totalToFire,
                config.getInteractionDensity() != null ? config.getInteractionDensity() : DEFAULT_INTERACTION_DENSITY_INT,
                totalDurationSec, durationMinutes);

        // 4) 抽取文本 + 生成 FirePlan（每条 (device, topic) 派 expansionByDeviceTopic 次，round-robin）
        List<FirePlan> plans = ContentFirePlanner.buildPlansTracked(deviceToTopic, allocation.expansionByDeviceTopic(),
                totalToFire, event.getId(),
                (deviceId, assignment) -> resolveDeviceIp(pools, deviceId, assignment),
                idx -> computeDelaySeconds(config, idx, totalToFire, totalDurationSec),
                (assignment, deviceId, physicalN, allowReuse) ->
                        topicContentPicker.pickUnusedContent(assignment, deviceId, event.getId(), physicalN, allowReuse),
                new Random());

        // 5) 登记调度：按节奏延迟提交 + 续派 watcher
        scheduleWithRhythm(event, project, plans);
        // ★ 内容耗尽再发：注册续派 watcher，每 30 秒扫描空闲设备派发下一条未发内容
        scheduleContentContinuationWatcher(event, project);
        // 返回本次实际进入节奏派单的设备 ID 列表（去重；同一设备在多话题里都派单时也只列一次）
        return deviceToTopic.stream()
                .map(Map.Entry::getKey)
                .filter(StrUtil::isNotBlank)
                .distinct()
                .collect(Collectors.toList());
    }

    private static boolean isInactiveStatus(ProjectEventStatusEnum s) {
        return s == ProjectEventStatusEnum.CANCELLED
                || s == ProjectEventStatusEnum.FINISHED
                || s == ProjectEventStatusEnum.FAILED
                || s == ProjectEventStatusEnum.PAUSED;
    }

    /** 设备选取结果：派单设备集 + 强绑设备集 + 是否存在强绑/弱绑话题行。 */
    private record DeviceSelection(List<String> deviceIds, Set<String> strongBoundDeviceIds,
                                   boolean hasStrong, boolean hasWeak) {
    }

    /**
     * 一次性查该事件的话题设备关联并展开成"一行 = 话题的一台设备"。
     * 表中无设备且 topic.deviceType 非空的话题，实时按账号标签解析设备并入候选集
     * （addEvent / updateEvent 不会在保存时实时入库 deviceType 解析出的设备，所以 schedule 时补一遍）。
     */
    private List<LegacyTopicRow> loadTopicRows(DispatchEvent event, DispatchProject project,
                                               List<DispatchTopic> topics) {
        List<DispatchTopicDevice> topicDevices = dispatchTopicDeviceRepository.getService().list(
                new LambdaQueryWrapper<DispatchTopicDevice>()
                        .eq(DispatchTopicDevice::getEventId, event.getId()));
        Map<Long, List<DispatchTopicDevice>> deviceByTopicPk = topicDevices.stream()
                .filter(td -> td.getTopicPkId() != null && StrUtil.isNotBlank(td.getDeviceId()))
                .collect(Collectors.groupingBy(DispatchTopicDevice::getTopicPkId));
        for (DispatchTopic t : topics) {
            if (CollUtil.isEmpty(deviceByTopicPk.get(t.getId()))
                    && StrUtil.isNotBlank(t.getDeviceType())) {
                List<DispatchTopicDevice> resolved = resolveDevicesByDeviceType(t, project);
                if (CollUtil.isNotEmpty(resolved)) {
                    deviceByTopicPk.put(t.getId(), resolved);
                }
            }
        }
        return ContentFirePlanner.expandRows(topics, deviceByTopicPk);
    }

    /**
     * 设备选取 —— 兼容四种场景：
     * (a) 纯强绑：所有 topic 都有 deviceId → 强绑集合即为派单设备集；
     * (b) 混合：强绑 topic 用自己设备 + 弱绑 topic 补 random 到 totalDevices；
     * (c) 纯弱绑：走"事件绑定设备 / 池随机抽"；
     * (d) 事件层绑定设备作为候选集。
     * 最后 deviceIds 仍为空时再按 totalDevices 从项目池随机兜底一次。
     */
    private DeviceSelection selectDevices(DispatchEvent event, DispatchProject project,
                                          List<LegacyTopicRow> topicPools) {
        Set<String> strongBoundDeviceIds = new LinkedHashSet<>();
        List<LegacyTopicRow> weakBoundRows = new ArrayList<>();
        for (LegacyTopicRow row : topicPools) {
            if (StrUtil.isNotBlank(row.getDeviceId())) {
                strongBoundDeviceIds.add(row.getDeviceId());
            } else {
                weakBoundRows.add(row);
            }
        }
        boolean hasStrong = !strongBoundDeviceIds.isEmpty();
        boolean hasWeak = !weakBoundRows.isEmpty();
        // 保留旧变量名（语义不变）：topicBoundUsed 表示"存在强绑话题"
        boolean topicBoundUsed = hasStrong;
        Set<String> topicBoundDeviceIds = strongBoundDeviceIds;

        // R17：强绑设备 / 事件绑定设备也要过滤 DISABLED（绝不派），事件绑定设备再过滤忙/排队。
        //   强绑设备（用户显式指定）若只是「暂时忙」不在这里丢弃——否则其内容份额会永久丢失，
        //   忙/冷却由 fire 前的延后重排处理（fireOnePlan / continueDispatchRound）。
        //   被禁用的强绑设备剔除后，绑定在它上面的话题行不再有设备（该话题本轮不派，日志可查）。
        Set<String> disabledIds = findDisabledDeviceIds(project, strongBoundDeviceIds);
        if (!disabledIds.isEmpty()) {
            log.warn("内容策略: 强绑设备含已禁用设备, 已剔除, eventId={}, disabled={}", event.getId(), disabledIds);
            strongBoundDeviceIds.removeAll(disabledIds);
            hasStrong = !strongBoundDeviceIds.isEmpty();
            topicBoundUsed = hasStrong;
        }

        List<String> deviceIds = new ArrayList<>();
        if (hasStrong) {
            // (a)(b) 强绑 topic 用自己的设备
            deviceIds.addAll(strongBoundDeviceIds);

            // (b) 混合场景：弱绑 topic 补 random 到 totalDevices
            //     例：totalDevices=4、强绑设备=2 → 弱绑补 2 台
            if (hasWeak) {
                int totalDevices = event.getTotalDevices() != null && event.getTotalDevices() > 0
                        ? event.getTotalDevices() : Integer.MAX_VALUE;
                int weakNeeded = totalDevices == Integer.MAX_VALUE ? 0
                        : Math.max(0, totalDevices - strongBoundDeviceIds.size());
                if (weakNeeded > 0) {
                    // ★ 排除已强绑的设备（防止重复派单）
                    Set<String> excluded = new HashSet<>(strongBoundDeviceIds);
                    List<String> randomForWeak = pickIdleDevicesNoStatus(
                            event, project, weakNeeded, excluded);
                    if (CollUtil.isNotEmpty(randomForWeak)) {
                        deviceIds.addAll(randomForWeak);
                        log.info("内容策略[混合·弱绑补random], eventId={}, 强绑设备数={}, 弱绑补={}, totalDevices={}",
                                event.getId(), strongBoundDeviceIds.size(),
                                randomForWeak.size(), totalDevices);
                    } else {
                        log.warn("内容策略[混合·弱绑补random] 抽不到设备, eventId={}, 需要={}, 实际=0",
                                event.getId(), weakNeeded);
                    }
                }
            }
        } else {
            // (c) 纯弱绑：原逻辑
            // 场景1：事件绑定设备（social_dispatch_event_device 表里有记录）
            List<String> eventBoundIds = getEventBoundDeviceIds(event.getId());
            if (CollUtil.isNotEmpty(eventBoundIds)) {
                List<String> validEventIds = filterEventBoundUsable(project, filterByProjectPool(project, eventBoundIds));
                if (CollUtil.isNotEmpty(validEventIds)) {
                    deviceIds.addAll(validEventIds);
                    log.info("内容策略[事件指定设备]选取, eventId={}, 设备数={}",
                            event.getId(), validEventIds.size());
                }
            }

            // 场景2（兜底）：事件没绑设备时，按 totalDevices 从项目设备池随机抽 totalDevices 台
            // ★ 内容策略场景只"选设备"，不立即标 ACTIVE。
            //   assignRandomDevices 会一次性把全部抽中设备置为 ACTIVE，导致
            //   "事件随机 3 台 → 话题执行时 UI 看到 3 台同时活动"，与节奏错位。
            //   pickIdleDevicesNoStatus 按三档优先级（IDLE → ACTIVE 可复用 → EXCEPTION 视风控）选取，
            //   不改 account_status，激活时机交给 scheduleWithRhythm 在 fire 那一刻做。
            if (CollUtil.isEmpty(deviceIds)) {
                int totalDevices = event.getTotalDevices() != null && event.getTotalDevices() > 0
                        ? event.getTotalDevices() : Integer.MAX_VALUE;
                if (totalDevices > 0) {
                    List<String> randomDeviceIds = pickIdleDevicesNoStatus(
                            event, project, totalDevices, topicBoundDeviceIds);
                    if (CollUtil.isNotEmpty(randomDeviceIds)) {
                        deviceIds.addAll(randomDeviceIds);
                        log.info("内容策略[设备池随机·不改状态]选取, eventId={}, totalDevices={}, 命中设备数={}",
                                event.getId(), totalDevices, randomDeviceIds.size());
                    }
                }
            }
        }

        // ★ 兜底：deviceIds 仍为空时，最后再做一次"按 event.totalDevices 池随机"补设备。
        //   场景：事件没有强绑设备、事件层也没绑定设备、三档选择都没命中（resume / 项目池全是
        //   DISABLED / QUEUE 占用 等异常场景常见）。此时仍尝试按 totalDevices
        //   从项目池抽 N 台，确保话题有设备可派。
        if (CollUtil.isEmpty(deviceIds)) {
            int fallbackTotal = event.getTotalDevices() != null && event.getTotalDevices() > 0
                    ? event.getTotalDevices() : Integer.MAX_VALUE;
            if (fallbackTotal > 0) {
                List<String> randomDeviceIds = pickIdleDevicesNoStatus(
                        event, project, fallbackTotal, Collections.emptySet());
                if (CollUtil.isNotEmpty(randomDeviceIds)) {
                    deviceIds.addAll(randomDeviceIds);
                    log.info("内容策略[最后兜底·池随机]选取, eventId={}, totalDevices={}, 命中设备数={}",
                            event.getId(), fallbackTotal, randomDeviceIds.size());
                }
            }
        }


        return new DeviceSelection(deviceIds, strongBoundDeviceIds, hasStrong, hasWeak);
    }

    /** 按"强绑定 + 话题占比"分配设备→话题；纯强绑路径下过滤掉按比例误入的设备。 */
    private List<Map.Entry<String, LegacyTopicRow>> assignAndFilter(DispatchEvent event,
                                                                    List<LegacyTopicRow> topicPools,
                                                                    List<String> deviceIds,
                                                                    DeviceSelection selection) {
        // 返回 List<Map.Entry>，允许同一 deviceId 在多个话题里都派一单
        List<Map.Entry<String, LegacyTopicRow>> deviceToTopic =
                ContentFirePlanner.assignDevicesToTopics(topicPools, deviceIds);
        Set<String> strongBoundDeviceIds = selection.strongBoundDeviceIds();
        if (selection.hasStrong() && !selection.hasWeak()) {
            deviceToTopic.removeIf(e -> !strongBoundDeviceIds.contains(e.getKey()));
            log.info("内容策略[纯强绑]过滤完成, eventId={}, 最终派单设备数={}",
                    event.getId(), deviceToTopic.size());
        } else if (selection.hasStrong()) {
            log.info("内容策略[混合]不过滤, eventId={}, 最终派单设备数={}（含强绑={} + 弱绑补={}）",
                    event.getId(), deviceToTopic.size(),
                    strongBoundDeviceIds.size(),
                    deviceToTopic.size() - deviceToTopic.stream()
                            .filter(e -> strongBoundDeviceIds.contains(e.getKey()))
                            .count());
        }
        return deviceToTopic;
    }

    /**
     * 收集"非强绑"的 (topic, device) 对作为虚拟绑定存入 registry，
     * 供续派 watcher 在 social_dispatch_topic_device 表里查不到时使用（话题未选设备 + 随机分配场景）。
     */
    private void recordVirtualBindings(DispatchEvent event,
                                       List<Map.Entry<String, LegacyTopicRow>> deviceToTopic,
                                       Set<String> strongBoundDeviceIds) {
        Set<String> topicBoundSet = new HashSet<>(strongBoundDeviceIds);
        List<DispatchTopicDevice> virtuals = new ArrayList<>();
        for (Map.Entry<String, LegacyTopicRow> e : deviceToTopic) {
            if (!topicBoundSet.contains(e.getKey())) {
                DispatchTopicDevice vtd = new DispatchTopicDevice();
                vtd.setTopicPkId(e.getValue().topic().getId());
                vtd.setTopicId(e.getValue().topic().getTopicId());
                vtd.setEventId(event.getId());
                vtd.setDeviceId(e.getKey());
                virtuals.add(vtd);
            }
        }
        if (!virtuals.isEmpty()) {
            registry.putVirtualDevices(event.getId(), virtuals);
            log.info("内容策略: 已记录虚拟绑定（话题未选设备→随机分配）, eventId={}, count={}",
                    event.getId(), virtuals.size());
        }
    }

    /**
     * 每个话题的派单数覆盖：优先 event.topicContentQuantity（addEvent 按"密度 × 周期 × 百分比"算出）；
     * 为空（addEvent 没跑 / updateEvent 清空 / 老数据缺字段）时按同一公式兜底计算，
     * 避免退化成 M × N = 1 导致提前结束。
     */
    private Map<String, Integer> resolveQuantityOverride(DispatchEvent event, ContentScheduleConfig config,
                                                         List<DispatchTopic> topics) {
        Map<String, Integer> quantityOverride = parseContentQuantityOverride(event);
        if (quantityOverride.isEmpty()) {
            quantityOverride = ContentFirePlanner.computeQuantityByDensity(config, topics, event);
            if (!quantityOverride.isEmpty()) {
                log.info("内容策略[topicContentQuantity 兜底计算], eventId={}, quantityOverride={}",
                        event.getId(), quantityOverride);
            }
        }
        return quantityOverride;
    }

    /** DB 总量硬截断：totalToFire 不得超过 event.topicContentQuantity 之和（防 addEvent 与 schedule 计算漂移）。 */
    private int capByDbTotal(DispatchEvent event, int totalToFire) {
        Integer expectedFromDb = resolveExpectedFireCountFromDb(event);
        if (expectedFromDb != null && expectedFromDb > 0 && totalToFire > expectedFromDb) {
            log.warn("内容策略[DB 总数硬截断], eventId={}, expansionTotal={}（含 M×N 退化）→ 截断为 DB sum={}。"
                            + "通常原因：topic_content_quantity 的 key 跟 DispatchTopic.topicId 没对上，部分话题走了 M×N 兜底",
                    event.getId(), totalToFire, expectedFromDb);
            return expectedFromDb;
        }
        return totalToFire;
    }

    /** 设备 IP：优先取 topicDevice 上声明的 IP，回退设备池（兼容老数据）。 */
    private static String resolveDeviceIp(List<DispatchDevicePool> pools, String deviceId, LegacyTopicRow assignment) {
        String declaredIp = assignment.getDeviceIp();
        return StrUtil.isNotBlank(declaredIp) ? declaredIp
                : pools.stream().filter(p -> deviceId.equals(p.getDeviceId()))
                        .findFirst().map(DispatchDevicePool::getDeviceIp).orElse(null);
    }

    /**
     * 立即派单入口（霸屏场景）：只派一个话题的内容（"霸屏" = 单话题独占屏幕），并发执行。
     * <p>
     * <b>话题选择</b>：
     * <ul>
     *   <li>{@code topicId} 非空 → 用指定的话题（{@code topicId} 实际是
     *       {@code social_dispatch_topic.id} 主键，业务侧 ID 字符串）</li>
     *   <li>{@code topicId} 为空 → 选 {@code topicRatio} 最高的话题（并列取第一条）</li>
     * </ul>
     * 其它话题<b>不参与派单次数计算</b>，但<b>其设备仍然参与派单</b>（"当其他话题选择了设备或者标签，
     * 也要参与进来霸屏"——其它话题的强绑设备 + deviceType 解析设备都会被合并到霸屏派单设备池里，
     * 内容统一用主话题的）。
     * <p>
     * <b>派单次数</b>（与 addEvent 的 {@code applyContentQuantity} 一致）：
     * <pre>{@code 派单次数 = floor(事件周期（分钟） × 互动密度（条/分钟） × 话题占比 / 100)}</pre>
     * 例：周期 5min × 密度 2条/min × 占比 50% = 5 次派单。
     * <p>
     * <b>设备池构造</b>（去重合并）：
     * <ol>
     *   <li>主话题：{@code social_dispatch_topic_device} 强绑设备 + {@code deviceType} 解析设备</li>
     *   <li>其他话题：只要存在强绑设备 OR {@code deviceType}，也合并进设备池</li>
     *   <li>上述设备池为空 → 事件绑定设备（{@code social_dispatch_event_device}）</li>
     *   <li>事件也没绑设备 → 按 {@code event.totalDevices} 从项目设备池随机抽</li>
     * </ol>
     * <p>
     * <b>派单数→设备分配</b>：base = fires / numDevices；remainder 按顺序补前几台，
     * 例 5 次 / 3 台设备 = 每台 1 次 + 前 2 台多 1 次 → [2, 2, 1]。
     * <p>
     * <b>并发执行</b>：所有派单 {@code delaySeconds=0}，同步派发到 RPA，不走节奏延迟。
     * <p>
     * 受 DB {@code topic_content_quantity} 总量硬上限约束，与 {@link #schedule} 共享同一
     * {@code dispatchedCounter} —— 防止 schedule + 霸屏叠加超发。
     *
     * @param topicId {@code social_dispatch_topic.id} 主键（数字字符串）；
     *                为 null/空时自动选 {@code topicRatio} 最高的话题；
     *                为具体值时只对该话题的内容派单（其它话题的设备也参与设备池合并），
     *                用于"切换霸屏话题"。
     */
    public void scheduleImmediate(DispatchEvent event, DispatchProject project, String topicId) {
        scheduleImmediate(event, project, topicId, null);
    }

    /**
     * 霸屏派单（可选 precomputedFires）。
     *
     * @param precomputedFires 调用方在修改事件前已按公式算出的派单次数。
     *                         非 null 时直接使用，不再在本方法内重算（避免事件状态被改后
     *                         periodMinutes 失效导致回退到 10 而多发）。
     *                         为 null 时按 {@code floor(density × periodMinutes × topicRatio / 100)} 计算。
     */
    public void scheduleImmediate(DispatchEvent event, DispatchProject project, String topicId,
                                  Integer precomputedFires) {
        if (event == null || project == null) {
            return;
        }

        Long eventId = event.getId();

        // 1) 加载事件下所有话题
        List<DispatchTopic> allTopics = dispatchTopicRepository.getService().list(
                new LambdaQueryWrapper<DispatchTopic>().eq(DispatchTopic::getEventId, eventId));
        if (CollUtil.isEmpty(allTopics)) {
            log.warn("事件 {} 下无话题，跳过霸屏派单", eventId);
            return;
        }

        // 2) ★ 锁定霸屏主话题（提供内容）。
        //    topicId 实际是 social_dispatch_topic.id 主键的字符串形式；
        //    解析失败或为空 → 选 topicRatio 最高的话题。
        DispatchTopic lockedTopic = resolveLockedScreenDominanceTopic(allTopics, topicId);
        if (lockedTopic == null) {
            log.warn("事件 {} 下未找到 topicId={} 的主话题, 跳过霸屏派单", eventId, topicId);
            return;
        }

        // 3) 派单次数：优先用调用方预算的 precomputedFires，否则按公式重算
        int fires = resolveScreenDominanceFires(event, lockedTopic, precomputedFires);
        if (fires <= 0) {
            return;
        }
        // R9：霸屏次数 = min(公式 fires, 该话题文本总条数)；文本用完即停，不复用
        fires = capScreenDominanceFires(fires, lockedTopic, eventId);
        if (fires <= 0) {
            return;
        }

        // 4) ★ 设备池 = 主话题设备 ∪ 其他话题设备（去重）。
        //    用户原话："当其他话题选择了设备或者标签，也要参与进来霸屏"——
        //    其它话题只要存在强绑设备或 deviceType 标签解析，设备也加入霸屏派单池。
        List<String> devicePool = resolveScreenDominanceDevicesUnion(lockedTopic, allTopics, event, project);
        if (CollUtil.isEmpty(devicePool)) {
            log.warn("霸屏派单: 设备池为空, eventId={}, 主topicId={}", eventId, lockedTopic.getTopicId());
            return;
        }

        // 5) 硬上限（需在构造 plans 之前确定，buildScreenDominancePlan 用它计算 physicalN）
        AtomicInteger dispatchedCounter = registry.dispatchedCounter(eventId);
        int hardCap = resolveScreenDominanceHardCap(event, lockedTopic, fires);

        // 6) 派单数均匀分配到设备 → 构造 plans
        List<FirePlan> allPlans = buildScreenDominancePlans(lockedTopic, devicePool, eventId, project, hardCap);

        // 7) 并发 fire（delaySeconds=0，同步循环依次投递到 RPA，不走 ScheduledFuture）
        fireScreenDominancePlans(event, project, allPlans, dispatchedCounter, hardCap);
    }

    /**
     * R9：霸屏次数封顶为该话题文本总条数（文本条数为 0 视为无文本约束，保持旧行为）。
     */
    static int capScreenDominanceFires(int fires, DispatchTopic topic, Long eventId) {
        int textCount = ContentFirePlanner.countContentLines(topic);
        if (textCount > 0 && fires > textCount) {
            log.info("霸屏派单次数按话题文本条数封顶, eventId={}, topicId={}, 公式fires={}, 文本条数={}",
                    eventId, topic.getTopicId(), fires, textCount);
            return textCount;
        }
        return fires;
    }

    /**
     * 霸屏派单次数来源：优先用调用方预算的 precomputedFires（在不动 event 的情况下先算好，
     * 避免霸屏开始后 startTime/endTime 漂移导致 periodMinutes 算错）；
     * 否则按 {@code floor(density × periodMinutes × ratio / 100)} 重算，
     * density 取话题表 interaction_intimacy（不是 event.taskData.contentSchedule.interactionDensity）。
     *
     * @return 派单次数；&lt;= 0 表示无需派单（已记日志）
     */
    private int resolveScreenDominanceFires(DispatchEvent event, DispatchTopic lockedTopic, Integer precomputedFires) {
        Long eventId = event.getId();
        int fires;
        if (precomputedFires != null && precomputedFires > 0) {
            fires = precomputedFires;
            log.info("霸屏派单参数[上游预算], eventId={}, 主topicId={}, fires={}",
                    eventId, lockedTopic.getTopicId(), fires);
        } else {
            int ratio = (lockedTopic.getTopicRatio() != null && lockedTopic.getTopicRatio() > 0)
                    ? lockedTopic.getTopicRatio() : 0;
            if (ratio <= 0) {
                log.warn("霸屏派单: 主话题 topicRatio<=0, eventId={}, topicId={}",
                        eventId, lockedTopic.getTopicId());
                return 0;
            }
            // ★ 互动密度从话题表 interactionIntimacy 取（与 schedule() 创建 task 字段一致）
            int density = (lockedTopic.getInteractionIntimacy() != null && lockedTopic.getInteractionIntimacy() > 0)
                    ? lockedTopic.getInteractionIntimacy() : DEFAULT_INTERACTION_DENSITY_INT;
            int periodMinutes = computeScreenDominancePeriodMinutes(event);
            fires = (int) Math.floor((double) density * periodMinutes * ratio / 100.0);
            log.info("霸屏派单参数[本方法重算], eventId={}, 主topicId={}, density={}条/min, period={}min, ratio={}%, fires={}",
                    eventId, lockedTopic.getTopicId(), density, periodMinutes, ratio, fires);
        }
        if (fires <= 0) {
            log.warn("霸屏派单: 主话题派单次数为0, eventId={}, topicId={}",
                    eventId, lockedTopic.getTopicId());
        }
        return fires;
    }

    /**
     * 霸屏硬上限 = 公式 fires（单话题），同时 ≤ DB 事件总配额 dbSum 兜底；无 dbSum 时参考已有 target。
     * 并把结果登记为本事件 target。
     * <p>
     * DB 的 topic_content_quantity 是整个事件 Σ 所有话题的派单数（如 A=5 + B=5 = 10），
     * 霸屏只派单话题 A 的内容，公式 fires=5。旧逻辑用 dbSum=10 当上限会让 schedule 接着把话题 B 的 5 次也派出去，
     * 总计 10 次超发。
     */
    private int resolveScreenDominanceHardCap(DispatchEvent event, DispatchTopic lockedTopic, int fires) {
        Long eventId = event.getId();
        Integer dbSum = resolveExpectedFireCountFromDb(event);
        Integer existingTarget = registry.getTarget(eventId);
        int hardCap;
        if (dbSum != null && dbSum > 0) {
            hardCap = Math.min(fires, dbSum);
        } else if (existingTarget != null && existingTarget > 0) {
            hardCap = Math.min(fires, existingTarget);
        } else {
            hardCap = fires;
        }
        registry.setTarget(eventId, hardCap);
        log.info("霸屏派单[硬上限确定·按公式重算], eventId={}, 主topicId={}, fires(公式)={}, dbSum={}, hardCap={}",
                eventId, lockedTopic.getTopicId(), fires, dbSum, hardCap);
        return hardCap;
    }

    /**
     * 派单数均匀分配到设备：base = hardCap / numDevices；remainder 按顺序补前几台。
     * 用 hardCap 而不是 fires 作基准：避免构造比 hardCap 多的 plan 后在 fire 阶段被硬停，同时保证总派单数 = hardCap。
     */
    private List<FirePlan> buildScreenDominancePlans(DispatchTopic lockedTopic, List<String> devicePool,
                                                     Long eventId, DispatchProject project, int hardCap) {
        int numDevices = devicePool.size();
        int basePerDevice = hardCap / numDevices;
        int remainder = hardCap % numDevices;
        List<FirePlan> allPlans = new ArrayList<>();
        for (int i = 0; i < numDevices; i++) {
            String did = devicePool.get(i);
            int count = basePerDevice + (i < remainder ? 1 : 0);
            for (int j = 0; j < count; j++) {
                FirePlan plan = buildScreenDominancePlan(lockedTopic, did, eventId, project, hardCap);
                if (plan != null && plan.getDispatchContent() == null) {
                    // R9：话题文本已用完（不复用）→ 停止本轮霸屏，已占用的行号随已构造的 plans 派出
                    log.info("霸屏文本已用完, 停止本轮霸屏, eventId={}, topicId={}, 已构造计划={}, hardCap={}",
                            eventId, lockedTopic.getTopicId(), allPlans.size(), hardCap);
                    return allPlans;
                }
                if (plan != null) allPlans.add(plan);
            }
        }
        log.info("霸屏派单[主话题分设备], eventId={}, 主topicId={}, hardCap={}, 设备数={}, 均分={}+rem={}",
                eventId, lockedTopic.getTopicId(), hardCap, numDevices, basePerDevice, remainder);
        return allPlans;
    }

    /**
     * 依次同步下发霸屏 plans。
     * ★ 霸屏单台操作频率：同一设备上一次 fire 还在冷却期内 → 跳过本次 fire
     * （配置来自事件行为策略 BehaviorConfig.operationFrequency，如 "MED_FREQ"）。
     */
    private void fireScreenDominancePlans(DispatchEvent event, DispatchProject project, List<FirePlan> allPlans,
                                          AtomicInteger dispatchedCounter, int hardCap) {
        Long eventId = event.getId();
        OperationFrequencyConfig operationFreq = resolveScreenDominanceOperationFrequency(event);
        int success = 0;
        int screenDominanceSkipped = 0;
        int screenDominanceCooldownSkipped = 0;
        for (FirePlan plan : allPlans) {
            if (dispatchedCounter.get() >= hardCap) {
                screenDominanceSkipped++;
                log.info("霸屏派单[已达target·硬停], eventId={}, dispatched={}/{}, deviceId={}, topicId={}",
                        eventId, dispatchedCounter.get(), hardCap,
                        plan.getDeviceId(), plan.getTopicId());
                break;
            }
            // ★ 单台操作频率冷却：霸屏"主话题分设备"会让同一台设备连发多次，没冷却会让 RPA 在 1s 内被同一脚本多次触发。
            if (operationFreq != null
                    && isDeviceInScreenDominanceCooldown(plan.getDeviceId(), project.getId(), operationFreq)) {
                screenDominanceCooldownSkipped++;
                log.info("霸屏派单[单台频率冷却·跳过], eventId={}, deviceId={}, topicId={}, frequencyType={}, intervalSec={}",
                        eventId, plan.getDeviceId(), plan.getTopicId(),
                        operationFreq.getType(), operationFreq.getMinIntervalSeconds());
                continue;
            }
            try {
                Long jobTaskId = rpaExecutionService.executeContentFirePlan(event, project, plan);
                if (jobTaskId == null) {
                    // 风控拦截 / 无设备 / permit 失败 / 发送失败：未真正派出，不计数
                    registry.recordFireMiss(eventId);
                    releasePlanLine(eventId, plan);
                    log.info("霸屏派单本次未派出, eventId={}, deviceId={}, topicId={}",
                            eventId, plan.getDeviceId(), plan.getTopicId());
                    continue;
                }
                success++;
                dispatchedCounter.incrementAndGet();
                registry.recordFireSuccess(eventId);
                // ★ 霸屏派单：把 dispatchJobTask.id 记录到 Redis Set
                //   key = dispatch:event:screen-dominance:{eventId}，SyncTaskStatusListen 靠它判断霸屏任务。
                markScreenDominanceTask(eventId, jobTaskId);
            } catch (Exception ex) {
                releasePlanLine(eventId, plan);
                log.error("霸屏立即派单异常, eventId={}, topicId={}, deviceId={}",
                        eventId, plan.getTopicId(), plan.getDeviceId(), ex);
            }
        }
        log.info("霸屏立即派单完成, eventId={}, 计划={}, 实际派单={}, 因target硬停跳过={}, 因单台频率冷却跳过={}, hardCap={}, frequencyType={}",
                eventId, allPlans.size(), success, screenDominanceSkipped, screenDominanceCooldownSkipped,
                hardCap, operationFreq != null ? operationFreq.getType() : "未配置");
    }

    /**
     * 霸屏场景：根据 {@code topicId} 字符串（实际是 {@code social_dispatch_topic.id} 主键）
     * 锁定主话题；解析失败或为空 → 选 {@code topicRatio} 最高的话题。
     */
    private DispatchTopic resolveLockedScreenDominanceTopic(List<DispatchTopic> allTopics, String topicId) {
        if (StrUtil.isNotBlank(topicId)) {
            // 优先按 PK 解析（接口传入的是 social_dispatch_topic.id 字符串）
            Long pk = parseLongSilent(topicId);
            if (pk != null) {
                DispatchTopic byId = allTopics.stream()
                        .filter(t -> pk.equals(t.getId()))
                        .findFirst().orElse(null);
                if (byId != null) return byId;
            }
            // 兜底：业务侧 topicId 字符串（旧数据兼容）
            DispatchTopic byBiz = allTopics.stream()
                    .filter(t -> topicId.equals(t.getTopicId()))
                    .findFirst().orElse(null);
            if (byBiz != null) {
                log.info("霸屏派单: topicId={} 未匹配到 PK，按业务 topicId 字符串兜底匹配", topicId);
                return byBiz;
            }
            return null;
        }
        DispatchTopic top = allTopics.stream()
                .filter(t -> t.getTopicRatio() != null && t.getTopicRatio() > 0)
                .max(Comparator.comparingInt(DispatchTopic::getTopicRatio))
                .orElse(null);
        if (top != null) {
            log.info("霸屏派单[topicId为空·自动选主话题], 主topicId={}, ratio={}",
                    top.getTopicId(), top.getTopicRatio());
        }
        return top;
    }

    /** 静默解析 Long，失败返回 null（不抛异常） */
    private static Long parseLongSilent(String s) {
        if (s == null) return null;
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException ignore) {
            return null;
        }
    }

    /**
     * 霸屏场景：合并主话题 + 其他话题的设备，构成派单设备池。
     * <ul>
     *   <li>主话题：{@code social_dispatch_topic_device} 强绑设备 + {@code deviceType} 解析设备</li>
     *   <li>其他话题：只要存在强绑设备 OR {@code deviceType} 标签解析设备，也合并进池</li>
     *   <li>★ 话题池合并后设备数 &lt; {@code event.totalDevices} → 按"ACTIVE+无IN_EXECUTION 优先"补 random 设备，
     *       凑齐事件总设备数；不影响其他路径（deviceSet 空走原事件绑定/池随机兜底；deviceSet ≥ totalDevices 不补）</li>
     *   <li>以上池为空 → 事件绑定设备（{@code social_dispatch_event_device}）</li>
     *   <li>事件也没绑 → 按 {@code event.totalDevices} 从项目设备池随机抽</li>
     * </ul>
     * 返回值保持 LinkedHashSet 的插入顺序（主话题设备在前，其它话题在后），便于日志和分配可追溯。
     */
    private List<String> resolveScreenDominanceDevicesUnion(DispatchTopic mainTopic,
                                                            List<DispatchTopic> allTopics,
                                                            DispatchEvent event,
                                                            DispatchProject project) {
        // LinkedHashSet：去重 + 保留插入顺序（主话题 → 其它话题1 → 其它话题2 ...）
        Set<String> deviceSet = new LinkedHashSet<>();

        // 1) 主话题：强绑设备
        List<DispatchTopicDevice> mainBound = dispatchTopicDeviceRepository.getService().list(
                new LambdaQueryWrapper<DispatchTopicDevice>()
                        .eq(DispatchTopicDevice::getEventId, event.getId())
                        .eq(DispatchTopicDevice::getTopicPkId, mainTopic.getId()));
        int mainBoundCount = collectDeviceIds(mainBound, deviceSet);
        log.info("霸屏派单[设备合并-主话题强绑], eventId={}, 主topicId={}, 设备数={}",
                event.getId(), mainTopic.getTopicId(), mainBoundCount);

        // 2) 主话题：deviceType 解析设备
        int mainLabelCount = 0;
        if (StrUtil.isNotBlank(mainTopic.getDeviceType())) {
            List<DispatchTopicDevice> resolved = resolveDevicesByDeviceType(mainTopic, project);
            mainLabelCount = collectDeviceIds(resolved, deviceSet);
            log.info("霸屏派单[设备合并-主话题deviceType], eventId={}, 主topicId={}, 标签设备数={}",
                    event.getId(), mainTopic.getTopicId(), mainLabelCount);
        }

        // 3) ★ 其它话题：强绑设备 + deviceType 解析设备（用户原话：
        //    "当其他话题选择了设备或者标签，也要参与进来霸屏"）
        for (DispatchTopic other : allTopics) {
            if (other.getId().equals(mainTopic.getId())) continue;  // 跳过主话题
            // 其它话题：强绑设备
            List<DispatchTopicDevice> otherBound = dispatchTopicDeviceRepository.getService().list(
                    new LambdaQueryWrapper<DispatchTopicDevice>()
                            .eq(DispatchTopicDevice::getEventId, event.getId())
                            .eq(DispatchTopicDevice::getTopicPkId, other.getId()));
            int otherBoundCount = collectDeviceIds(otherBound, deviceSet);
            // 其它话题：deviceType 解析设备
            int otherLabelCount = 0;
            if (StrUtil.isNotBlank(other.getDeviceType())) {
                List<DispatchTopicDevice> resolved = resolveDevicesByDeviceType(other, project);
                otherLabelCount = collectDeviceIds(resolved, deviceSet);
            }
            if (otherBoundCount > 0 || otherLabelCount > 0) {
                log.info("霸屏派单[设备合并-其它话题参与], eventId={}, 其他topicId={}, 强绑={}, 标签={}",
                        event.getId(), other.getTopicId(), otherBoundCount, otherLabelCount);
            }
        }

        if (!deviceSet.isEmpty()) {
            // ★ 用户场景：话题选标签 → 标签下 2 台设备，事件 totalDevices=3 → 期望霸屏派单设备 = 2 标签 + 1 random。
            //   补 random 时优先 ACTIVE + 无 IN_EXECUTION 任务（已激活但当前可复用，最贴合霸屏连续派单节奏）。
            //   仅当 deviceSet.size() < totalDevices 时补；不影响其他路径
            //   （deviceSet 空 → 走原事件绑定 / 池随机兜底；deviceSet >= totalDevices → 不补）。
            Integer totalDevicesCfg = event.getTotalDevices();
            if (totalDevicesCfg != null && totalDevicesCfg > 0 && deviceSet.size() < totalDevicesCfg) {
                int need = totalDevicesCfg - deviceSet.size();
                Set<String> excluded = new HashSet<>(deviceSet);
                List<String> randomFill = pickActiveIdleDevicesNoStatus(
                        event, project, need, excluded);
                if (CollUtil.isNotEmpty(randomFill)) {
                    log.info("霸屏派单[设备合并-话题池不足补random], eventId={}, 主topicId={}, "
                                    + "现有设备={}, totalDevices={}, 需补={}, 实际补={}",
                            event.getId(), mainTopic.getTopicId(),
                            deviceSet.size(), totalDevicesCfg, need, randomFill.size());
                    deviceSet.addAll(randomFill);
                } else {
                    log.warn("霸屏派单[设备合并-话题池不足·random抽不到], eventId={}, 主topicId={}, "
                                    + "现有设备={}, totalDevices={}, 需补={}, 降级为话题池现有={}",
                            event.getId(), mainTopic.getTopicId(),
                            deviceSet.size(), totalDevicesCfg, need);
                }
            }
            log.info("霸屏派单[设备来源-话题池合并], eventId={}, 主topicId={}, 总设备数={}",
                    event.getId(), mainTopic.getTopicId(), deviceSet.size());
            return new ArrayList<>(deviceSet);
        }

        // 4) 兜底：事件绑定设备（social_dispatch_event_device 表）
        List<String> eventBoundIds = getEventBoundDeviceIds(event.getId());
        if (CollUtil.isNotEmpty(eventBoundIds)) {
            List<String> validIds = filterByProjectPool(project, eventBoundIds);
            if (CollUtil.isNotEmpty(validIds)) {
                log.info("霸屏派单[设备来源-事件绑定], eventId={}, 主topicId={}, 设备数={}",
                        event.getId(), mainTopic.getTopicId(), validIds.size());
                return validIds;
            }
        }

        // 5) 兜底：事件也没绑设备 → 按 event.totalDevices 从项目池随机抽
        int totalDevices = event.getTotalDevices() != null && event.getTotalDevices() > 0
                ? event.getTotalDevices() : 0;
        if (totalDevices > 0) {
            List<String> randomIds = pickIdleDevicesNoStatus(event, project, totalDevices, Collections.emptySet());
            if (CollUtil.isNotEmpty(randomIds)) {
                log.info("霸屏派单[设备来源-池随机], eventId={}, 主topicId={}, totalDevices={}, 实际抽={}",
                        event.getId(), mainTopic.getTopicId(), totalDevices, randomIds.size());
                return randomIds;
            }
        }

        log.warn("霸屏派单: 设备池为空, eventId={}, 主topicId={}", event.getId(), mainTopic.getTopicId());
        return Collections.emptyList();
    }

    /** 把 DispatchTopicDevice 列表的 deviceId 收集进 Set，返回实际新增数量 */
    private int collectDeviceIds(List<DispatchTopicDevice> devices, Set<String> sink) {
        if (CollUtil.isEmpty(devices)) return 0;
        int before = sink.size();
        for (DispatchTopicDevice td : devices) {
            if (StrUtil.isNotBlank(td.getDeviceId())) sink.add(td.getDeviceId());
        }
        return sink.size() - before;
    }

    /**
     * 霸屏场景：构造单条 FirePlan（按行号去重选内容）。
     * 不入库 DispatchTopicDevice，topicPkId 仅用于内容选择。
     *
     * @param hardCap 霸屏派单硬上限（= 单话题派单数 ≤ DB 事件总配额）。用于计算 physicalN：
     *                让 totalVirtual = M × physicalN >= hardCap，保证内容池全程不耗尽，
     *                不触发 {@link #pickUnusedContentLine} 的"清空 Set 复用"分支。
     *                旧逻辑下 physicalN 取 topic.expansionCount（默认 1），霸屏 fires 远大于 M × 1 时
     *                池子很快耗尽 → 清空 Set 重建 → 下一台设备从虚拟行 1 开始 → 物理行 1 → 多设备重复。
     */
    private FirePlan buildScreenDominancePlan(DispatchTopic topic, String deviceId, Long eventId,
                                   DispatchProject project, int hardCap) {
        if (topic == null || StrUtil.isBlank(deviceId)) return null;
        // 构造虚拟 DispatchTopicDevice 用于 pickUnusedContentLine
        DispatchTopicDevice vtd = new DispatchTopicDevice();
        vtd.setTopicPkId(topic.getId());
        vtd.setTopicId(topic.getTopicId());
        vtd.setEventId(eventId);
        vtd.setDeviceId(deviceId);
        LegacyTopicRow row = new LegacyTopicRow(topic, vtd);
        // ★ 修复：霸屏 physicalN 改为 ceil(hardCap / M)，让 totalVirtual = M × physicalN >= hardCap，
        //   池子全程不耗尽 → 不触发"清空 Set 复用" → 多设备拿到相同物理行号 → 内容重复的 bug 消失。
        //   兜底：topic.expansionCount 至少取 1（保持兼容旧数据）；M=0 时按 1 兜底避免除零。
        int basePhysicalN = topic.getExpansionCount() != null ? topic.getExpansionCount() : 1;
        // R9：不再按 hardCap 放大内容池（文本用完即停、不复用）；hardCap 已被封顶为文本条数。
        int physicalN = Math.max(1, basePhysicalN);
        TopicContentPicker.PickedContent picked =
                topicContentPicker.pickUnusedContent(row, deviceId, eventId, physicalN, false);
        String content = picked == null ? null : picked.content();
        // 查设备 IP
        String deviceIp = dispatchDevicePoolRepository.getService().list(
                new LambdaQueryWrapper<DispatchDevicePool>()
                        .eq(DispatchDevicePool::getProjectId, project.getId())
                        .eq(DispatchDevicePool::getDeviceId, deviceId))
                .stream().findFirst().map(DispatchDevicePool::getDeviceIp).orElse(null);
        // ★ SEND 事件已迁到 RpaExecutionService.executeContentFirePlan 里 createAndDispatchTaskContent
        //   拿到 jobTaskId 之后再发 —— 让 SEND 记录精确归属到具体 DispatchJobTask。

        return FirePlan.builder()
                .deviceId(deviceId)
                .deviceIp(deviceIp)
                .topicId(topic.getTopicId())
                .topicName(topic.getTopicName())
                .dispatchContent(content)
                .interactionIntimacy(topic.getInteractionIntimacy())
                .topicRatio(topic.getTopicRatio())
                .delaySeconds(0)
                .pickedVirtualLine(picked == null ? null : picked.virtualLine())
                .pickedFallbackKey(picked == null ? null : picked.fallbackKey())
                .build();
    }

    /**
     * 未派出（返回 null / 抛异常）时撤销该 plan 占用的内容行，让该行号可被再次取到。
     * 一次占用只撤销一次（plan 上的标记，同步保护）；已派出的 plan 不应调用本方法。
     */
    private void releasePlanLine(Long eventId, FirePlan plan) {
        if (plan == null || plan.getPickedVirtualLine() == null) return;
        synchronized (plan) {
            if (plan.isPickedLineReleased()) return;
            plan.setPickedLineReleased(true);
        }
        topicContentPicker.releasePickedLine(eventId, plan.getTopicId(),
                plan.getPickedVirtualLine(), plan.getPickedFallbackKey());
    }

    /**
     * 霸屏场景：解析互动密度。
     * 旧版曾支持 {@code taskData.contentSchedule.interactionDensity}；按用户最新要求，
     * 互动密度只从 {@link DispatchTopic#getInteractionIntimacy()}（话题表）取，
     * 见 {@code DispatchCoreServiceImpl.computeScreenDominanceFires}。
     */

    /**
     * 霸屏场景：解析事件周期（分钟）。优先 event.startTime/endTime，否则取默认 10 分钟。
     */
    private int computeScreenDominancePeriodMinutes(DispatchEvent event) {
        if (event != null && event.getStartTime() != null && event.getEndTime() != null) {
            long sec = Duration.between(event.getStartTime(), event.getEndTime()).getSeconds();
            if (sec > 0) return Math.max(1, (int) (sec / 60));
        }
        return 10;
    }

    /**
     * 按当前节奏模式计算第 {@code index} 台（共 {@code total} 台）设备的派发延迟秒数。
     * <p>
     * 统一做法：各分支只算<b>归一化时间</b> {@code tNorm ∈ [0,1]}，最后统一乘 T 并 clamp 到 {@code [0, T-1]}。
     * 所有节奏都满足两端锚定：{@code index=0 → 0 秒}（首台立即执行），{@code index=total-1 → 窗口末尾}。
     * <ul>
     *     <li>IMMEDIATE：立即执行（并发），全部返回 0，不铺时间轴。</li>
     *     <li>LINEAR：匀速铺满窗口，{@code tNorm = i / (total-1)}。</li>
     *     <li>WAVE_INCREMENT：多轮脉冲（默认 rounds=3，waveInterval=10s）。
     *         先从 T 中扣掉 {@code (rounds-1) * waveInterval} 的轮间空隙，剩余时长均分给各轮，
     *         轮内再线性铺开 —— 保证总时长严格等于 T，不会溢出后被 clamp 成一坨。</li>
     *     <li>S_LINEAR：逻辑斯蒂反函数。{@code y} 在 {@code [pMin, 1-pMin]} 线性取值，
     *         {@code tNorm = 0.5 + ln(y/(1-y))/k}，其中 {@code pMin = 1/(1+e^(k/2))}。
     *         这样两端恰好落在 0 与 1，中段密集 —— 陡峭度只由 params.steepness 决定，
     *         与 T、设备数完全解耦（旧实现 k=6/T 在设备数 &gt; 20 时会把大批设备算成负数并被压到 0 秒）。</li>
     * </ul>
     */
    /**
     * 默认互动密度：每分钟每台设备执行 10 次（即每 6 秒派一单）。
     * <p>
     * 用户可通过 {@code taskData.contentSchedule.interactionDensity} 覆盖；为 null / &lt;= 0 时取此值。
     * <p>
     * 与节奏的关系：{@code density = totalToFire / T(分钟)}，
     * 即给定 N 台设备，互动密度越高 → 总时长 T 越短，设备派单越密集。
     */
    private static final int DEFAULT_INTERACTION_DENSITY_INT = DispatchConstants.DEFAULT_INTERACTION_DENSITY;

    /**
     * 判断任务是否已到达终态（不可再变更）。
     * <p>
     * 终态 = SUCCESS / FAIL / CANCEL / TIMEOUT；
     * 非终态 = BE_EXECUTED（已建任务未派发）/ IN_QUEUE（队列中）/ IN_EXECUTION（执行中）。
     * <p>
     * 续派 watcher 用此判断设备是否"空闲"可以接下一个派发任务。
     */
    private static boolean isTerminalStatus(TaskStatusEnum status) {
        if (status == null) return true;
        switch (status) {
            case SUCCESS:
            case FAIL:
            case CANCEL:
            case TIMEOUT:
                return true;
            default:
                return false;
        }
    }

    /**
     * 内容策略续派 watcher 间隔（秒）：每 30 秒扫描一次空闲设备，继续派发话题内容池中未发的行。
     */
    private static final long CONTINUATION_INTERVAL_SECONDS = 30L;




    /**
     * 按互动密度反推总派单时长（秒）：
     * <ul>
     *     <li>用户显式指定 {@code durationMinutes} → 直接换算成秒</li>
     *     <li>否则按 {@code density = totalToFire / T(分钟)} 反推：
     *         {@code T(秒) = ceil(totalToFire * 60 / density)}</li>
     *     <li>两者均无 → 退化到 {@link #defaultDurationMinutes(DispatchEvent)}（按事件起止时间）</li>
     * </ul>
     */
    private long computeTotalDurationSec(ContentScheduleConfig config, int totalToFire, DispatchEvent event) {
        return RhythmCalculator.contentTotalDurationSec(config.getDurationMinutes(),
                config.getInteractionDensity(), totalToFire, () -> defaultDurationMinutes(event));
    }

    /**
     * 推荐波数（与前端 {@code getWaveRoundRange(N)[0]} 一致：min 值）
     * <pre>
     *   N           rounds
     *   ≤10         1
     *   ≤30         2
     *   ≤100        3
     *   ≤300        5
     *   &gt;300       10
     * </pre>
     */
    private int getDefaultRounds(int totalDevices) {
        return RhythmCalculator.defaultRounds(totalDevices);
    }

    /**
     * 计算第 {@code index} 台（共 {@code total} 台）设备的派发延迟秒数。
     * <p>
     * 算法完全对齐前端 {@code rhythmCalculator.ts}（保持后端节奏曲线与前端模拟一致）：
     * <ul>
     *     <li>{@code IMMEDIATE}：所有设备同一时刻派发，delay=0</li>
     *     <li>{@code LINEAR}：匀速铺满，{@code delay[i] = round(T * i / max(1, N-1))}</li>
     *     <li>{@code WAVE_INCREMENT}：按 {@code rounds} 均分设备到波，每波设备同时发射，
     *         第 {@code r} 波起始时间 = {@code r * waveInterval}</li>
     *     <li>{@code S_LINEAR}（对应前端的 S_SHAPE）：逆 logistic 函数。
     *         variant A/B 用 {@code k = 6 / T}，variant C 用 {@code k = 12 / T}，
     *         {@code y = i + 1}（1-based 累积台数），{@code t = T/2 - (1/k) * ln(N/y - 1)}；
     *         variant B 额外归一化到 {@code [0, T]}</li>
     * </ul>
     * 互动密度 10 条/分钟由 {@link #computeTotalDurationSec} 反推 T（{@code T = N * 6} 秒）保证。
     */
    private int computeDelaySeconds(ContentScheduleConfig config, int index, int total, long totalDurationSec) {
        return RhythmCalculator.contentDelaySeconds(config.getRhythm(), config.getParams(),
                index, total, totalDurationSec);
    }

    /** params 取正浮点，null / 非数字 / &lt;=0 时回落默认值 */
    private double posDoubleOr(Object o, double defaultValue) {
        if (o == null) return defaultValue;
        try {
            double v = o instanceof Number ? ((Number) o).doubleValue() : Double.parseDouble(o.toString());
            return v > 0 ? v : defaultValue;
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    /**
     * 把按节奏计算好 delaySeconds 的派发计划提交到调度线程池，逐台延迟派单。
     * 不再同步 for 循环，每台设备独立延迟。
     * <p>
     * 跟踪所有提交的 {@link ScheduledFuture}，便于 {@link #cancelForEvent(Long)} 在事件终止时取消未到点的派发。
     */
    private void scheduleWithRhythm(DispatchEvent event, DispatchProject project, List<FirePlan> plans) {
        if (CollUtil.isEmpty(plans)) return;
        Long eventId = event.getId();
        // ★ 派单目标与已派单计数：fire 时若事件状态被风控/离场提前标 FAILED，但 dispatched < target，
        //   仍继续 fire（用户原话："还没到 10 个，事件结束了，帮我解决这个内容"）。
        //   正常情况下 Σ plans.size() == totalToFire == target，到达后即可正常停止。
        registry.setTarget(eventId, plans.size());
        AtomicInteger dispatchedCounter = registry.dispatchedCounter(eventId);

        ContentScheduleRegistry.EventSchedule schedule = registry.beginSchedule(eventId, plans.size());
        int success = 0;
        long submitEpoch = System.currentTimeMillis();
        for (FirePlan plan : plans) {
            try {
                int delaySec = Math.max(0, plan.getDelaySeconds());
                long delayMs = delaySec * 1000L;
                registry.submit(schedule, () -> runFireWithDefer(schedule, event, project, plan, plans.size(),
                        dispatchedCounter, 0), delayMs);

                log.debug("节奏延迟派单已提交, eventId={}, deviceId={}, delaySec={}, topicId={}",
                        event.getId(), plan.getDeviceId(), delaySec, plan.getTopicId());
                success++;
            } catch (Exception ex) {
                registry.fireDone(eventId, schedule);
                log.error("节奏延迟派单提交异常, eventId={}, deviceId={}", event.getId(), plan.getDeviceId(), ex);
            }
        }
        long costMs = System.currentTimeMillis() - submitEpoch;
        log.info("内容策略节奏调度已提交, eventId={}, total={}, success={}, minDelay={}s, maxDelay={}s, costMs={}",
                event.getId(), plans.size(), success,
                plans.stream().mapToInt(FirePlan::getDelaySeconds).min().orElse(0),
                plans.stream().mapToInt(FirePlan::getDelaySeconds).max().orElse(0),
                costMs);
    }

    /**
     * 执行一次 fire；设备忙 / 排队 / 冷却中（R8）则按 {@link DispatchConstants#CONTENT_FIRE_DEFER_MIN_MS} 起延后重新排程
     * （最多 {@link DispatchConstants#CONTENT_FIRE_MAX_DEFERS} 次，之后不再等待直接下发，保证派单数不丢）。
     * 只有最终结束（含提前 return）才 {@code fireDone}，延后期间 future 仍登记在同一 schedule 下，cancelForEvent 可取消。
     */
    void runFireWithDefer(ContentScheduleRegistry.EventSchedule schedule, DispatchEvent event, DispatchProject project,
                          FirePlan plan, int planCount, AtomicInteger dispatchedCounter, int attempt) {
        long deferMs = 0L;
        try {
            deferMs = fireOnePlanOrDefer(event, project, plan, planCount, dispatchedCounter, attempt);
        } finally {
            if (deferMs <= 0L) {
                // 全部延迟任务执行完后 registry 自动释放 future 列表（避免内存只增不减）
                registry.fireDone(event.getId(), schedule);
            }
        }
        if (deferMs > 0L) {
            try {
                registry.submit(schedule, () -> runFireWithDefer(schedule, event, project, plan, planCount,
                        dispatchedCounter, attempt + 1), deferMs);
            } catch (Exception ex) {
                registry.fireDone(event.getId(), schedule);
                log.error("内容 fire 延后重排失败, eventId={}, deviceId={}", event.getId(), plan.getDeviceId(), ex);
            }
        }
    }

    /** 立即派发一条 FirePlan（不做设备忙/冷却延后）；与历史签名保持一致，供不需要延后的调用与测试使用。 */
    private void fireOnePlan(DispatchEvent event, DispatchProject project, FirePlan plan,
                             int planCount, AtomicInteger dispatchedCounter) {
        fireOnePlanOrDefer(event, project, plan, planCount, dispatchedCounter, DispatchConstants.CONTENT_FIRE_MAX_DEFERS);
    }

    /**
     * 节奏到点后执行一条 FirePlan：校验事件状态与派单上限 → （设备忙/排队/冷却则延后）→ 激活设备 → 下发 → 累加已派单计数。
     *
     * @return 大于 0 表示本次未下发、需在该毫秒数后重试；0 表示已处理完（下发 / 放弃）
     */
    private long fireOnePlanOrDefer(DispatchEvent event, DispatchProject project, FirePlan plan,
                                    int planCount, AtomicInteger dispatchedCounter, int attempt) {
        Long eventId = event.getId();
        // ★ fire 前再校验事件状态：若已终止/暂停/失败，直接放弃该 device 的派发
        DispatchEvent latest = dispatchEventRepository.getService().getById(eventId);
        if (latest == null) {
            log.warn("节奏延迟fire时事件已不存在, eventId={}", eventId);
            return 0L;
        }
        ProjectEventStatusEnum currentStatus = latest.getEventStatus();
        Integer target = registry.getTarget(eventId);
        int targetCount = target != null ? target : planCount;
        int alreadyDispatched = dispatchedCounter.get();
        // ★ 硬性上限（双保险）：已派单数 ≥ target 时直接放弃本次 fire，
        //   覆盖所有状态判断。即使 plans 列表异常（> totalToFire）或上游
        //   schedule() 被多次调用叠加，也不会超发到 target 以上。
        if (alreadyDispatched >= targetCount) {
            log.info("节奏延迟fire[已达target·硬停], eventId={}, dispatched={}/{}, status={}",
                    eventId, alreadyDispatched, targetCount, currentStatus);
            return 0L;
        }
        // ★ 事件被标 FAILED/FINISHED 时，若 dispatched < target（用户期望派单次数）仍要 fire。
        //   真正"应该停"的标志是已派单数 ≥ target，而不是事件状态。CANCELLED / PAUSED 才放弃。
        //   【B8 评估后保留】这是有明确业务理由的有意设计（用户原话："还没到 10 个，事件结束了，帮我解决这个内容"）：
        //   tryMaintainEventFinalStatus 只看「已派出的」内容任务，已派任务全终态时事件会被提前收敛成 FINISHED/FAILED，
        //   此时仍有未到点的 fire 计划，必须继续派到 target。终态判定改成「失败率 ≥ 阈值」后只改变事件被标 FAILED 的概率
        //   （更少 FAILED、更多 FINISHED），两者此前就都走本分支，是否继续派单不变。
        boolean overrideFailed = currentStatus == ProjectEventStatusEnum.FAILED || currentStatus == ProjectEventStatusEnum.FINISHED;
        if (currentStatus == ProjectEventStatusEnum.CANCELLED || currentStatus == ProjectEventStatusEnum.PAUSED) {
            log.info("节奏延迟fire时事件非活跃态, 跳过派发, eventId={}, status={}",
                    eventId, currentStatus);
            return 0L;
        }
        if (overrideFailed) {
            log.warn("节奏延迟fire覆盖事件非活跃态, 继续派发以达到 target, "
                            + "eventId={}, status={}, dispatched={}/{}",
                    eventId, currentStatus, alreadyDispatched, targetCount);
        }
        // ★ R8：同一设备上一条内容还在忙 / 排队（IN_EXECUTION/BE_EXECUTED/IN_QUEUE）或仍在单台操作频率冷却期内
        //   → 延后重排，而不是立刻在同一台设备上连发第二条（设备数 < 循环数时的「同机 20s 连发」）。
        if (attempt < DispatchConstants.CONTENT_FIRE_MAX_DEFERS) {
            long waitMs = deviceFireWaitMs(latest, project, plan.getDeviceId());
            if (waitMs > 0L) {
                log.info("节奏fire延后(设备忙/排队/冷却), eventId={}, deviceId={}, topicId={}, attempt={}/{}, waitMs={}",
                        eventId, plan.getDeviceId(), plan.getTopicId(), attempt + 1,
                        DispatchConstants.CONTENT_FIRE_MAX_DEFERS, waitMs);
                return waitMs;
            }
        }
        // ★ 节奏到点 fire 这一刻才把这台设备标 ACTIVE，与 UI "活动中" 状态对齐
        //   任务完成后的 IDLE 释放仍由 SyncTaskStatusListen 走原 releaseDevices 路径负责。
        try {
            deviceAssignmentService.markDevicesActive(
                    Collections.singletonList(plan.getDeviceId()), project.getId());
        } catch (Exception ex) {
            log.warn("节奏fire前置激活失败(不影响主流程), eventId={}, deviceId={}",
                    eventId, plan.getDeviceId(), ex);
        }
        // ★ 二次检查：在标记 ACTIVE 与 fire 之间，可能其他线程已经 fire 并累加了计数器
        int beforeFire = dispatchedCounter.get();
        if (beforeFire >= targetCount) {
            log.info("节奏延迟fire[race·已达target·硬停], eventId={}, dispatched={}/{}, deviceId={}",
                    eventId, beforeFire, targetCount, plan.getDeviceId());
            return 0L;
        }
        try {
            Long jobTaskId = rpaExecutionService.executeContentFirePlan(latest, project, plan);
            if (jobTaskId == null) {
                // ★ 返回 null = 未真正派出（风控拦截 / 无设备 / permit 失败 / 发送失败），不计入已派
                registry.recordFireMiss(eventId);
                releasePlanLine(eventId, plan);
                log.info("节奏延迟派单本次未派出, eventId={}, deviceId={}, topicId={}",
                        eventId, plan.getDeviceId(), plan.getTopicId());
                return 0L;
            }
            dispatchedCounter.incrementAndGet();
            registry.recordFireSuccess(eventId);
        } catch (Exception ex) {
            registry.recordFireMiss(eventId);
            releasePlanLine(eventId, plan);
            log.error("节奏延迟派单异常, eventId={}, deviceId={}", eventId, plan.getDeviceId(), ex);
        }
        return 0L;
    }

    /** 该事件是否已在内存中登记过派发计划（事件被编辑后据此决定是否需要 {@link #cancelForEvent}）。 */
    public boolean hasScheduledPlan(Long eventId) {
        return registry.hasEventState(eventId);
    }

    /**
     * 取消某事件下所有未到点的节奏派发。事件终止时调用，避免终止后还在 fire。
     * 同时清幂等位，让事件（如暂停后续运行）能重新 schedule。
     */
    public void cancelForEvent(Long eventId) {
        if (eventId == null) return;
        // future / watcher / 虚拟绑定 / 幂等标记 / 目标与已派计数：统一由 registry 清理
        registry.cancelEvent(eventId);
        // ★ 清理 fallback 内容选取状态（eventId 对应所有 topicId 的 cursor / usedSet）
        topicContentPicker.clearFallbackForEvent(eventId);
    }

    /**
     * 注册续派 watcher：每 {@link #CONTINUATION_INTERVAL_SECONDS} 秒扫描一次本事件下的话题设备，
     * 对"已空闲"（上一条任务不在 IN_EXECUTION）的设备立即派发下一条未发的内容行。
     * <p>
     * 触发条件（每轮 watcher 内）：
     * <ul>
     *     <li>设备绑定了话题；</li>
     *     <li>设备没有正在进行中的任务（last task 状态 ∈ {SUCCESS, FAIL, CANCEL, TIMEOUT, BE_EXECUTED, IN_QUEUE, NULL}）；</li>
     *     <li>话题内容池还有未发的行（Redis Set 行号去重）。</li>
     * </ul>
     * 终止条件：内容池所有行都派发过；或事件终止（{@link #cancelForEvent} 取消 watcher）。
     * <p>
     * 幂等保护：同一事件只注册一个 watcher，重复注册会覆盖旧的（避免并发 watcher）。
     */
    private void scheduleContentContinuationWatcher(DispatchEvent event, DispatchProject project) {
        if (event == null || project == null || event.getId() == null) {
            return;
        }

        // ★ 修复：事件有 topic_content_quantity 配置时，不启动续派 watcher
        //   原因：topic_content_quantity 是 addEvent 按密度公式算出的最终派单次数（JSON map per topic），
        //   main schedule 已经按这个 target 精确计算并派发完毕（10 fires / 4 devices = 2~3 per device）。
        //   watcher 默认每 30 秒对"空闲设备 + 未发内容"再发一轮，会无视 topic_content_quantity 目标，
        //   实测表现：target=10 时实际发 12 次（多 2 次是 watcher 续派）。
        //   兜底：无 topic_content_quantity 的事件保持原行为（兜底路径用 M × N 算派单数，可能有富余内容需 watcher 续派）。
        Map<String, Integer> quantityOverride = parseContentQuantityOverride(event);
        if (CollUtil.isNotEmpty(quantityOverride)) {
            log.info("续派 watcher 跳过: 事件 {} 有 topic_content_quantity 配置 ({} 个 topic), main schedule 已按 target 派完, 不需要续派",
                    event.getId(), quantityOverride.size());
            return;
        }

        Long eventId = event.getId();
        // 同一事件已存在 watcher 时 registry 先取消旧的（幂等保护，避免重入 schedule 时多 watcher 并发）
        registry.registerWatcher(eventId, () -> {
            try {
                continueDispatchRound(event, project);
            } catch (Exception ex) {
                log.error("续派 watcher 异常, eventId={}", eventId, ex);
            }
        }, CONTINUATION_INTERVAL_SECONDS);
        log.info("续派 watcher 已注册, eventId={}, intervalSec={}", eventId, CONTINUATION_INTERVAL_SECONDS);
    }

    /**
     * 续派一轮：扫描本事件下的强绑话题设备，对空闲设备派发下一条未发的内容行。
     * <p>
     * 流程：
     * <ol>
     *     <li>查事件下的话题强绑设备；</li>
     *     <li>对每台设备查它在本事件下的最新任务状态，过滤出"空闲"（非 IN_EXECUTION）设备；</li>
     *     <li>对每台空闲设备，按行号去重选下一条未发的内容（{@link #pickUnusedContentLine}），立即派发；</li>
     *     <li>如果没有任何可派发的内容（所有话题内容池都已耗尽）→ 取消 watcher。</li>
     * </ol>
     */
    private void continueDispatchRound(DispatchEvent event, DispatchProject project) {
        if (event == null || project == null) return;
        Long eventId = event.getId();

        // 本轮开始：日志 INFO 方便排查（之前为 debug 级别，运行时不易看到）
        log.info("续派 watcher: 本轮开始, eventId={}", eventId);

        // 事件状态守卫：已终止/暂停/失败 → 取消 watcher
        DispatchEvent latest = dispatchEventRepository.getService().getById(eventId);
        if (latest == null) {
            cancelWatcherQuietly(eventId);
            return;
        }
        ProjectEventStatusEnum st = latest.getEventStatus();
        if (isInactiveStatus(st)) {
            log.info("续派 watcher: 事件非活跃态, 取消 watcher, eventId={}, status={}", eventId, st);
            cancelWatcherQuietly(eventId);
            return;
        }

        // 连续未派出保护：连续失败达到阈值 → watcher 自行退出，避免对坏设备/坏链路无限重试
        int misses = registry.consecutiveMisses(eventId);
        if (misses >= DispatchConstants.CONTINUATION_MAX_CONSECUTIVE_FAILURES) {
            AtomicInteger counter = registry.peekDispatchedCounter(eventId);
            log.warn("续派 watcher: 连续未派出达上限, 取消 watcher, eventId={}, consecutiveMisses={}, dispatched={}/{}",
                    eventId, misses, counter != null ? counter.get() : 0, registry.getTarget(eventId));
            cancelWatcherQuietly(eventId);
            return;
        }

        List<DispatchTopicDevice> topicDevices = collectContinuationDevices(eventId);
        if (CollUtil.isEmpty(topicDevices)) {
            cancelWatcherQuietly(eventId);
            return;
        }

        Map<String, DispatchJobTask> latestByDevice = latestTaskByDevice(eventId);

        // topicPkId → topic
        Map<Long, DispatchTopic> topicByPk = new HashMap<>();
        List<DispatchTopic> topics = dispatchTopicRepository.getService().list(
                new LambdaQueryWrapper<DispatchTopic>().eq(DispatchTopic::getEventId, eventId));
        for (DispatchTopic t : topics) topicByPk.put(t.getId(), t);

        // 项目设备池（用于 firePlan.deviceIp）
        List<DispatchDevicePool> pools = dispatchDevicePoolRepository.getService().list(
                new LambdaQueryWrapper<DispatchDevicePool>()
                        .eq(DispatchDevicePool::getProjectId, project.getId()));
        Map<String, DispatchDevicePool> poolByDevice = pools.stream()
                .filter(p -> p.getDeviceId() != null)
                .collect(Collectors.toMap(DispatchDevicePool::getDeviceId, p -> p, (a, b) -> a));

        // 对每台强绑设备：若空闲 → 派发下一条；否则跳过（跨话题内容不去重：每行号独立计数）
        ContinuationRound round = new ContinuationRound();
        for (DispatchTopicDevice td : topicDevices) {
            if (td == null || StrUtil.isBlank(td.getDeviceId())) continue;
            String did = td.getDeviceId();
            DispatchJobTask last = latestByDevice.get(did);
            // ★ 关键：设备"上一条任务"未到终态时，不触发续派。
            //   非终态 = BE_EXECUTED / IN_QUEUE / IN_EXECUTION；终态 = SUCCESS / FAIL / CANCEL / TIMEOUT，
            //   或设备从未派过任务 → 允许续派。
            if (last != null && !isTerminalStatus(last.getTaskStatus())) {
                log.info("续派跳过: 设备上一条任务未完成, eventId={}, deviceId={}, lastStatus={}",
                        eventId, did, last.getTaskStatus());
                continue;
            }
            // ★ R8：设备忙/排队（含其它事件的 BE_EXECUTED/IN_QUEUE）或仍在单台操作频率冷却期内 → 本轮跳过，下一轮再续派，
            //   避免同一设备被连续两次续派（不消耗内容行、不计入 idleConsidered，等同「设备仍在忙」）。
            if (deviceFireWaitMs(latest, project, did) > 0L) {
                log.info("续派跳过: 设备忙/排队/冷却中, eventId={}, deviceId={}", eventId, did);
                continue;
            }
            round.idleConsidered++;
            DispatchTopic topic = topicByPk.get(td.getTopicPkId());
            if (topic == null) continue;
            if (!continueOneDevice(latest, project, td, topic, poolByDevice, round)) {
                return; // 已达 target 硬停，watcher 已取消
            }
        }

        // 决策 watcher 是否退出：
        //    a) dispatched > 0                        → 本轮有派发 → 继续下一轮
        //    b) dispatched == 0 && idleConsidered > 0 → 设备空闲但内容耗尽 → 真正结束
        //    c) dispatched == 0 && idleConsidered == 0 → 所有设备都在忙（时序问题）→ 继续等
        log.info("续派 watcher: 本轮汇总, eventId={}, dispatched={}, idleConsidered={}, poolExhausted={}",
                eventId, round.dispatched, round.idleConsidered, round.poolExhausted);
        if (round.dispatched == 0 && round.idleConsidered > 0 && round.poolExhausted) {
            log.info("续派 watcher: 内容池已耗尽, 取消 watcher, eventId={}, idleConsidered={}",
                    eventId, round.idleConsidered);
            cancelWatcherQuietly(eventId);
            // ★ 兜底：内容池耗尽时主动维护事件最终状态，修复"评论任务执行完成后事件状态不维护"问题。
            tryMaintainEventFinalStatus(eventId);
        } else if (round.dispatched == 0 && round.idleConsidered == 0) {
            log.info("续派 watcher: 所有设备仍在忙, 等待下一轮, eventId={}", eventId);
        }
    }

    /** 续派一轮的统计：区分"设备都在忙"与"设备空闲但内容池耗尽"两种本轮 0 派发的根因。 */
    private static final class ContinuationRound {
        int dispatched;
        int idleConsidered;
        /** 假定 true，只要本轮实际取到内容就置 false。 */
        boolean poolExhausted = true;
    }

    /** 续派用的话题设备：DB 强绑设备 + schedule() 阶段记录的虚拟绑定（话题未选设备 + 随机分配的场景）。 */
    private List<DispatchTopicDevice> collectContinuationDevices(Long eventId) {
        List<DispatchTopicDevice> topicDevices = dispatchTopicDeviceRepository.getService().list(
                new LambdaQueryWrapper<DispatchTopicDevice>()
                        .eq(DispatchTopicDevice::getEventId, eventId));
        List<DispatchTopicDevice> virtuals = registry.getVirtualDevices(eventId);
        if (virtuals != null && !virtuals.isEmpty()) {
            topicDevices = new ArrayList<>(topicDevices);
            topicDevices.addAll(virtuals);
        }
        return topicDevices;
    }

    /** 每台设备在事件下的最新任务（按 triggerTime 取最新）。 */
    private Map<String, DispatchJobTask> latestTaskByDevice(Long eventId) {
        List<DispatchJobTask> latestTasks = dispatchJobTaskRepository.getService().list(
                new LambdaQueryWrapper<DispatchJobTask>()
                        .eq(DispatchJobTask::getEventId, eventId)
                        .orderByDesc(DispatchJobTask::getTriggerTime));
        Map<String, DispatchJobTask> latestByDevice = new HashMap<>();
        for (DispatchJobTask t : latestTasks) {
            if (t.getDeviceId() == null) continue;
            String did = String.valueOf(t.getDeviceId());
            DispatchJobTask prev = latestByDevice.get(did);
            if (prev == null
                    || (t.getTriggerTime() != null && prev.getTriggerTime() != null
                        && t.getTriggerTime().isAfter(prev.getTriggerTime()))) {
                latestByDevice.put(did, t);
            }
        }
        return latestByDevice;
    }

    /**
     * 续派一台空闲设备：取下一条未发内容 → 校验 target 硬上限 → 激活设备 → 下发。
     *
     * @return false 表示已达 target 硬上限（watcher 已取消、事件终态已维护），调用方应结束本轮
     */
    private boolean continueOneDevice(DispatchEvent latest, DispatchProject project, DispatchTopicDevice td,
                                      DispatchTopic topic, Map<String, DispatchDevicePool> poolByDevice,
                                      ContinuationRound round) {
        Long eventId = latest.getId();
        String did = td.getDeviceId();
        LegacyTopicRow row = new LegacyTopicRow(topic, td);
        String content;
        TopicContentPicker.PickedContent picked;
        try {
            int physicalN = topic.getExpansionCount() != null ? topic.getExpansionCount() : 1;
            picked = topicContentPicker.pickUnusedContent(row, did, eventId, physicalN, false);
            content = picked == null ? null : picked.content();
        } catch (Exception ex) {
            log.warn("续派: 选内容异常, eventId={}, deviceId={}, topicId={}",
                    eventId, did, topic.getTopicId(), ex);
            return true;
        }
        if (StrUtil.isBlank(content)) {
            // 池子已空（Redis Set 已记录所有行号）→ 跳过；本轮全部设备都跳过则 watcher 退出
            return true;
        }
        round.poolExhausted = false;
        // deviceIp：设备池优先，回退 topicDevice 上声明的 IP。
        // SEND 事件已迁到 RpaExecutionService.executeContentFirePlan 里拿到 jobTaskId 之后再发。
        DispatchDevicePool pool = poolByDevice.get(did);
        String deviceIp = td.getDeviceIp();
        if (pool != null && StrUtil.isNotBlank(pool.getDeviceIp())) {
            deviceIp = pool.getDeviceIp();
        }

        // ★ 续派也要受 DB topic_content_quantity 总量限制："到了次数就不要发起任务了"。
        //   复用 schedule()/scheduleImmediate() 的 dispatchedCounter 与 target：
        //   target 优先级：DB topic_content_quantity 求和 > registry target > Integer.MAX_VALUE（兜底）
        AtomicInteger watcherCounter = registry.peekDispatchedCounter(eventId);
        Integer watcherTarget = registry.getTarget(eventId);
        Integer watcherDbSum = resolveExpectedFireCountFromDb(latest);
        int watcherHardCap;
        if (watcherDbSum != null && watcherDbSum > 0) {
            watcherHardCap = watcherDbSum;
        } else if (watcherTarget != null && watcherTarget > 0) {
            watcherHardCap = watcherTarget;
        } else {
            watcherHardCap = Integer.MAX_VALUE;
        }
        if (watcherCounter != null && watcherCounter.get() >= watcherHardCap) {
            log.info("续派 watcher[已达target·硬停], eventId={}, dispatched={}/{}, target来源={}",
                    eventId, watcherCounter.get(), watcherHardCap,
                    watcherDbSum != null ? "DB topic_content_quantity"
                            : (watcherTarget != null ? "schedule target" : "无（兜底）"));
            // 未派出：撤销刚占用的内容行
            topicContentPicker.releasePickedLine(eventId, topic.getTopicId(), picked.virtualLine(), picked.fallbackKey());
            cancelWatcherQuietly(eventId);
            // ★ 兜底：派单数已达 topic_content_quantity 硬上限时，主动维护事件最终状态
            tryMaintainEventFinalStatus(eventId);
            return false;
        }

        FirePlan plan = FirePlan.builder()
                .deviceId(did)
                .deviceIp(deviceIp)
                .topicId(topic.getTopicId())
                .topicName(topic.getTopicName())
                .dispatchContent(content)
                .interactionIntimacy(topic.getInteractionIntimacy())
                .topicRatio(topic.getTopicRatio())
                .delaySeconds(0)
                .pickedVirtualLine(picked.virtualLine())
                .pickedFallbackKey(picked.fallbackKey())
                .build();
        try {
            deviceAssignmentService.markDevicesActive(
                    Collections.singletonList(did), project.getId());
        } catch (Exception ex) {
            log.warn("续派前置激活失败(不影响主流程), eventId={}, deviceId={}", eventId, did, ex);
        }
        // ★ 二次检查：在 markActive 与 fire 之间再次确认 target，避免与并发 fire 抢超。
        if (watcherCounter != null && watcherCounter.get() >= watcherHardCap) {
            log.info("续派 watcher[race·已达target·硬停], eventId={}, dispatched={}/{}",
                    eventId, watcherCounter.get(), watcherHardCap);
            releasePlanLine(eventId, plan);
            cancelWatcherQuietly(eventId);
            tryMaintainEventFinalStatus(eventId);
            return false;
        }
        try {
            Long jobTaskId = rpaExecutionService.executeContentFirePlan(latest, project, plan);
            if (jobTaskId == null) {
                // 未真正派出：不计数；撤销 pickUnusedContent 时登记的已用行号，让该行可被下一轮再取
                registry.recordFireMiss(eventId);
                releasePlanLine(eventId, plan);
                log.info("续派本次未派出, eventId={}, deviceId={}, topicId={}",
                        eventId, did, topic.getTopicId());
                return true;
            }
            round.dispatched++;
            // 累加 dispatched 计数（与 schedule/scheduleImmediate 共享）
            if (watcherCounter != null) {
                watcherCounter.incrementAndGet();
            }
            registry.recordFireSuccess(eventId);
            log.info("续派成功, eventId={}, deviceId={}, topicId={}, contentLen={}",
                    eventId, did, topic.getTopicId(), content.length());
        } catch (Exception ex) {
            registry.recordFireMiss(eventId);
            releasePlanLine(eventId, plan);
            log.error("续派异常, eventId={}, deviceId={}", eventId, did, ex);
        }
        return true;
    }

    /**
     * 静默取消本事件的续派 watcher（不抛异常、不影响主流程）。
     */
    private void cancelWatcherQuietly(Long eventId) {
        if (eventId == null) return;
        ScheduledFuture<?> w = registry.removeWatcher(eventId);
        if (w != null && !w.isDone()) {
            w.cancel(false);
        }
        registry.recordFireSuccess(eventId); // watcher 结束：清理连续未派出计数，避免泄漏
    }

    /**
     * 评论任务（PL 内容任务）执行完成后主动维护事件最终状态 —— "评论任务执行完成事件状态没维护"的兜底。
     * <p>
     * 触发场景：
     * <ul>
     *     <li>续派 watcher 因"内容池耗尽"或"达到 topic_content_quantity 硬上限"取消时调用；</li>
     *     <li>{@link "SyncTaskStatusListen"} 在每个 PL 评论任务到达终态（SUCCESS/FAIL/CANCEL/TIMEOUT）
     *         的回调里也调用一次，确保内容策略事件能在每个评论任务完成时即时收敛事件状态，
     *         不依赖 watcher 周期性 tick 或 exit 任务跑完。</li>
     * </ul>
     * <p>
     * 设计动机：{@code SyncTaskStatusListen.signalIfEventAllDone} 走
     * {@code expectedTotal = resolveExpectedTaskCount(event)} 判断"是否全部派发完"，而
     * ContentScheduleService 实际派发量由 {@code event.topicContentQuantity} JSON Map 决定，
     * 与 {@code topic.content} 行数、{@code dispatch_topic_device} 行数、{@code event.totalDevices}
     * 都可能不一致：
     * <ul>
     *     <li>expectedTotal 算大 → allTasks.size() < expectedTotal → signalIfEventAllDone
     *         等不到全部派发条件，事件状态停留在 STARTED；</li>
     *     <li>事件下还有 LC 离场任务（triggerType=EVENT）正在执行 → signalIfEventAllDone
     *         看到"不是全部 EVENT 任务终态"，事件状态不会收敛。</li>
     * </ul>
     * 兜底策略：仅看 ContentScheduleService 派发的"内容任务"（triggerType=EVENT 且 taskName
     * 不含 {@code "入场"}/{@code "离场"} 关键字），全部终态则更新事件为 FINISHED/FAILED。
     * exit/entry 任务继续走 SyncTaskStatusListen 的语义不变。
     * <p>
     * 终态判定规则（B8，与 {@code SyncTaskStatusListen.updateEventFinalStatus} 同源：{@link EventFinalStatusPolicy}）：
     * <ul>
     *     <li>失败率 = (FAIL+TIMEOUT) / (内容任务总数 - CANCEL) ≥ 风控失败率阈值（默认 0.2）→ 事件 FAILED</li>
     *     <li>有失败但低于阈值 / 全部成功 → FINISHED；全部 CANCEL → CANCELLED</li>
     * </ul>
     * 防御性：事件已处于终态（FINISHED/FAILED/CANCELLED）直接 return；任一内容任务非终态
     * 也 return（交给 SyncTaskStatusListen 在该任务回调时再收敛）。
     * <p>
     * 幂等：本方法可被多个入口（watcher 取消、PL 任务回调）并发调用，所有更新走"读 event →
     * 判终态 → updateById"流程，重复触发只有第一次会真正改状态，后续进入"事件已终态"分支直接 return。
     */
    public void tryMaintainEventFinalStatus(Long eventId) {
        if (eventId == null) return;
        try {
            DispatchEvent event = dispatchEventRepository.getService().getById(eventId);
            if (event == null) return;
            ProjectEventStatusEnum current = event.getEventStatus();
            if (current == ProjectEventStatusEnum.FINISHED
                    || current == ProjectEventStatusEnum.FAILED
                    || current == ProjectEventStatusEnum.CANCELLED) {
                return;
            }

            List<DispatchJobTask> allTasks = dispatchJobTaskRepository.getService().list(
                    new LambdaQueryWrapper<DispatchJobTask>()
                            .eq(DispatchJobTask::getEventId, eventId));
            if (CollUtil.isEmpty(allTasks)) return;

            // 仅看 ContentScheduleService 派发的"内容任务"：triggerType=EVENT 且 taskName 不含 "入场"/"离场"
            //   - exit 任务：performDeviceExit 创建的 taskName 含 "离场"（RpaExecutionService:1469-1471）
            //   - entry 任务：taskName 含 "入场"
            // 这两类不在本兜底范围，让它们继续走 SyncTaskStatusListen 的统一收敛逻辑
            List<DispatchJobTask> contentTasks = allTasks.stream()
                    .filter(t -> EventTypeEnum.EVENT == t.getTriggerType())
                    .filter(t -> StrUtil.isBlank(t.getTaskName())
                            || (!t.getTaskName().contains("入场")
                                && !t.getTaskName().contains("离场")))
                    .toList();
            if (contentTasks.isEmpty()) {
                log.debug("评论任务收尾: 事件下没有内容任务, 跳过事件状态维护, eventId={}", eventId);
                return;
            }

            // 防御性：所有内容任务必须都是终态，否则放弃更新（交给 SyncTaskStatusListen 后续回调）
            boolean allTerminal = contentTasks.stream().allMatch(t -> {
                if (t == null || t.getTaskStatus() == null) return false;
                TaskStatusEnum s = t.getTaskStatus();
                return s == TaskStatusEnum.SUCCESS
                        || s == TaskStatusEnum.FAIL
                        || s == TaskStatusEnum.CANCEL
                        || s == TaskStatusEnum.TIMEOUT;
            });
            if (!allTerminal) {
                long nonTerminal = contentTasks.stream()
                        .filter(t -> t == null || t.getTaskStatus() == null
                                || !(t.getTaskStatus() == TaskStatusEnum.SUCCESS
                                    || t.getTaskStatus() == TaskStatusEnum.FAIL
                                    || t.getTaskStatus() == TaskStatusEnum.CANCEL
                                    || t.getTaskStatus() == TaskStatusEnum.TIMEOUT))
                        .count();
                log.info("评论任务收尾: 内容任务尚未全部终态, 跳过事件状态维护, eventId={}, 未终态={}",
                        eventId, nonTerminal);
                return;
            }

            long failedCount = contentTasks.stream()
                    .filter(t -> t.getTaskStatus() == TaskStatusEnum.FAIL
                            || t.getTaskStatus() == TaskStatusEnum.TIMEOUT)
                    .count();
            // 统一口径（B8）：失败率 = (FAIL+TIMEOUT)/(总-CANCEL) ≥ 风控阈值 → FAILED；否则 FINISHED；全 CANCEL → CANCELLED
            event.setEventStatus(EventFinalStatusPolicy.resolve(contentTasks,
                    EventFinalStatusPolicy.loadThreshold(eventStrategyRepository, eventId)));
            dispatchEventRepository.getService().updateById(event);
            eventPublisher.publishEvent(new DispatchEventChangedEvent(
                    String.valueOf(event.getProjectId()), eventId));
            log.info("评论任务收尾: 事件最终状态已主动维护, eventId={}, status={}, contentTasks={}, failedCount={}",
                    eventId, event.getEventStatus(), contentTasks.size(), failedCount);
        } catch (Exception ex) {
            log.warn("评论任务收尾: 维护事件状态异常, eventId={}", eventId, ex);
        }
    }

    /**
     * 解析节奏配置 —— 按优先级：
     * <ol>
     *     <li>事件 taskData.contentSchedule 配置（明确指定时优先）</li>
     *     <li>事件入场节奏 entryRhythm 映射为内容节奏（默认行为）：
     *         S_SHAPE → S_LINEAR、IMMEDIATELY → S_LINEAR；
     *         LINEAR → LINEAR；
     *         PULSE → WAVE_INCREMENT</li>
     *     <li>兜底：S_LINEAR</li>
     * </ol>
     * 本版本不做延时，配置保留供后续扩展。
     */
    private ContentScheduleConfig parseScheduleConfig(DispatchEvent event) {
        // 1) 优先用 taskData.contentSchedule
        ContentScheduleConfig fromTaskData = tryParseFromTaskData(event);
        if (fromTaskData != null) {
            return fromTaskData;
        }
        // 2) 按事件入场节奏映射
        ContentScheduleConfig fromEntryRhythm = mapFromEntryRhythm(event);
        if (fromEntryRhythm != null) {
            return fromEntryRhythm;
        }
        // 3) 兜底
        return ContentScheduleConfig.builder()
                .rhythm(ContentRhythmEnum.S_LINEAR)
                .durationMinutes(defaultDurationMinutes(event))
                .build();
    }

    private ContentScheduleConfig tryParseFromTaskData(DispatchEvent event) {
        if (event == null || event.getTaskData() == null) return null;
        Object obj = event.getTaskData().get("contentSchedule");
        if (!(obj instanceof Map)) return null;
        @SuppressWarnings("unchecked")
        Map<String, Object> map = (Map<String, Object>) obj;
        ContentRhythmEnum rhythm = parseContentRhythm(map.get("rhythm"));
        if (rhythm == null) return null;
        Integer duration = toInt(map.get("durationMinutes"));
        Integer density = toInt(map.get("interactionDensity"));
        @SuppressWarnings("unchecked")
        Map<String, Object> params = (Map<String, Object>) map.getOrDefault("params", new HashMap<>());
        return ContentScheduleConfig.builder()
                .rhythm(rhythm)
                .durationMinutes(duration != null ? duration : defaultDurationMinutes(event))
                .interactionDensity(density)
                .params(params)
                .build();
    }

    /**
     * 把 {@code EntryRhythmEnum} 映射为 {@code ContentRhythmEnum}：
     * <ul>
     *     <li>S_SHAPE → S_LINEAR</li>
     *     <li>IMMEDIATELY → IMMEDIATE（立即执行 = 并发，全部 delaySeconds=0）</li>
     *     <li>LINEAR → LINEAR</li>
     *     <li>PULSE → WAVE_INCREMENT</li>
     * </ul>
     * entryRhythm 来源：BEHAVIOR_STRATEGY.content.entryRhythm
     * （addEvent / updateEvent 时由 DispatchCoreServiceImpl 写入，存的是枚举名）。
     */
    private ContentScheduleConfig mapFromEntryRhythm(DispatchEvent event) {
        if (event == null) return null;
        try {
            EventStrategy behavior = eventStrategyRepository.getOne(
                    new LambdaQueryWrapper<EventStrategy>()
                            .eq(EventStrategy::getEventId, event.getId())
                            .eq(EventStrategy::getStrategyType, EventStrategyEnum.BEHAVIOR_STRATEGY));
            if (behavior == null || behavior.getContent() == null) return null;
            Object er = behavior.getContent().get("entryRhythm");
            if (er == null) return null;
            String erName = er.toString();
            ContentRhythmEnum mapped = mapEntryToContentRhythm(erName);
            if (mapped == null) return null;
            return ContentScheduleConfig.builder()
                    .rhythm(mapped)
                    .durationMinutes(defaultDurationMinutes(event))
                    .build();
        } catch (Exception ex) {
            log.warn("按 entryRhythm 映射内容节奏失败, eventId={}", event.getId(), ex);
            return null;
        }
    }

    private static ContentRhythmEnum mapEntryToContentRhythm(String entryRhythm) {
        if (entryRhythm == null) return null;
        switch (entryRhythm) {
            case "S_SHAPE":
                return ContentRhythmEnum.S_LINEAR;
            case "IMMEDIATELY":
                return ContentRhythmEnum.IMMEDIATE;
            case "LINEAR":
                return ContentRhythmEnum.LINEAR;
            case "PULSE":
                return ContentRhythmEnum.WAVE_INCREMENT;
            default:
                return null;
        }
    }

    /**
     * 解析节奏字段：兼容枚举名（"S_LINEAR"）和 i18n key（"dispatch.content.rhythm.s_linear"）。
     * 解析失败返回 null（让上层兜底）。
     */
    private static ContentRhythmEnum parseContentRhythm(Object rh) {
        if (rh == null) return null;
        String s = rh.toString();
        // 直接枚举名
        try {
            return ContentRhythmEnum.valueOf(s);
        } catch (IllegalArgumentException ignore) {
            // 继续尝试 i18n key
        }
        // i18n key 形式
        for (ContentRhythmEnum e : ContentRhythmEnum.values()) {
            if (e.getContent() != null && e.getContent().equalsIgnoreCase(s)) {
                return e;
            }
        }
        return null;
    }

    private int defaultDurationMinutes(DispatchEvent event) {
        if (event.getEndTime() != null && event.getStartTime() != null) {
            long s = Duration.between(event.getStartTime(), event.getEndTime()).getSeconds();
            if (s > 0) return (int) Math.max(1, s / 60);
        }
        return 10;
    }


    /**
     * 解析事件级"每个话题的内容数量"覆盖（来自 addEvent 写入的 JSON）。
     * <p>
     * 字段 {@link DispatchEvent#getTopicContentQuantity()} 是 JSON Map：
     * <pre>{"topicBizId1": 6, "topicBizId2": 4}</pre>
     * 解析失败 / 字段为空 → 返回空 Map（派单侧退化到 topic.expansionCount）。
     */
    private Map<String, Integer> parseContentQuantityOverride(DispatchEvent event) {
        Map<String, Integer> result = new HashMap<>();
        if (event == null) return result;
        String json = event.getTopicContentQuantity();
        if (StrUtil.isBlank(json)) return result;
        try {
            cn.hutool.json.JSONObject obj = JSONUtil.parseObj(json);
            for (String key : obj.keySet()) {
                Object v = obj.get(key);
                if (v instanceof Number) {
                    int n = ((Number) v).intValue();
                    if (n > 0) result.put(key, n);
                } else if (v != null) {
                    try {
                        int n = Integer.parseInt(v.toString());
                        if (n > 0) result.put(key, n);
                    } catch (NumberFormatException ignore) {
                        // 退化：忽略非法条目
                    }
                }
            }
        } catch (Exception ex) {
            log.warn("解析 topicContentQuantity JSON 失败, eventId={}, json={}",
                    event.getId(), json, ex);
        }
        return result;
    }

    /**
     * 从 {@code event.topicContentQuantity}（JSON Map）求和，返回事件真正的派单总数。
     * <p>
     * 与 {@link RpaExecutionService#(DispatchEvent)} 口径一致：
     * 仅当 JSON 非空且至少有一个正数值时才返回；否则返回 null（表示"未启用 DB 总量限制"）。
     * <p>
     * 用作"硬截断上限"：如果按 per-topic override 计算出的 expansionTotal 超过本值（通常是
     * topicId 失配导致部分话题退到 M×N），把 totalToFire 截断到不超过本值，
     * 避免"DB 写 10 但实际派 11"的越界。
     */
    private Integer resolveExpectedFireCountFromDb(DispatchEvent event) {
        if (event == null) return null;
        String json = event.getTopicContentQuantity();
        if (StrUtil.isBlank(json)) return null;
        try {
            cn.hutool.json.JSONObject obj = JSONUtil.parseObj(json);
            int total = 0;
            boolean anyPositive = false;
            for (Object v : obj.values()) {
                int n = 0;
                if (v instanceof Number) n = ((Number) v).intValue();
                else if (v != null) {
                    try { n = Integer.parseInt(v.toString()); } catch (NumberFormatException ignore) {}
                }
                if (n > 0) anyPositive = true;
                total += n;
            }
            return anyPositive ? total : null;
        } catch (Exception ex) {
            log.warn("解析 topicContentQuantity 求和失败, eventId={}, json={}",
                    event != null ? event.getId() : null, json, ex);
            return null;
        }
    }

    /**
     * 标记一个 DispatchJobTask 为霸屏派单（写 Redis Set）。
     * <p>
     * 失败不影响派单主流程 —— 仅打 warn 日志。
     */
    private void markScreenDominanceTask(Long eventId, Long jobTaskId) {
        if (eventId == null || jobTaskId == null) return;
        String key = SCREEN_DOMINANCE_TASK_KEY_PREFIX + eventId;
        try {
            redisTemplate.opsForSet().add(key, String.valueOf(jobTaskId));
            setScreenDominanceTtl(key, eventId);
        } catch (Exception ex) {
            log.warn("标记霸屏任务失败, key={}, jobTaskId={}", key, jobTaskId, ex);
        }
    }

    private void setScreenDominanceTtl(String key, Long eventId) {
        try {
            long ttlSec = 86400L;
            DispatchEvent ev = eventId != null ? dispatchEventRepository.getService().getById(eventId) : null;
            if (ev != null && ev.getEndTime() != null) {
                long remaining = Duration.between(LocalDateTime.now(), ev.getEndTime()).getSeconds();
                ttlSec = Math.max(60L, remaining + 86400L);
            }
            redisTemplate.expire(key, Duration.ofSeconds(ttlSec));
        } catch (Exception ex) {
            log.warn("设置霸屏key TTL失败, key={}", key, ex);
        }
    }

    /**
     * 解析霸屏派单用的"单台操作频率"配置 —— 来自事件行为策略 {@code BehaviorConfig.operationFrequency}。
     * <p>
     * 行为策略结构参考 {@link cn.callfans.social.api.config.api.dispatch.model.behavior.BehaviorConfig}：
     * 内容是 JSON Map，键 {@code operationFrequency} 对应 {@link OperationFrequencyConfig}。
     * <p>
     * 兜底：未配置或解析失败 → 返回 null（调用方视为不启用单台频率冷却，不影响原霸屏派单节奏）。
     */
    private OperationFrequencyConfig resolveScreenDominanceOperationFrequency(DispatchEvent event) {
        if (event == null) return null;
        try {
            List<EventStrategy> strategies = eventStrategyRepository.getService().list(
                    new LambdaQueryWrapper<EventStrategy>()
                            .eq(EventStrategy::getEventId, event.getId())
                            .eq(EventStrategy::getStrategyType, EventStrategyEnum.BEHAVIOR_STRATEGY));
            if (CollUtil.isEmpty(strategies)) return null;
            BehaviorConfig bcfg = BehaviorConfig.fromMap(strategies.get(0).getContent());
            OperationFrequencyConfig freq = bcfg.getOperationFrequency();
            if (freq != null) {
                freq.ensureDefaults();
            }
            return freq;
        } catch (Exception ex) {
            log.warn("霸屏派单解析单台操作频率配置异常, eventId={}", event.getId(), ex);
            return null;
        }
    }

    /**
     * 内容派单的单台操作频率：优先事件行为策略 operationFrequency；未配置（或无间隔）时用
     * {@link DispatchConstants#CONTENT_DEVICE_MIN_INTERVAL_SECONDS} 秒的最小间隔兜底（无抖动）。
     */
    OperationFrequencyConfig resolveContentOperationFrequency(DispatchEvent event) {
        OperationFrequencyConfig freq = resolveScreenDominanceOperationFrequency(event);
        if (freq != null && freq.getMinIntervalSeconds() != null) {
            return freq;
        }
        OperationFrequencyConfig def = new OperationFrequencyConfig();
        def.setMinIntervalSeconds(DispatchConstants.CONTENT_DEVICE_MIN_INTERVAL_SECONDS);
        return def;
    }

    /**
     * 内容 fire / 续派前判断设备还要等多久（毫秒）：设备忙或排队（IN_EXECUTION/BE_EXECUTED/IN_QUEUE）→ 至少
     * {@link DispatchConstants#CONTENT_FIRE_DEFER_MIN_MS}；仍在单台操作频率冷却期 → 冷却剩余时间（不小于该下限）；否则 0。
     */
    long deviceFireWaitMs(DispatchEvent event, DispatchProject project, String deviceId) {
        if (StrUtil.isBlank(deviceId) || project == null) return 0L;
        try {
            long waitMs = 0L;
            if (deviceBusyPolicy != null
                    && deviceBusyPolicy.findBusyOrQueuedDeviceIds(Collections.singletonList(deviceId)).contains(deviceId)) {
                waitMs = DispatchConstants.CONTENT_FIRE_DEFER_MIN_MS;
            }
            long cool = deviceCooldownRemainingSec(deviceId, project.getId(), resolveContentOperationFrequency(event));
            if (cool > 0L) {
                waitMs = Math.max(waitMs, Math.max(cool * 1000L, DispatchConstants.CONTENT_FIRE_DEFER_MIN_MS));
            }
            return waitMs;
        } catch (Exception ex) {
            log.warn("内容 fire 设备忙/冷却判断异常, 按不等待处理, eventId={}, deviceId={}",
                    event != null ? event.getId() : null, deviceId, ex);
            return 0L;
        }
    }

    /**
     * 霸屏派单专用：判断设备是否在单台操作频率冷却期内。
     * <p>
     * 语义与 {@link DeviceAssignmentService#"filterByOperationFrequency"} 一致：
     * <ul>
     *     <li>冷却期起点 = 该设备最近一条任务的 finishTime（已完成），兜底 triggerTime（IN_EXECUTION）；</li>
     *     <li>冷却期阈值 = {@link OperationFrequencyConfig#computeActualInterval}（含 jitter）；</li>
     *     <li>判断 = (now - 最近任务时间) >= interval → 不在冷却；否则在冷却，跳过本次 fire。</li>
     * </ul>
     * <p>
     * 限定 {@code lastTime > cutoff}（cutoff = max(jitter上限 + 60s, 300s)）避免冷数据干扰；
     * 不限定 eventId/projectId，确保跨事件也生效（与 DeviceAssignmentService 行为对齐）。
     * <p>
     * 失败兜底：解析异常 → 返回 false（不冷却），避免一次 DB 抖动让整个霸屏派单挂掉。
     */
    private boolean isDeviceInScreenDominanceCooldown(String deviceId, Long projectId,
                                                      OperationFrequencyConfig freq) {
        return deviceCooldownRemainingSec(deviceId, projectId, freq) > 0L;
    }

    /** 同 {@link #isDeviceInScreenDominanceCooldown}，返回冷却剩余秒数（不在冷却 / 无法判断返回 0）。 */
    long deviceCooldownRemainingSec(String deviceId, Long projectId, OperationFrequencyConfig freq) {
        if (StrUtil.isBlank(deviceId) || freq == null || freq.getMinIntervalSeconds() == null) {
            return 0L;
        }
        Long deviceIdLong;
        try {
            deviceIdLong = Long.valueOf(deviceId);
        } catch (NumberFormatException e) {
            return 0L;
        }
        try {
            double maxJitter = freq.getJitterMax() != null ? freq.getJitterMax() : 1.3;
            int maxInterval = (int) Math.ceil(freq.getMinIntervalSeconds() * maxJitter);
            LocalDateTime cutoff = LocalDateTime.now().minusSeconds(Math.max(maxInterval + 60, 300));

            // 1. 优先以 finishTime 为准（任务完成时间即为冷却期起点）
            DispatchJobTask last = dispatchJobTaskRepository.getService().getOne(
                    new LambdaQueryWrapper<DispatchJobTask>()
                            .eq(DispatchJobTask::getDeviceId, deviceIdLong)
                            .isNotNull(DispatchJobTask::getFinishTime)
                            .gt(DispatchJobTask::getFinishTime, cutoff)
                            .orderByDesc(DispatchJobTask::getFinishTime)
                            .last("LIMIT 1"));
            // 2. 兜底用 triggerTime（IN_EXECUTION 等尚未结束的任务）
            if (last == null) {
                last = dispatchJobTaskRepository.getService().getOne(
                        new LambdaQueryWrapper<DispatchJobTask>()
                                .eq(DispatchJobTask::getDeviceId, deviceIdLong)
                                .gt(DispatchJobTask::getTriggerTime, cutoff)
                                .orderByDesc(DispatchJobTask::getTriggerTime)
                                .last("LIMIT 1"));
            }
            if (last == null) {
                return 0L; // 没找到最近任务，不在冷却
            }

            long seed = Math.abs(deviceId.hashCode() ^ LocalDateTime.now().getMinute());
            int intervalSec = freq.computeActualInterval(seed);
            LocalDateTime lastTime = last.getFinishTime() != null ? last.getFinishTime() : last.getTriggerTime();
            long elapsedSec = Duration.between(lastTime, LocalDateTime.now()).getSeconds();
            return Math.max(0L, intervalSec - elapsedSec);
        } catch (Exception ex) {
            log.warn("霸屏单台操作频率冷却检查异常, deviceId={}, projectId={}, frequencyType={}",
                    deviceId, projectId,
                    freq.getType() != null ? freq.getType() : "未知", ex);
            return 0L; // 异常兜底：不冷却，避免阻塞霸屏派单
        }
    }

    /**
     * 内容策略执行时（{@link #schedule} / {@link #scheduleImmediate}）：按 {@link DispatchTopic#getDeviceType()}
     * 实时解析账号标签 → 账号 → 设备，作为该 topic 的设备候选。
     * <p>
     * 调用时机：当 {@code social_dispatch_topic_device} 中该 topic 无设备时，实时按 deviceType 解析补设备；
     * 表里有设备时直接用表数据（不再二次解析，避免重复）。
     * <p>
     * 链路：{@code social_account_tag_org.tagId → accountId → Account.deviceId → DispatchDevicePool（项目下、非 EXCEPTION）}。
     * 不写库（只读），不入 {@code social_dispatch_topic_device}；下次 addEvent / updateEvent 保存时再持久化。
     */
    private List<DispatchTopicDevice> resolveDevicesByDeviceType(DispatchTopic topic,
                                                                  DispatchProject project) {
        if (topic == null || project == null) return Collections.emptyList();
        String deviceType = topic.getDeviceType();
        if (StrUtil.isBlank(deviceType)) return Collections.emptyList();

        List<String> accountTagIds = Arrays.stream(deviceType.split(","))
                .map(String::trim)
                .filter(StrUtil::isNotBlank)
                .toList();
        if (CollUtil.isEmpty(accountTagIds)) return Collections.emptyList();

        try {
            List<Long> tagIdLongs = accountTagIds.stream()
                    .map(id -> {
                        try { return Long.parseLong(id); }
                        catch (NumberFormatException e) { return null; }
                    })
                    .filter(Objects::nonNull)
                    .toList();
            if (CollUtil.isEmpty(tagIdLongs)) return Collections.emptyList();

            // 标签 → 账号
            List<Long> accountIds = accountTagOrgRepository.getService().list(
                            new LambdaQueryWrapper<AccountTagOrg>()
                                    .in(AccountTagOrg::getTagId, tagIdLongs))
                    .stream().map(AccountTagOrg::getAccountId).distinct().toList();
            if (CollUtil.isEmpty(accountIds)) {
                log.info("resolveDevicesByDeviceType: 标签无关联账号, topicId={}, tagIds={}",
                        topic.getTopicId(), accountTagIds);
                return Collections.emptyList();
            }

            // 账号 → 设备 ID
            List<String> deviceIds = accountRepository.getService().list(
                            new LambdaQueryWrapper<Account>()
                                    .in(Account::getId, accountIds)
                                    .isNotNull(Account::getDeviceId)
                                    .ne(Account::getDeviceId, "-")
                                    .ne(Account::getDeviceId, ""))
                    .stream()
                    .map(Account::getDeviceId)
                    .filter(StrUtil::isNotBlank)
                    .distinct()
                    .toList();
            if (CollUtil.isEmpty(deviceIds)) {
                log.info("resolveDevicesByDeviceType: 标签下账号无绑定设备, topicId={}, accountCount={}",
                        topic.getTopicId(), accountIds.size());
                return Collections.emptyList();
            }

            // 设备 ID → 项目下设备池
            List<DispatchDevicePool> pools = dispatchDevicePoolRepository.getService().list(
                    new LambdaQueryWrapper<DispatchDevicePool>()
                            .eq(DispatchDevicePool::getProjectId, project.getId())
                            .in(DispatchDevicePool::getDeviceId, deviceIds)
                            .ne(DispatchDevicePool::getAccountStatus, ProjectAccountStatusEnum.EXCEPTION));
            if (CollUtil.isEmpty(pools)) {
                log.info("resolveDevicesByDeviceType: 解析的设备不在项目池, topicId={}, projectId={}",
                        topic.getTopicId(), project.getId());
                return Collections.emptyList();
            }

            // 构造虚拟 DispatchTopicDevice（不入库，仅在内存给 schedule/scheduleImmediate 用）
            List<DispatchTopicDevice> result = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            for (DispatchDevicePool pool : pools) {
                String did = pool.getDeviceId();
                if (StrUtil.isBlank(did) || !seen.add(did)) continue;
                DispatchTopicDevice td = new DispatchTopicDevice();
                td.setTopicPkId(topic.getId());
                td.setTopicId(topic.getTopicId());
                td.setEventId(topic.getEventId());
                td.setDeviceId(did);
                td.setDeviceIp(pool.getDeviceIp());
                td.setAccountName(pool.getAccountName());
                if (!tagIdLongs.isEmpty()) td.setTagId(tagIdLongs.get(0));
                result.add(td);
            }
            log.info("resolveDevicesByDeviceType: 实时解析完成, topicId={}, tagIds={}, newDevices={}",
                    topic.getTopicId(), accountTagIds, result.size());
            return result;
        } catch (Exception ex) {
            log.error("resolveDevicesByDeviceType 异常, topicId={}, tagIds={}", topic.getTopicId(), accountTagIds, ex);
            return Collections.emptyList();
        }
    }

    private Integer toInt(Object o) {
        return RhythmCalculator.toInt(o);
    }

    /**
     * 内容策略专用：按三档优先级从项目设备池选设备，<b>不</b>改 account_status、不 publish 事件。
     * <p>
     * <b>优先级</b>（从前向后填充，达到 {@code count} 即停）：
     * <ol>
     *     <li><b>空闲（IDLE）</b>：{@code accountStatus = IDLE}——设备从未被激活，最干净</li>
     *     <li><b>水位空闲（ACTIVE）</b>：{@code accountStatus = ACTIVE} 且在本事件下最新任务
     *         (a) 已终态 (SUCCESS / FAIL / CANCEL / TIMEOUT) 或 (b) 从未有过任务——
     *         水位已标 ACTIVE 但当前真正可复用</li>
     *     <li><b>异常（EXCEPTION）</b>：{@code accountStatus = EXCEPTION}——
     *         仅当事件风控策略 {@code RiskConfig.deviceException.excludeEnabled = false}
     *         （即前端配置的 {@code deviceExclusion: false}）时才入选；
     *         默认排除</li>
     * </ol>
     * 每档内部随机洗牌后按上述优先级顺序填满，跨档保留随机性。
     * <p>
     * 与 {@link DeviceAssignmentService#assignRandomDevices} 的差异：后者在选完后会立刻
     * 把全部命中设备标 ACTIVE，导致"事件随机抽 N 台 → UI 立即看到 N 台同时活动"，与节奏错位。
     * 本方法只做"挑选"，激活由 {@link #scheduleWithRhythm} 在每台 fire 那一刻单独标 ACTIVE。
     * <p>
     * DISABLED 设备永远排除；外部传入的 {@code excludeDeviceIds}（如话题强绑设备）也排除。
     * QUEUE 等"占用中"状态既不算 IDLE、也不算水位空闲，本轮不入选。
     *
     * @return 选中的设备 ID 列表（按选入顺序：先 tier1、后 tier2、再 tier3）；不命中返回空列表
     */
    private List<String> pickIdleDevicesNoStatus(DispatchEvent event, DispatchProject project,
                                                 int count, Set<String> excludeDeviceIds) {
        if (event == null || project == null || count <= 0) return Collections.emptyList();
        try {
            // 1) 读风控：deviceExclusion: false → 允许选 EXCEPTION 设备；默认 true=排除
            boolean allowException = !readRiskExcludeException(event);

            // 2) 拉项目设备池（不限状态，由下面分档处理）
            List<DispatchDevicePool> pool = dispatchDevicePoolRepository.getService().list(
                    new LambdaQueryWrapper<DispatchDevicePool>()
                            .eq(DispatchDevicePool::getProjectId, project.getId()));
            if (CollUtil.isEmpty(pool)) return Collections.emptyList();

            // 3) DISABLED 永远排除
            pool = pool.stream()
                    .filter(d -> d.getAccountStatus() != ProjectAccountStatusEnum.DISABLED)
                    .collect(Collectors.toList());

            // 4) 排除外部传入的设备（如话题强绑的）
            if (CollUtil.isNotEmpty(excludeDeviceIds)) {
                pool = pool.stream()
                        .filter(d -> !excludeDeviceIds.contains(d.getDeviceId()))
                        .collect(Collectors.toList());
            }
            if (CollUtil.isEmpty(pool)) return Collections.emptyList();

            // 4.5) ★ 忙过滤：内容派单路径把 IN_EXECUTION / BE_EXECUTED / IN_QUEUE 都算忙（R8），三档一律不选
            pool = deviceBusyPolicy.excludeBusyOrQueued(pool);
            if (CollUtil.isEmpty(pool)) return Collections.emptyList();

            // 5) 拉本事件下每台设备的最新任务状态（用于 ACTIVE 档「本事件内是否仍有未结束任务」判定，叠加在忙过滤之上）
            Map<String, TaskStatusEnum> latestStatusByDevice = latestTaskStatusByDevice(event.getId());

            // 6) 三档划分
            List<DispatchDevicePool> tier1Idle = new ArrayList<>();
            List<DispatchDevicePool> tier2WaterIdle = new ArrayList<>();
            List<DispatchDevicePool> tier3Exception = new ArrayList<>();
            for (DispatchDevicePool d : pool) {
                ProjectAccountStatusEnum status = d.getAccountStatus();
                if (status == ProjectAccountStatusEnum.IDLE) {
                    tier1Idle.add(d);
                } else if (status == ProjectAccountStatusEnum.ACTIVE) {
                    TaskStatusEnum latestStatus = latestStatusByDevice.get(d.getDeviceId());
                    // 本事件下最新任务缺失或已终态 → 视为水位空闲可复用
                    if (latestStatus == null || isTerminalStatus(latestStatus)) {
                        tier2WaterIdle.add(d);
                    }
                } else if (status == ProjectAccountStatusEnum.EXCEPTION) {
                    if (allowException) {
                        tier3Exception.add(d);
                    }
                }
                // QUEUE / 其他状态在本轮不入选（被占用中）
            }

            // 7) 按优先级填充；每档内部随机洗牌
            List<DispatchDevicePool> picked = new ArrayList<>(count);
            for (List<DispatchDevicePool> tier : List.of(tier1Idle, tier2WaterIdle, tier3Exception)) {
                if (picked.size() >= count) break;
                List<DispatchDevicePool> shuffled = new ArrayList<>(tier);
                Collections.shuffle(shuffled);
                for (DispatchDevicePool d : shuffled) {
                    if (picked.size() >= count) break;
                    picked.add(d);
                }
            }
            log.info("内容策略[设备选择·三档], eventId={}, count={}, IDLE候选={}, ACTIVE可复用={}, EXCEPTION候选={}, allowException={}, 总命中={}",
                    event.getId(), count, tier1Idle.size(), tier2WaterIdle.size(),
                    tier3Exception.size(), allowException, picked.size());
            return picked.stream()
                    .map(DispatchDevicePool::getDeviceId)
                    .filter(StrUtil::isNotBlank)
                    .collect(Collectors.toList());
        } catch (Exception ex) {
            log.error("内容策略-三档选设备异常, eventId={}, projectId={}",
                    event.getId(), project.getId(), ex);
            return Collections.emptyList();
        }
    }

    /**
     * 霸屏派单场景专用：补 random 设备时，优先 ACTIVE + 无 IN_EXECUTION 任务的设备。
     * <p>
     * 与 {@link #pickIdleDevicesNoStatus} 的差异：本方法<b>优先级反转</b>—— ACTIVE + 无 IN_EXECUTION
     * 优先于 IDLE（IDLE 设备虽然状态干净，但可能从未被激活过，霸屏开始时易出现"几台设备还没活动
     * 就开始派单"的视觉错位；ACTIVE+无 IN_EXECUTION 是"已激活但当前可复用"，最贴合霸屏连续派单节奏）。
     * <p>
     * 不改 {@code account_status}、不 publish 事件——激活时机仍由
     * {@code RpaExecutionService.executeContentFirePlan} 在 fire 那一刻负责。
     * <p>
     * 排除规则：
     * <ul>
     *   <li>DISABLED 设备（永久排除）</li>
     *   <li>外部传入的 {@code excludeDeviceIds}（话题已绑的设备，避免重复派单）</li>
     *   <li>QUEUE 等"占用中"状态不入选（既非 ACTIVE 可复用也非 IDLE）</li>
     * </ul>
     * 风险策略：{@code deviceExclusion=false} → 允许选 EXCEPTION（与 {@link #pickIdleDevicesNoStatus} 对齐）。
     * <p>
     * ACTIVE+无 IN_EXECUTION 判定口径：设备在 {@link #latestTaskStatusByDevice} 中查"本事件下最新任务"
     * 为 null（从未派过任务）或终态（{@link #isTerminalStatus} = SUCCESS/FAIL/CANCEL/TIMEOUT）——
     * 与三档选设备 Tier 2 完全一致；IN_QUEUE / BE_EXECUTED / IN_EXECUTION 等非终态视为"忙"，不入选。
     *
     * @return 选中的设备 ID 列表（按选入顺序：先 tier1、后 tier2、再 tier3）；不命中返回空列表
     */
    private List<String> pickActiveIdleDevicesNoStatus(DispatchEvent event, DispatchProject project,
                                                       int count, Set<String> excludeDeviceIds) {
        if (event == null || project == null || count <= 0) return Collections.emptyList();
        try {
            // 1) 读风控：deviceExclusion: false → 允许选 EXCEPTION 设备；默认 true=排除
            boolean allowException = !readRiskExcludeException(event);

            // 2) 拉项目设备池（不限状态，由下面分档处理）
            List<DispatchDevicePool> pool = dispatchDevicePoolRepository.getService().list(
                    new LambdaQueryWrapper<DispatchDevicePool>()
                            .eq(DispatchDevicePool::getProjectId, project.getId()));
            if (CollUtil.isEmpty(pool)) return Collections.emptyList();

            // 3) DISABLED 永远排除
            pool = pool.stream()
                    .filter(d -> d.getAccountStatus() != ProjectAccountStatusEnum.DISABLED)
                    .collect(Collectors.toList());

            // 4) 排除外部传入的设备（如话题强绑 / 标签解析的）
            if (CollUtil.isNotEmpty(excludeDeviceIds)) {
                pool = pool.stream()
                        .filter(d -> !excludeDeviceIds.contains(d.getDeviceId()))
                        .collect(Collectors.toList());
            }
            if (CollUtil.isEmpty(pool)) return Collections.emptyList();

            // 4.5) ★ 忙过滤：内容派单路径把 IN_EXECUTION / BE_EXECUTED / IN_QUEUE 都算忙（R8），三档一律不选
            pool = deviceBusyPolicy.excludeBusyOrQueued(pool);
            if (CollUtil.isEmpty(pool)) return Collections.emptyList();

            // 5) 拉本事件下每台设备的最新任务状态（用于 ACTIVE 档「本事件内是否仍有未结束任务」判定，叠加在忙过滤之上）
            Map<String, TaskStatusEnum> latestStatusByDevice = latestTaskStatusByDevice(event.getId());

            // 6) 三档划分（★ 与 pickIdleDevicesNoStatus 优先级反转）
            List<DispatchDevicePool> tier1ActiveIdle = new ArrayList<>();
            List<DispatchDevicePool> tier2Idle = new ArrayList<>();
            List<DispatchDevicePool> tier3Exception = new ArrayList<>();
            for (DispatchDevicePool d : pool) {
                ProjectAccountStatusEnum status = d.getAccountStatus();
                if (status == ProjectAccountStatusEnum.ACTIVE) {
                    TaskStatusEnum latestStatus = latestStatusByDevice.get(d.getDeviceId());
                    // 本事件下最新任务缺失或已终态 → 视为 ACTIVE+无 IN_EXECUTION 可复用
                    if (latestStatus == null || isTerminalStatus(latestStatus)) {
                        tier1ActiveIdle.add(d);
                    }
                } else if (status == ProjectAccountStatusEnum.IDLE) {
                    tier2Idle.add(d);
                } else if (status == ProjectAccountStatusEnum.EXCEPTION) {
                    if (allowException) {
                        tier3Exception.add(d);
                    }
                }
                // QUEUE / 其他状态在本轮不入选（被占用中）
            }

            // 7) 按优先级填充；每档内部随机洗牌
            List<DispatchDevicePool> picked = new ArrayList<>(count);
            for (List<DispatchDevicePool> tier : List.of(tier1ActiveIdle, tier2Idle, tier3Exception)) {
                if (picked.size() >= count) break;
                List<DispatchDevicePool> shuffled = new ArrayList<>(tier);
                Collections.shuffle(shuffled);
                for (DispatchDevicePool d : shuffled) {
                    if (picked.size() >= count) break;
                    picked.add(d);
                }
            }
            log.info("内容策略[霸屏补random·ACTIVE优先], eventId={}, count={}, "
                            + "ACTIVE可复用候选={}, IDLE候选={}, EXCEPTION候选={}, allowException={}, 总命中={}",
                    event.getId(), count, tier1ActiveIdle.size(), tier2Idle.size(),
                    tier3Exception.size(), allowException, picked.size());
            return picked.stream()
                    .map(DispatchDevicePool::getDeviceId)
                    .filter(StrUtil::isNotBlank)
                    .collect(Collectors.toList());
        } catch (Exception ex) {
            log.error("内容策略-霸屏补random异常, eventId={}, projectId={}",
                    event.getId(), project.getId(), ex);
            return Collections.emptyList();
        }
    }

    /**
     * 查询事件下"每台设备的最新任务状态"——同一设备多次任务只取最新一条的 {@code taskStatus}。
     * 用于 {@link #pickIdleDevicesNoStatus} Tier 2 (ACTIVE 可复用) 判定。
     */
    private Map<String, TaskStatusEnum> latestTaskStatusByDevice(Long eventId) {
        Map<String, TaskStatusEnum> result = new HashMap<>();
        if (eventId == null) return result;
        try {
            List<DispatchJobTask> tasks = dispatchJobTaskRepository.getService().list(
                    new LambdaQueryWrapper<DispatchJobTask>()
                            .eq(DispatchJobTask::getEventId, eventId)
                            .orderByDesc(DispatchJobTask::getTriggerTime));
            Map<String, DispatchJobTask> latestByDevice = new HashMap<>();
            for (DispatchJobTask t : tasks) {
                if (t.getDeviceId() == null) continue;
                String did = String.valueOf(t.getDeviceId());
                DispatchJobTask prev = latestByDevice.get(did);
                if (prev == null
                        || (t.getTriggerTime() != null && prev.getTriggerTime() != null
                            && t.getTriggerTime().isAfter(prev.getTriggerTime()))) {
                    latestByDevice.put(did, t);
                }
            }
            for (Map.Entry<String, DispatchJobTask> e : latestByDevice.entrySet()) {
                result.put(e.getKey(), e.getValue().getTaskStatus());
            }
        } catch (Exception ex) {
            log.warn("查询事件最新任务状态失败, eventId={}", eventId, ex);
        }
        return result;
    }

    /**
     * 读取事件风控策略中的"设备异常排除"标志。
     * <p>
     * 数据来源：{@link EventStrategy}（{@code strategyType = RISK_STRATEGY}）
     * → {@code content} JSON → {@link RiskPolicy#resolveExcludeException}（唯一解析入口：
     * {@code deviceException.excludeEnabled} 优先，回退旧键 {@code deviceExclusion}，默认 true）。
     * <p>
     * 默认行为（无风控 / 字段缺失）：{@code excludeEnabled = true} → 返回 true →
     * 调用方不允许选 EXCEPTION 设备。
     *
     * @return true = 排除 EXCEPTION（即沿用历史行为）；false = 放行 EXCEPTION
     */
    private boolean readRiskExcludeException(DispatchEvent event) {
        if (event == null || event.getId() == null) return RiskPolicy.DEFAULT_EXCLUDE_EXCEPTION;
        try {
            List<EventStrategy> riskStrategies = eventStrategyRepository.getService().list(
                    new LambdaQueryWrapper<EventStrategy>()
                            .eq(EventStrategy::getEventId, event.getId())
                            .eq(EventStrategy::getStrategyType, EventStrategyEnum.RISK_STRATEGY));
            return RiskPolicy.resolveExcludeException(
                    CollUtil.isNotEmpty(riskStrategies) ? riskStrategies.get(0).getContent() : null);
        } catch (Exception ex) {
            log.warn("读取风控「排除异常设备」配置失败, eventId={}, 默认排除EXCEPTION",
                    event.getId(), ex);
            return RiskPolicy.DEFAULT_EXCLUDE_EXCEPTION;
        }
    }

    // ============================================================================================
    // 以下两个方法是本次新增：内容策略在话题未选设备/账号标签时的设备回退选取
    //    - getEventBoundDeviceIds:  场景1：查询事件绑定的设备
    //    - filterByProjectPool:     场景1：把事件绑定设备按项目池兜底过滤
    // ============================================================================================

    /**
     * 场景1辅助：查询事件绑定的设备 ID 列表（取自 {@code social_dispatch_event_device}）。
     * <p>
     * 与 {@link DeviceAssignmentService#(Long)} 的语义一致，
     * 这里独立拷一份到 ContentScheduleService，避免在 schedule 中再 DeviceAssignmentService 强耦合。
     *
     * @param eventId 事件 ID
     * @return 事件绑定的设备 ID（已去重，转 String），无绑定时返回空列表
     */
    private List<String> getEventBoundDeviceIds(Long eventId) {
        if (eventId == null || dispatchEventDeviceRepository == null) return Collections.emptyList();
        try {
            List<DispatchEventDevice> bindings = dispatchEventDeviceRepository.getService().list(
                    new LambdaQueryWrapper<DispatchEventDevice>()
                            .eq(DispatchEventDevice::getEventId, eventId));
            if (CollUtil.isEmpty(bindings)) return Collections.emptyList();
            return bindings.stream()
                    .map(DispatchEventDevice::getDeviceId)
                    .filter(Objects::nonNull)
                    .map(String::valueOf)
                    .distinct()
                    .collect(Collectors.toList());
        } catch (Exception ex) {
            log.warn("查询事件绑定设备失败, eventId={}", eventId, ex);
            return Collections.emptyList();
        }
    }

    /** 强绑设备里已被禁用（项目池 account_status=DISABLED）的设备 ID。查询异常按「无禁用」处理。 */
    private Set<String> findDisabledDeviceIds(DispatchProject project, Collection<String> deviceIds) {
        if (project == null || CollUtil.isEmpty(deviceIds)) return new HashSet<>();
        try {
            List<DispatchDevicePool> pools = dispatchDevicePoolRepository.getService().list(
                    new LambdaQueryWrapper<DispatchDevicePool>()
                            .eq(DispatchDevicePool::getProjectId, project.getId())
                            .in(DispatchDevicePool::getDeviceId, deviceIds));
            if (CollUtil.isEmpty(pools)) return new HashSet<>();
            return pools.stream()
                    .filter(p -> p.getAccountStatus() == ProjectAccountStatusEnum.DISABLED)
                    .map(DispatchDevicePool::getDeviceId)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toCollection(HashSet::new));
        } catch (Exception ex) {
            log.warn("查询强绑设备禁用状态失败, 按无禁用处理, projectId={}", project.getId(), ex);
            return new HashSet<>();
        }
    }

    /** 事件绑定设备：剔除 DISABLED 与忙/排队设备（R17）。保持原顺序；查询异常原样返回。 */
    private List<String> filterEventBoundUsable(DispatchProject project, List<String> deviceIds) {
        if (project == null || CollUtil.isEmpty(deviceIds)) return deviceIds;
        try {
            List<DispatchDevicePool> pools = dispatchDevicePoolRepository.getService().list(
                    new LambdaQueryWrapper<DispatchDevicePool>()
                            .eq(DispatchDevicePool::getProjectId, project.getId())
                            .in(DispatchDevicePool::getDeviceId, deviceIds));
            if (CollUtil.isEmpty(pools)) return deviceIds;
            List<DispatchDevicePool> usable = pools.stream()
                    .filter(p -> p.getAccountStatus() != ProjectAccountStatusEnum.DISABLED)
                    .collect(Collectors.toList());
            usable = deviceBusyPolicy.excludeBusyOrQueued(usable);
            Set<String> ok = usable.stream().map(DispatchDevicePool::getDeviceId)
                    .filter(Objects::nonNull).collect(Collectors.toSet());
            List<String> result = deviceIds.stream().filter(ok::contains).collect(Collectors.toList());
            if (result.size() < deviceIds.size()) {
                log.info("内容策略[事件指定设备]剔除禁用/忙设备, projectId={}, 原={}, 剩余={}",
                        project.getId(), deviceIds.size(), result.size());
            }
            return result;
        } catch (Exception ex) {
            log.warn("过滤事件绑定设备禁用/忙失败, 原样使用, projectId={}", project.getId(), ex);
            return deviceIds;
        }
    }

    /**
     * 场景1辅助：把候选设备按项目池过滤 —— 只保留该项目下存在的设备 ID，保留原顺序。
     *
     * @param project   项目
     * @param deviceIds 候选设备 ID 列表（事件绑定设备）
     * @return 项目池中存在的设备 ID（顺序稳定）
     */
    private List<String> filterByProjectPool(DispatchProject project, List<String> deviceIds) {
        if (project == null || CollUtil.isEmpty(deviceIds)) return Collections.emptyList();
        try {
            List<DispatchDevicePool> poolDevices = dispatchDevicePoolRepository.getService().list(
                    new LambdaQueryWrapper<DispatchDevicePool>()
                            .eq(DispatchDevicePool::getProjectId, project.getId())
                            .in(DispatchDevicePool::getDeviceId, deviceIds));
            if (CollUtil.isEmpty(poolDevices)) return Collections.emptyList();
            Set<String> existing = poolDevices.stream()
                    .map(DispatchDevicePool::getDeviceId)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet());
            return deviceIds.stream()
                    .filter(existing::contains)
                    .distinct()
                    .collect(Collectors.toList());
        } catch (Exception ex) {
            log.warn("按项目池过滤事件绑定设备失败, projectId={}", project.getId(), ex);
            return Collections.emptyList();
        }
    }
}

package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.social.api.config.api.dto.dispatch.RemoteIssueParam;
import cn.callfans.social.api.config.api.dto.dispatch.RemoteIssueResult;
import cn.callfans.social.api.config.api.entities.DispatchDevicePool;
import cn.callfans.social.api.config.api.entities.DispatchJobTask;
import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.entities.DynamicForm;
import cn.callfans.social.api.config.api.enums.EventTypeEnum;
import cn.callfans.social.api.config.api.enums.MobileTaskCategory;
import cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum;
import cn.callfans.social.api.config.api.enums.ProjectStatusEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.event.DispatchEventChangedEvent;
import cn.callfans.social.api.config.api.repository.DispatchDevicePoolRepository;
import cn.callfans.social.api.config.api.repository.DispatchProjectRepository;
import cn.callfans.social.api.config.api.repository.DispatchJobTaskRepository;
import cn.callfans.social.api.config.api.service.IDynamicFormService;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * 场外遥控器核心 Service —— 薄封装，复用 {@link RpaExecutionService#executeOne}
 * <p>
 * 不造新链路，只调 executeOne(triggerType=MANUAL)。
 *
 * @author callfans
 * @since 2026-09-04
 */
@Slf4j
@Service
public class RemoteControlService {

    @Resource
    private RpaExecutionService rpaExecutionService;

    @Resource
    private DispatchProjectRepository dispatchProjectRepository;

    @Resource
    private DispatchDevicePoolRepository dispatchDevicePoolRepository;

    @Resource
    private DeviceStatusService deviceStatusService;

    @Resource
    private DispatchJobTaskRepository dispatchJobTaskRepository;

    @Resource
    private IDynamicFormService dynamicFormService;

    @Resource
    private ApplicationEventPublisher eventPublisher;

    @Resource
    private RedisTemplate<String, Object> redisTemplate;

    private static final String REMOTE_REQ_KEY_PREFIX = "remote:req:";
    private static final long REMOTE_REQ_TTL_HOURS = 24L;
    // 任务进度 Redis key：remote:progress:{projectId} → Hash { LIKE_total, LIKE_completed, COMMENT_total, COMMENT_completed }
    private static final String REMOTE_PROGRESS_KEY_PREFIX = "remote:progress:";
    private static final long REMOTE_PROGRESS_TTL_HOURS = 24L;

    /**
     * 发起遥控器指令
     *
     * @param param 指令参数
     * @return 投递结果
     */
    public RemoteIssueResult issue(RemoteIssueParam param) {
        RemoteIssueResult result = new RemoteIssueResult();

        // ========== Step 1: 校验项目 ==========
        DispatchProject project = dispatchProjectRepository.getService().getById(param.getProjectId());
        if (project == null) {
            throw new BusinessException("项目不存在");
        }
        if (project.getProjectStatus() != ProjectStatusEnum.EXECUTING) {
            throw new BusinessException("项目未在执行中，无法派发手动指令");
        }

        // ========== Step 2: 查 DynamicForm ==========
        MobileTaskCategory category = mapActionToCategory(param.getAction());
        DynamicForm dynamicForm = findDynamicForm(project, category);
        if (dynamicForm == null) {
            throw new BusinessException("项目未配置该动作的脚本: " + param.getAction());
        }
        String processId = dynamicForm.getScriptId();
        if (StrUtil.isBlank(processId)) {
            throw new BusinessException("脚本未配置 processId");
        }

        // ========== Step 2.5: 按动作类型计算设备数和每台点赞数 ==========
        // 点赞：前端传 likeCount（总数），默认 10 台设备均分
        int perDeviceLikes = 0;
        // 评论：按 content 有效行数分配，每台设备发 1 条不同行
        List<String> commentLines = new ArrayList<>();
        if (category == MobileTaskCategory.LIKE) {
            // 点赞：deviceCount 默认 10
            int dc = param.getDeviceCount() != null && param.getDeviceCount() > 0
                    ? param.getDeviceCount() : 10;
            param.setDeviceCount(dc);
            int totalLikes = param.getLikeCount() != null && param.getLikeCount() > 0
                    ? param.getLikeCount() : dc; // 未传 likeCount 时默认每台 1 个
            perDeviceLikes = (totalLikes + dc - 1) / dc; // 向上取整
        } else if (category == MobileTaskCategory.PL) {
            // 评论：按 content 有效行数计算，每台设备发 1 条不同行
            if (StrUtil.isNotBlank(param.getContent())) {
                for (String line : param.getContent().split("\\r?\\n")) {
                    if (StrUtil.isNotBlank(line)) {
                        commentLines.add(line.trim());
                    }
                }
            }
            int cc = !commentLines.isEmpty() ? commentLines.size() : 1;
            int dc = param.getDeviceCount() != null && param.getDeviceCount() > 0
                    ? param.getDeviceCount() : cc; // 未传 deviceCount 时 = 行数
            param.setDeviceCount(Math.min(dc, cc));
        }

        // ========== Step 3: 选设备（ACTIVE 优先 + IDLE 兜底，排除 IN_EXECUTION）==========
        List<DispatchDevicePool> targetPools = selectDevices(project, param);
        if (CollUtil.isEmpty(targetPools)) {
            result.addFailed("none", "无可用设备（需设备为 ACTIVE/IDLE 且当前无执行中任务）");
            return result;
        }
        List<String> deviceIds = targetPools.stream()
                .map(DispatchDevicePool::getDeviceId)
                .collect(Collectors.toList());
        result.setTotalDevices(deviceIds.size());

        // 选中前快照原状态：选中设备理论上都是 ACTIVE，投递失败时据此恢复，
        // 避免把在房设备误置回 IDLE → 水位下一分钟重复拉入直播间。
        Map<String, ProjectAccountStatusEnum> originalStatus = targetPools.stream()
                .collect(Collectors.toMap(DispatchDevicePool::getDeviceId,
                        DispatchDevicePool::getAccountStatus, (a, b) -> a));
        Map<String, DispatchDevicePool> poolMap = targetPools.stream()
                .collect(Collectors.toMap(DispatchDevicePool::getDeviceId, p -> p, (a, b) -> a));

        // ========== Step 4: mark ACTIVE（幂等：选中设备本身已是 ACTIVE）==========
        markDevicesActive(project.getId(), deviceIds);

        // ========== Step 5: 组装公共参数 ==========
        String title = "遥控器-" + dynamicForm.getProgramName();

        // ========== Step 6: 逐设备调用 executeOne ==========
        int deviceIndex = 0;
        for (String deviceId : deviceIds) {
            DispatchDevicePool pool = poolMap.get(deviceId);
            if (pool == null) {
                result.addFailed(deviceId, "设备池不存在");
                continue;
            }

            // 每台设备独立的 deviceVars（评论时按序号注入不同行）
            Map<String, Object> deviceVars = new LinkedHashMap<>();
            deviceVars.put("entry_mode", "manual");
            if (param.getContentVars() != null) {
                deviceVars.putAll(param.getContentVars());
            }
            // 点赞：注入每台设备分配的点赞数
            if (category == MobileTaskCategory.LIKE && perDeviceLikes > 0) {
                deviceVars.put("like_count", perDeviceLikes);
            }
            // 评论：按设备序号注入对应行内容（每台发 1 条不同评论）
            String contentText = param.getContent();
            if (category == MobileTaskCategory.PL && !commentLines.isEmpty()) {
                int lineIdx = Math.min(deviceIndex, commentLines.size() - 1);
                String line = commentLines.get(lineIdx);
                deviceVars.put("dispatch_content", line);
                contentText = line;
            }

            deviceIndex++;
            List<DispatchJobTask> bucket = new ArrayList<>();
            List<String> sentBucket = new ArrayList<>();
            try {
                rpaExecutionService.executeOne(
                        project, pool, processId, title,
                        EventTypeEnum.MANUAL,
                        dynamicForm, deviceVars,
                        contentText,  // contentText
                        null,                 // eventId（遥控器不绑定 event）
                        null,                 // existingJob（新建）
                        bucket, sentBucket);  // 回收容器
                if (!bucket.isEmpty() && bucket.get(bucket.size() - 1).getId() != null) {
                    DispatchJobTask job = bucket.get(bucket.size() - 1);
                    result.addSent(deviceId, job.getId());
                    // 写 Redis requestId → jobTaskId 映射（用于后续 remote_result 点对点回推）
                    // 多设备共享同一 requestId，用 Hash 存 jobTaskId → deviceId，避免单值 key 互相覆盖
                    String reqKey = REMOTE_REQ_KEY_PREFIX + param.getRequestId();
                    redisTemplate.opsForHash().put(reqKey,
                            String.valueOf(job.getId()),
                            deviceId);
                    redisTemplate.expire(reqKey, REMOTE_REQ_TTL_HOURS, TimeUnit.HOURS);
                } else {
                    // executeOne 内部 permit 失败 / send 失败 → cleanup 了
                    result.addFailed(deviceId, "RPA 投递失败");
                    restoreDeviceStatus(project.getId(), deviceId, originalStatus.get(deviceId));
                }
            } catch (Exception e) {
                log.error("遥控器 executeOne 异常: projectId={}, deviceId={}", project.getId(), deviceId, e);
                result.addFailed(deviceId, e.getMessage());
                restoreDeviceStatus(project.getId(), deviceId, originalStatus.get(deviceId));
            }
        }

        // ========== Step 7: 副作用——广播给 JobTask/Event 监视页面 ==========
        eventPublisher.publishEvent(
                new DispatchEventChangedEvent(String.valueOf(project.getId())));

        // ========== Step 8: 写任务进度到 Redis（用于 project_overview.rt.taskProgress）==========
        // 按 requestId 区分每次发起：field = {requestId}:action/:nameParam/:total/:completed
        // nameParam 用于 buildTaskProgress 合成展示名（如 "100" / "1 2 3"）
        // remote_result 推送时 {requestId}:completed++（在 RemoteControlWebSocketHandler.checkPendingTaskResults）
        if (result.getSentCount() > 0) {
            String progressKey = REMOTE_PROGRESS_KEY_PREFIX + project.getId();
            String reqId = param.getRequestId();
            String action = param.getAction() != null ? param.getAction().toUpperCase() : category.name();
            // nameParam：点赞=likeCount 总数，评论=有效行内容空格拼接
            String nameParam = "";
            if (category == MobileTaskCategory.LIKE) {
                int totalLikes = param.getLikeCount() != null && param.getLikeCount() > 0
                        ? param.getLikeCount() : result.getSentCount();
                nameParam = String.valueOf(totalLikes);
            } else if (category == MobileTaskCategory.PL && !commentLines.isEmpty()) {
                nameParam = String.join(" ", commentLines);
            }
            redisTemplate.opsForHash().put(progressKey, reqId + ":action", action);
            redisTemplate.opsForHash().put(progressKey, reqId + ":nameParam", nameParam);
            redisTemplate.opsForHash().put(progressKey, reqId + ":total", result.getSentCount());
            redisTemplate.opsForHash().put(progressKey, reqId + ":completed", 0);
            // 维护 requestId 有序列表（按 issue 执行顺序，用于 buildTaskProgress 排序）
            String orderKey = REMOTE_PROGRESS_KEY_PREFIX + "order:" + project.getId();
            redisTemplate.opsForList().remove(orderKey, 0, reqId); // 去重（同 requestId 重发时先删旧）
            redisTemplate.opsForList().rightPush(orderKey, reqId);
            redisTemplate.expire(orderKey, REMOTE_PROGRESS_TTL_HOURS, TimeUnit.HOURS);
            redisTemplate.expire(progressKey, REMOTE_PROGRESS_TTL_HOURS, TimeUnit.HOURS);
        }

        return result;
    }

    // ==================== 辅助方法 ====================

    /**
     * 动作 code → MobileTaskCategory 映射
     */
    private MobileTaskCategory mapActionToCategory(String action) {
        if (action == null || action.isEmpty()) {
            throw new BusinessException("动作类型不能为空");
        }
        try {
            // 兼容 COMMENT → PL 的映射
            if ("COMMENT".equalsIgnoreCase(action)) {
                return MobileTaskCategory.PL;
            }
            return MobileTaskCategory.valueOf(action.toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new BusinessException("不支持的动作类型: " + action
                    + "（支持: LIKE, COMMENT, FOLLOW, FORWARD, COLLECT, YH）");
        }
    }

    /**
     * 查 DynamicForm：按项目 appId + programCategory
     */
    private DynamicForm findDynamicForm(DispatchProject project, MobileTaskCategory category) {
        List<DynamicForm> forms = dynamicFormService.list(
                new LambdaQueryWrapper<DynamicForm>()
                        .eq(DynamicForm::getProgramCategory, category)
                        .eq(DynamicForm::getApplicationManagementId, project.getAppId()));
        if (CollUtil.isEmpty(forms)) {
            return null;
        }
        return forms.get(0);
    }

    /**
     * 选设备 —— 与事件链路（DeviceAssignmentService）对齐的语义：
     * 只选「已在直播间（ACTIVE）且当前无 IN_EXECUTION 任务」的设备（在场 + 手闲）。
     * <ul>
     *   <li>ACTIVE（在直播间待命）和 IDLE（未进场）设备均可被调用，ACTIVE 优先，不够再取 IDLE；</li>
     *   <li>DISABLED / EXCEPTION 设备天然排除（候选池只查 ACTIVE + IDLE）；</li>
     *   <li>当前有 IN_EXECUTION 任务的设备排除，避免双脚本在同一台设备并发；</li>
     *   <li>自动选择时随机打乱，避免热点设备。</li>
     * </ul>
     * 注：param.pickStrategy（IDLE_FIRST/RANDOM/INCLUDE_ACTIVE）为历史入参，
     *     现统一收敛为上述安全语义，不再区分。
     */
    private List<DispatchDevicePool> selectDevices(DispatchProject project, RemoteIssueParam param) {
        Long projectId = project.getId();

        // 1. 候选池：项目下 ACTIVE + IDLE 设备（ACTIVE 在场待命，IDLE 未进场可被借用）
        List<DispatchDevicePool> candidatePools = dispatchDevicePoolRepository.getService().list(
                new LambdaQueryWrapper<DispatchDevicePool>()
                        .eq(DispatchDevicePool::getProjectId, projectId)
                        .in(DispatchDevicePool::getAccountStatus,
                                ProjectAccountStatusEnum.ACTIVE, ProjectAccountStatusEnum.IDLE));
        if (CollUtil.isEmpty(candidatePools)) {
            log.warn("遥控器选设备: 项目无 ACTIVE/IDLE 设备, projectId={}", projectId);
            return Collections.emptyList();
        }

        // 2. 排除当前有 IN_EXECUTION 任务的设备（真正在干活的不抢）
        List<Long> candidateDeviceIds = candidatePools.stream()
                .map(DispatchDevicePool::getDeviceId)
                .filter(StrUtil::isNotBlank)
                .map(id -> {
                    try { return Long.valueOf(id); } catch (NumberFormatException e) { return null; }
                })
                .filter(Objects::nonNull)
                .collect(Collectors.toList());
        Set<String> executingDeviceIds;
        if (CollUtil.isEmpty(candidateDeviceIds)) {
            executingDeviceIds = Collections.emptySet();
        } else {
            executingDeviceIds = dispatchJobTaskRepository.getService().list(
                    new LambdaQueryWrapper<DispatchJobTask>()
                            .eq(DispatchJobTask::getProjectId, projectId)
                            .in(DispatchJobTask::getDeviceId, candidateDeviceIds)
                            .eq(DispatchJobTask::getTaskStatus, TaskStatusEnum.IN_EXECUTION))
                    .stream()
                    .map(t -> String.valueOf(t.getDeviceId()))
                    .collect(Collectors.toSet());
        }

        // 3. 分组可用设备：ACTIVE 优先，IDLE 兜底
        List<DispatchDevicePool> activeAvailable = candidatePools.stream()
                .filter(p -> StrUtil.isNotBlank(p.getDeviceId()))
                .filter(p -> !executingDeviceIds.contains(p.getDeviceId()))
                .filter(p -> ProjectAccountStatusEnum.ACTIVE.equals(p.getAccountStatus()))
                .collect(Collectors.toList());
        List<DispatchDevicePool> idleAvailable = candidatePools.stream()
                .filter(p -> StrUtil.isNotBlank(p.getDeviceId()))
                .filter(p -> !executingDeviceIds.contains(p.getDeviceId()))
                .filter(p -> ProjectAccountStatusEnum.IDLE.equals(p.getAccountStatus()))
                .collect(Collectors.toList());

        if (CollUtil.isEmpty(activeAvailable) && CollUtil.isEmpty(idleAvailable)) {
            log.warn("遥控器选设备: ACTIVE/IDLE 设备均在执行任务中, projectId={}, candidate={}, executing={}",
                    projectId, candidatePools.size(), executingDeviceIds.size());
            return Collections.emptyList();
        }

        // 4. 显式指定设备：ACTIVE 优先匹配，不够再从 IDLE 补（指定了正忙的设备则跳过）
        if (CollUtil.isNotEmpty(param.getDeviceIds())) {
            Set<String> specified = new HashSet<>(param.getDeviceIds());
            List<DispatchDevicePool> picked = activeAvailable.stream()
                    .filter(p -> specified.contains(p.getDeviceId()))
                    .collect(Collectors.toCollection(ArrayList::new));
            Set<String> pickedIds = picked.stream()
                    .map(DispatchDevicePool::getDeviceId)
                    .collect(Collectors.toSet());
            if (picked.size() < specified.size()) {
                picked.addAll(idleAvailable.stream()
                        .filter(p -> specified.contains(p.getDeviceId()))
                        .filter(p -> !pickedIds.contains(p.getDeviceId()))
                        .collect(Collectors.toList()));
            }
            if (picked.size() < specified.size()) {
                log.warn("遥控器选设备: 部分指定设备不可用（不在场/执行中/不存在）, projectId={}, specified={}, picked={}",
                        projectId, specified.size(), picked.size());
            }
            return picked;
        }

        // 5. 自动选：ACTIVE 随机打乱优先截取，不够再从 IDLE 随机打乱补充
        int count = param.getDeviceCount() != null ? param.getDeviceCount() : 1;
        Collections.shuffle(activeAvailable, ThreadLocalRandom.current());
        List<DispatchDevicePool> picked = new ArrayList<>(
                activeAvailable.subList(0, Math.min(count, activeAvailable.size())));
        if (picked.size() < count && CollUtil.isNotEmpty(idleAvailable)) {
            int need = count - picked.size();
            Collections.shuffle(idleAvailable, ThreadLocalRandom.current());
            picked.addAll(idleAvailable.stream().limit(need).collect(Collectors.toList()));
        }
        return picked;
    }

    /**
     * mark 设备 ACTIVE
     */
    private void markDevicesActive(Long projectId, List<String> deviceIds) {
        // 远程控制可选 IDLE/ACTIVE 设备；EXCEPTION 的行也允许被置 ACTIVE（沿用旧行为），DISABLED 不动
        deviceStatusService.markActiveIncludingException(projectId, deviceIds);
    }

    /**
     * 投递失败恢复：恢复到选中前的状态。
     * ACTIVE 设备恢复 ACTIVE（在房待命），IDLE 设备恢复 IDLE（未进场），
     * 避免误置状态导致水位链路重复拉入或漏拉。
     */
    private void restoreDeviceStatus(Long projectId, String deviceId, ProjectAccountStatusEnum original) {
        ProjectAccountStatusEnum target = original != null ? original : ProjectAccountStatusEnum.ACTIVE;
        try {
            deviceStatusService.restore(projectId, deviceId, original);
        } catch (Exception e) {
            log.warn("恢复设备状态失败: projectId={}, deviceId={}, target={}", projectId, deviceId, target, e);
        }
    }

    /**
     * 简易业务异常
     */
    public static class BusinessException extends RuntimeException {
        public BusinessException(String message) {
            super(message);
        }
    }
}

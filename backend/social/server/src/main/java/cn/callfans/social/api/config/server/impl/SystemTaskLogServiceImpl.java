package cn.callfans.social.api.config.server.impl;


import cn.callfans.social.api.config.server.impl.dispatch.DeviceStatusService;
import cn.callfans.commons.config.DB;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.utils.EmptyUtil;
import cn.callfans.commons.utils.bean.PropertyUtils;
import cn.callfans.framework.cache.RedisUtil;
import cn.callfans.mobile.api.constants.CloudCacheJobKeyUtil;
import cn.callfans.mobile.api.service.device.dto.DeviceNodeArmInfoDTO;
import cn.callfans.social.api.config.api.dto.forest.body.StopJobBody;
import cn.callfans.social.api.config.api.dto.task.SystemTaskLogPageDTO;
import cn.callfans.social.api.config.api.dto.task.SystemTaskMessageDTO;
import cn.callfans.social.api.config.api.dto.task.TaskCancelDTO;
import cn.callfans.social.api.config.api.dto.task.TaskIdsDTO;
import cn.callfans.social.api.config.api.entities.*;
import cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.event.DispatchEventChangedEvent;
import cn.callfans.social.api.config.api.repository.DispatchDevicePoolRepository;
import cn.callfans.social.api.config.api.repository.DispatchJobTaskRepository;
import cn.callfans.social.api.config.api.service.ISystemTaskLogService;
import cn.callfans.social.api.config.api.service.ISystemTaskService;
import cn.callfans.social.api.config.api.vo.task.SystemTaskAiLogVO;
import cn.callfans.social.api.config.api.vo.task.SystemTaskLogHistoryVO;
import cn.callfans.social.api.config.api.vo.task.SystemTaskLogPageVO;
import cn.callfans.social.api.config.server.event.task.SyncTaskStatusListen;
import cn.callfans.social.api.config.server.forest.RpaClient;
import cn.callfans.social.api.config.server.forest.vo.rpa.GetTasksVo;
import cn.callfans.social.api.config.server.forest.vo.rpa.RunProcessVo;
import cn.callfans.social.api.config.server.mapper.AccountMapper;
import cn.callfans.social.api.config.server.mapper.MobileSuiteMapper;
import cn.callfans.social.api.config.server.mapper.SystemTaskLogHistoryMapper;
import cn.callfans.social.api.config.server.mapper.SystemTaskLogMapper;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.MessageSource;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@DS(DB.CS)
@Slf4j
public class SystemTaskLogServiceImpl extends ServiceImpl<SystemTaskLogMapper, SystemTaskLog> implements ISystemTaskLogService {

    @Resource
    private RpaClient rpaClient;

    @Resource
    @Lazy
    private ISystemTaskService taskService;

    @Resource
    private RedisTemplate<String, Object> redisTemplate;
    @Resource
    private RedisUtil redisUtil;
    @Resource
    private AccountMapper accountMapper;
    @Resource
    private MobileSuiteMapper suiteMapper;

    /**
     * 执行日志历史快照：立即执行重跑覆盖前的多轮结果
     */
    @Resource
    private SystemTaskLogHistoryMapper systemTaskLogHistoryMapper;

    @Resource
    private MessageSource messageSource;

    @Resource
    private DispatchJobTaskRepository dispatchJobTaskRepository;

    /**
     * 调度任务统一写入门面：写主表的同时写调度日志。本类所有 DispatchJobTask 的写操作都必须走它。
     */
    @Resource
    private cn.callfans.social.api.config.server.impl.dispatch.DispatchJobTaskWriter jobTaskWriter;

    @Resource
    private DispatchDevicePoolRepository dispatchDevicePoolRepository;

    @Resource
    private DeviceStatusService deviceStatusService;

    @Resource
    private ApplicationEventPublisher eventPublisher;

    @Resource
    private cn.callfans.social.api.config.server.job.BoardQueueService boardQueueService;
    @Resource
    private cn.callfans.mobile.api.service.device.IMobileDeviceService mobileDeviceService;

    /**
     * 调度任务状态同步监听：取消任务后用于维护 {@code social_dispatch_event.event_status}。
     * 用 {@code @Lazy} 避免与 listener 链路形成循环依赖。
     */
    @Resource
    private SyncTaskStatusListen syncTaskStatusListen;

    /**
     * 自注入（{@code @Lazy}）—— 用于在 {@link #cancelTask} 内部通过 Spring 代理调用
     * {@link #cancelTaskInTx}，触发新的 {@code @Transactional} 边界。
     * <p>
     * 拆分原因：原 {@code cancelTask} 在 {@code @Transactional} 内做远程 HTTP 调用（{@code rpaClient.cancelJob}，
     * 最坏单次 25s），导致 JDBC 连接被挂起超 10s，触发 MySQL / 前置 LB 的 TCP idle 关闭，
     * 后续 {@code updateById} 复用死连接报 {@code Communications link failure}。
     * 拆成"HTTP / Redis 出事务 + DB 短事务"两阶段后，事务内只跑纯 SQL，
     * 连接持有时间从「分钟级」压到「秒级」。
     * <p>
     * 用 {@code @Lazy} 避免自注入的循环依赖。
     */
    @Resource
    @Lazy
    private SystemTaskLogServiceImpl self;

    // 一级缓存 key
    private static final String ONE_CACHE_KEY = "task" + StrUtil.C_SLASH;

    // 二级缓存 key
    private static final String TWO_CACHE_KEY = "toDoTask" + StrUtil.C_SLASH;

    /**
     * ai_log JSON 数组元素的时间格式
     */
    private static final DateTimeFormatter AI_LOG_TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /**
     * 根据任务ID查询任务日志
     *
     * @param systemTaskLogPageDTO 查询参数
     * @return 结果
     */
    @Override
    public Page<SystemTaskLogPageVO> queryTaskPageByTaskId(SystemTaskLogPageDTO systemTaskLogPageDTO) {
        // 构建查询条件
        LambdaQueryWrapper<SystemTaskLog> queryWrapper = new LambdaQueryWrapper<SystemTaskLog>()
                .eq(SystemTaskLog::getSystemTaskId, systemTaskLogPageDTO.getSystemTaskId())
                .orderByDesc(SystemTaskLog::getId);
        // 分页条件
        Page<SystemTaskLog> taskPage = new Page<>(systemTaskLogPageDTO.getCurrent(), systemTaskLogPageDTO.getSize());
        // 执行分页查询
        Page<SystemTaskLog> page = this.page(taskPage, queryWrapper);

        // 使用 convert 方法转换，自动保留分页信息
        Page<SystemTaskLogPageVO> result = (Page<SystemTaskLogPageVO>) page.convert(systemTaskLog -> {
            SystemTaskLogPageVO vo = BeanUtil.toBean(systemTaskLog, SystemTaskLogPageVO.class);

            // 转换任务状态为中文
            vo.setTaskStatus(localizeTaskStatus(systemTaskLog.getTaskStatus()));
            if (systemTaskLog.getTaskStatus() == TaskStatusEnum.FAIL || systemTaskLog.getTaskStatus() == TaskStatusEnum.TIMEOUT) {
                vo.setFailureCategory(cn.callfans.social.api.config.server.service.task.TaskFailure
                        .classify(vo.getFailReason(), systemTaskLog.getTaskStatus()).name());
            }

            // 补充关联信息
            if (Objects.nonNull(vo.getAccId())) {
                Account account = accountMapper.selectById(vo.getAccId());
                if (Objects.nonNull(account)) {
                    vo.setAccount(account.getAppAccount());
                    vo.setNickName(account.getNickName());
                }
            }

            if (Objects.nonNull(vo.getSuiteId())) {
                MobileSuite suite = suiteMapper.selectById(vo.getSuiteId());
                if (Objects.nonNull(suite)) {
                    vo.setSuiteName(suite.getSuiteName());
                }
            }

            if (StrUtil.isNotBlank(vo.getDeviceId())) {
                String concat = CloudCacheJobKeyUtil.MOBILE_PANT_ALL_CACHE_PREFIX.concat(vo.getDeviceId());
                if (redisUtil.hasKey(concat)) {
                    DeviceNodeArmInfoDTO bean = PropertyUtils.toBean(redisUtil.get(concat), DeviceNodeArmInfoDTO.class);
                    vo.setConnIp(bean.getConnIp());
                    vo.setConnPort(bean.getConnPort());
                    vo.setDeviceNum(bean.getDeviceNo());
                    vo.setDeviceIdx(bean.getDeviceIdx());
                    vo.setDeviceStatus(bean.getDeviceStatus().name());
                }
            }

            // 查询日程相关信息
            boolean exists = taskService.exists(Wrappers.lambdaQuery(SystemTask.class).eq(
                    SystemTask::getId, vo.getSystemTaskId()));
            if (exists) {
                JSONObject taskById = taskService.getTaskById(vo.getSystemTaskId());
                Object o = taskById.get("scheduleId");
                if (Objects.nonNull(o)) {
                    vo.setScheduleId(o.toString());
                }
            }

            return vo;
        });
        fillAiLogRecords(result.getRecords());
        fillHistoryRecords(result.getRecords());
        return result;
    }

    /**
     * 状态枚举转本地化文案。
     */
    private String localizeTaskStatus(TaskStatusEnum taskStatus) {
        if (taskStatus == null) {
            return null;
        }
        return messageSource.getMessage(taskStatus.getContent(), null,
                taskStatus.getContent(), LocaleContextHolder.getLocale());
    }

    /**
     * 填充历史执行轮次：立即执行重跑会复用当前日志，被覆盖前的多轮结果存在历史表。
     *
     * @param records 任务日志列表
     */
    private void fillHistoryRecords(List<SystemTaskLogPageVO> records) {
        if (CollUtil.isEmpty(records)) {
            return;
        }
        List<String> logIds = records.stream()
                .map(SystemTaskLogPageVO::getId)
                .filter(StrUtil::isNotBlank)
                .toList();
        if (logIds.isEmpty()) {
            return;
        }
        List<SystemTaskLogHistory> histories = systemTaskLogHistoryMapper.selectList(
                new LambdaQueryWrapper<SystemTaskLogHistory>()
                        .in(SystemTaskLogHistory::getTaskLogId, logIds)
                        .orderByAsc(SystemTaskLogHistory::getRoundNo));
        if (CollUtil.isEmpty(histories)) {
            return;
        }
        Map<String, List<SystemTaskLogHistory>> grouped = histories.stream()
                .collect(Collectors.groupingBy(SystemTaskLogHistory::getTaskLogId));
        for (SystemTaskLogPageVO vo : records) {
            List<SystemTaskLogHistory> list = grouped.get(vo.getId());
            if (CollUtil.isEmpty(list)) {
                continue;
            }
            vo.setHistoryRecords(list.stream().map(this::toHistoryVO).toList());
        }
    }

    /**
     * 历史快照转展示对象。
     */
    private SystemTaskLogHistoryVO toHistoryVO(SystemTaskLogHistory history) {
        SystemTaskLogHistoryVO vo = new SystemTaskLogHistoryVO();
        vo.setRoundNo(history.getRoundNo());
        vo.setTaskStatus(localizeTaskStatus(history.getTaskStatus()));
        vo.setStartTime(history.getStartTime());
        vo.setEndTime(history.getEndTime());
        vo.setRpaJobId(history.getRpaJobId());
        vo.setRpaTaskId(history.getRpaTaskId());
        vo.setPostLink(history.getPostLink());
        vo.setTaskPics(history.getTaskPics());
        vo.setTaskDocuments(history.getTaskDocuments());
        vo.setAiPhotos(toAiPics(history.getAiPhotos()));
        vo.setAiLog(history.getAiLog());
        vo.setCreateTime(history.getCreateTime());
        List<SystemTaskAiLogVO> aiLogRecords = parseAiLogRecords(history.getAiLog(), vo.getAiPhotos());
        if (!aiLogRecords.isEmpty()) {
            vo.setAiLogRecords(aiLogRecords);
            vo.setAiLog(aiLogRecords.get(aiLogRecords.size() - 1).getAiLog());
        }
        return vo;
    }

    /**
     * ai_photos 存的文档结构与 VO 中的截图结构字段一致，仅类型不同，这里做一次转换以复用 ai_log 解析。
     */
    private List<UploadDevicePicBO.UploadTaskPic> toAiPics(List<UploadDevicePicBO.UploadTaskDocument> documents) {
        if (CollUtil.isEmpty(documents)) {
            return null;
        }
        return documents.stream()
                .map(document -> UploadDevicePicBO.UploadTaskPic.builder()
                        .file(document.getFile())
                        .fileName(document.getFileName())
                        .fileOriginalName(document.getFileOriginalName())
                        .build())
                .toList();
    }

    /**
     * 填充 AI 诊断记录：{@code ai_log} 存 JSON 数组，RPA 每次上送追加一个元素，按上送时间升序返回。
     * <p>历史数据（单对象 / 单文本 / 非 JSON）兜底成一条，保证改造前的数据前端同样可见。</p>
     *
     * @param records 任务日志列表
     */
    private void fillAiLogRecords(List<SystemTaskLogPageVO> records) {
        if (records == null || records.isEmpty()) {
            return;
        }
        for (SystemTaskLogPageVO vo : records) {
            List<SystemTaskAiLogVO> aiLogRecords = parseAiLogRecords(vo.getAiLog(), vo.getAiPhotos());
            if (aiLogRecords.isEmpty()) {
                continue;
            }
            vo.setAiLogRecords(aiLogRecords);
            // 旧字段保持"最后一次"语义，前端老逻辑不受影响
            vo.setAiLog(aiLogRecords.get(aiLogRecords.size() - 1).getAiLog());
        }
    }

    /**
     * 解析 {@code ai_log} JSON 数组为多条诊断记录。
     *
     * @param aiLog    数据库中的 ai_log 原始值
     * @param aiPhotos 旧字段 ai_photos（只存最后一次截图）
     * @return 诊断记录，按存储顺序（即上送时间升序）
     */
    private List<SystemTaskAiLogVO> parseAiLogRecords(String aiLog,
                                                      List<UploadDevicePicBO.UploadTaskPic> aiPhotos) {
        if (StrUtil.isBlank(aiLog)) {
            return CollUtil.isEmpty(aiPhotos)
                    ? Collections.emptyList()
                    : Collections.singletonList(SystemTaskAiLogVO.builder().aiPhotos(aiPhotos).build());
        }
        JSONArray array;
        try {
            Object parsed = JSONUtil.parse(aiLog);
            if (!(parsed instanceof JSONArray)) {
                // 历史数据是单个对象 / 单个值，整体当成一条
                return Collections.singletonList(SystemTaskAiLogVO.builder().aiLog(aiLog).aiPhotos(aiPhotos).build());
            }
            array = (JSONArray) parsed;
        } catch (Exception e) {
            log.warn("ai_log 不是合法JSON，按单条处理: {}", e.getMessage());
            return Collections.singletonList(SystemTaskAiLogVO.builder().aiLog(aiLog).aiPhotos(aiPhotos).build());
        }
        List<SystemTaskAiLogVO> result = new ArrayList<>(array.size());
        for (Object item : array) {
            if (!(item instanceof JSONObject)) {
                continue;
            }
            JSONObject obj = (JSONObject) item;
            SystemTaskAiLogVO aiLogVO = SystemTaskAiLogVO.builder()
                    .aiLog(obj.getStr("log"))
                    .createTime(parseAiLogTime(obj.getStr("createTime")))
                    .build();
            JSONArray photos = obj.getJSONArray("photos");
            if (CollUtil.isNotEmpty(photos)) {
                List<UploadDevicePicBO.UploadTaskPic> pics = new ArrayList<>(photos.size());
                for (Object photo : photos) {
                    if (!(photo instanceof JSONObject)) {
                        continue;
                    }
                    JSONObject photoObj = (JSONObject) photo;
                    pics.add(UploadDevicePicBO.UploadTaskPic.builder()
                            .file(photoObj.getStr("file"))
                            .fileName(photoObj.getStr("fileName"))
                            .fileOriginalName(photoObj.getStr("fileOriginalName"))
                            .build());
                }
                aiLogVO.setAiPhotos(pics);
            }
            result.add(aiLogVO);
        }
        return result.isEmpty()
                ? Collections.singletonList(SystemTaskAiLogVO.builder().aiLog(aiLog).aiPhotos(aiPhotos).build())
                : result;
    }

    private LocalDateTime parseAiLogTime(String time) {
        if (StrUtil.isBlank(time)) {
            return null;
        }
        try {
            return LocalDateTime.parse(time, AI_LOG_TIME_FORMATTER);
        } catch (Exception e) {
            log.warn("ai_log 记录时间解析失败: {}", time);
            return null;
        }
    }

    /**
     * 取消任务（公开入口，不带事务）。
     * <p>
     * 流程：
     * <ol>
     *     <li>预查询 + 状态校验（出事务）</li>
     *     <li>远端 HTTP cancelJob（出事务，不持 DB 连接）—— 100 台设备时唯一 jobId 去重，1 轮 N 次</li>
     *     <li>Redis 缓存剔除（不需 DB 连接）</li>
     *     <li>调 {@link #cancelTaskInTx}（短事务，纯 SQL）</li>
     * </ol>
     * <p>
     * 拆事务原因：原版本在 {@code @Transactional} 内调用远端 HTTP（{@code rpaClient.cancelJob}，
     * 最坏单次 25s：{@code connectTimeout=10000 + readTimeout=15000}），JDBC 连接被挂起超 10s
     * 触发 MySQL / 前置 LB 的 TCP idle 关闭，循环内后续 {@code updateById} 复用死连接报
     * {@code Communications link failure}。
     * <p>
     * 拆成"HTTP / Redis 出事务 + DB 短事务"两阶段后，事务内只跑纯 SQL，连接持有时间从「分钟级」压到「秒级」。
     *
     * @param taskCancelDTO 取消参数
     */
    @Override
    public void cancelTask(TaskCancelDTO taskCancelDTO) {
        // 旧入口保持向后兼容：默认 pauseEvent = false（管理后台"取消任务"按钮 / POST /social/task/log/cancel）
        cancelTask(taskCancelDTO, false);
    }

    /**
     * 取消任务 —— 带 pauseEvent 开关的重载。
     * <p>
     * 当 {@code pauseEvent = true} 时(风控熔断暂停场景):
     * <ul>
     *   <li>Phase 1~3 与常规取消完全一致 —— 预查询 / 校验 / 远端 cancelJob / Redis 缓存剔除 全部执行</li>
     *   <li>Phase 4 短事务内部会把 SystemTaskLog → CANCEL、DispatchJobTask → CANCEL、
     *       DispatchDevicePool.accountStatus 按 failCount 重置(仅 ACTIVE/QUEUE 设备)</li>
     *   <li><b>跳过</b> afterCommit 阶段 {@link SyncTaskStatusListen#handleEventAfterTaskCancelled}
     *       的事件状态收敛(避免把 PAUSED 改成 CANCELLED/FAILED),由调用方自己写 PAUSED</li>
     * </ul>
     *
     * @param taskCancelDTO 取消参数
     * @param pauseEvent     true 表示风控暂停模式 —— 跳过事件状态收敛
     */
    @Override
    public void cancelTask(TaskCancelDTO taskCancelDTO, boolean pauseEvent) {
        // ====== Phase 1: 预查询 + 校验（出事务，无 DB 写入）======
        SystemTask systemTask = taskService.getById(taskCancelDTO.getId());
        if (EmptyUtil.isNullOrEmpty(systemTask)) {
            String message = messageSource.getMessage("task.not.exists",
                    null, "该任务不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        // ★ 修复：systemTask.rpaJobId 为 null/空/"null"/非 UUID 时跳过 getTasks。
        //   与 59dd439b 在 Phase 2 加的 isValidJobId 同根问题 —— 队列任务(没下发到 RPA)rpaJobId 为空，
        //   直接 rpaClient.getTasks(null) 会把 @Var("job") 拼成 job=null 查询串，
        //   触发 RPA HTTP 400 {"job":["“null”不是一个有效的UUID"]}，整次 cancelTask 失败回滚。
        //   同时套 try-catch 防 RPA 不可达/其它异常把整次取消流程整挂，
        //   getTasks 失败时仍可走本地置 CANCEL + 缓存剔除。
        Map<String, GetTasksVo.RpaTask> collect = new HashMap<>();
        String sysRpaJobId = systemTask.getRpaJobId();
        if (isValidJobId(sysRpaJobId)) {
            try {
                GetTasksVo rpaTasks = rpaClient.getTasks(sysRpaJobId);
                if (!Objects.isNull(rpaTasks) && !rpaTasks.getResults().isEmpty()) {
                    collect.putAll(rpaTasks.getResults().stream().collect(
                            Collectors.toMap(GetTasksVo.RpaTask::getJob, Function.identity(), (o1, o2) -> o1)));
                }
            } catch (Exception ex) {
                log.warn("取消任务-查询RPA任务列表失败（已跳过远端取消，仅本地置 CANCEL + 剔缓存）, systemTaskId={}, rpaJobId={}",
                        systemTask.getId(), sysRpaJobId, ex);
            }
        } else {
            log.warn("取消任务-systemTask.rpaJobId 非法（队列任务或脏数据），跳过 getTasks, systemTaskId={}, rpaJobId={}",
                    systemTask.getId(), sysRpaJobId);
        }
        List<SystemTaskLog> systemTaskLogs = this.list(
                new LambdaQueryWrapper<SystemTaskLog>().eq(SystemTaskLog::getSystemTaskId, taskCancelDTO.getId()));
        if (EmptyUtil.isNullOrEmpty(systemTaskLogs)) {
            String message = messageSource.getMessage("task.log.not.exists",
                    null, "该任务日志不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        // 校验：所有日志都不能已是 CANCEL
//        for (SystemTaskLog systemTaskLog : systemTaskLogs) {
//            if (TaskStatusEnum.CANCEL.equals(systemTaskLog.getTaskStatus())) {
//                String message = messageSource.getMessage("task.status.invalid",
//                        null, "任务状态不对，不能进行操作", LocaleContextHolder.getLocale());
//                throw new BusinessException(message);
//            }
//        }

        // ====== Phase 2: 远端 HTTP 取消（出事务，唯一 jobId 去重，1 轮 N 次而非 N×N）======
        boolean hasInExecution = systemTaskLogs.stream()
                .anyMatch(l -> TaskStatusEnum.IN_EXECUTION.equals(l.getTaskStatus()));
        if (hasInExecution) {
            // 严格校验 rpaJobId：剔除 null / 空 / 字面量 "null" / 非 UUID 格式的脏数据。
            // 历史数据里曾出现 rpaJobId 被写入字面量字符串 "null"（上游反序列化 / 数据迁移脏值），
            // 直接透传给 RPA /jobs/stop 会触发 HTTP 400：{"job":["“null”不是一个有效的UUID"]}。
            Set<String> uniqueJobIds = systemTaskLogs.stream()
                    .map(SystemTaskLog::getRpaJobId)
                    .filter(SystemTaskLogServiceImpl::isValidJobId)
                    .collect(Collectors.toSet());

            // 记录被跳过的 IN_EXECUTION 但 rpaJobId 不合法的日志（数据一致性告警）
            long invalidCount = systemTaskLogs.stream()
                    .filter(l -> TaskStatusEnum.IN_EXECUTION.equals(l.getTaskStatus()))
                    .map(SystemTaskLog::getRpaJobId)
                    .filter(jobId -> !isValidJobId(jobId))
                    .count();
            if (invalidCount > 0) {
                log.warn("取消任务-IN_EXECUTION 日志存在非法 rpaJobId（已跳过 RPA 取消，仅本地置 CANCEL）," +
                                    " systemTaskId={}, invalidCount={}",
                        systemTask.getId(), invalidCount);
            }

            if (uniqueJobIds.isEmpty()) {
                // R28：IN_EXECUTION 但 rpaJobId 全部为空/非法（脏数据）→ 不调用 RPA，走本地强制取消：
                //   继续 Phase 3/4：缓存剔除 + 日志/调度任务置 CANCEL + 设备按池逻辑释放。
                //   （旧：抛「当前任务未运行或已中断」，此类任务永远无法取消）
                log.warn("取消任务-IN_EXECUTION 但无有效 rpaJobId（脏数据），本地强制取消，不调用 RPA, systemTaskId={}",
                        systemTask.getId());
            }
            log.info("取消任务-开始远端 cancelJob, systemTaskId={}, pauseEvent={}, uniqueJobIds={}",
                    systemTask.getId(), pauseEvent, uniqueJobIds);
            for (String jobId : uniqueJobIds) {
                // 取消前判断是否已完成
                GetTasksVo.RpaTask task = collect.get(jobId);
                if (Objects.nonNull(task)) {
                    if (RunProcessVo.State.RUNNING.equals(task.getState()) || RunProcessVo.State.WAITING.equals(task.getState())) {
                        RunProcessVo runProcessVo = rpaClient.cancelJob(new StopJobBody(jobId));
                        if (!runProcessVo.getSuccess()) {
                            throw new BusinessException(runProcessVo.getMsg());
                        }
                    }
                }
            }
        }

        // ====== Phase 3: Redis 缓存剔除（不需 DB 连接）======
        evictCaches(systemTask, systemTaskLogs);

        // ====== Phase 4: 短事务 DB（自注入走代理触发新事务边界）======
        self.cancelTaskInTx(systemTask, systemTaskLogs, pauseEvent);
    }

    /**
     * 批量取消任务：逐条复用 {@link #cancelTask(TaskCancelDTO)}，单条失败（任务不存在、未运行等）
     * 只记日志并计入失败数，不影响其余任务继续取消。
     * <p>
     * 兜底：当任务存在 IN_EXECUTION 日志、但所有日志都没有合法 rpaJobId（RPA 侧已无对应作业）时，
     * {@link #cancelTask} 会以「当前任务未运行，或已中断」拒绝取消；批量入口此时跳过远端取消，
     * 仅本地置 CANCEL，避免这类卡在执行中的历史任务无法取消。单条取消行为保持不变。
     *
     * @param taskIdsDTO 任务id集合
     * @return 取消失败的任务数量
     */
    @Override
    public int batchCancelTask(TaskIdsDTO taskIdsDTO) {
        List<String> taskIds = taskIdsDTO == null ? null : taskIdsDTO.getTaskIds();
        if (CollUtil.isEmpty(taskIds)) {
            String message = messageSource.getMessage("task.ids.not.empty",
                    null, "任务id不能为空", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        int failedCount = 0;
        for (String taskId : taskIds) {
            TaskCancelDTO taskCancelDTO = new TaskCancelDTO();
            taskCancelDTO.setId(taskId);
            try {
                if (needLocalCancel(taskId)) {
                    log.warn("批量取消任务-日志缺失合法 rpaJobId（RPA 已无对应作业），改为仅本地置 CANCEL, taskId={}", taskId);
                    cancelTaskLocally(taskId);
                } else {
                    cancelTask(taskCancelDTO);
                }
            } catch (Exception e) {
                failedCount++;
                log.warn("批量取消任务-单条取消失败, taskId={}, reason={}", taskId, e.getMessage());
            }
        }
        log.info("批量取消任务完成, total={}, failedCount={}", taskIds.size(), failedCount);
        return failedCount;
    }

    /**
     * 批量取消兜底判定：存在 IN_EXECUTION 日志、且所有日志都没有合法 rpaJobId 时，
     * {@link #cancelTask} 会以「当前任务未运行，或已中断」拒绝取消，此时改走仅本地置 CANCEL。
     *
     * @param taskId 任务id
     * @return true 表示需要走仅本地取消
     */
    private boolean needLocalCancel(String taskId) {
        List<SystemTaskLog> systemTaskLogs = this.list(
                new LambdaQueryWrapper<SystemTaskLog>().eq(SystemTaskLog::getSystemTaskId, taskId));
        if (CollUtil.isEmpty(systemTaskLogs)) {
            return false;
        }
        boolean hasInExecution = systemTaskLogs.stream()
                .anyMatch(l -> TaskStatusEnum.IN_EXECUTION.equals(l.getTaskStatus()));
        boolean hasValidJobId = systemTaskLogs.stream()
                .anyMatch(l -> isValidJobId(l.getRpaJobId()));
        return hasInExecution && !hasValidJobId;
    }

    /**
     * 仅本地置 CANCEL：跳过 RPA 远端取消，缓存剔除 + 短事务落库 + 调度状态同步与
     * {@link #cancelTask} 保持一致（仅批量取消入口使用）。
     *
     * @param taskId 任务id
     */
    private void cancelTaskLocally(String taskId) {
        SystemTask systemTask = taskService.getById(taskId);
        if (EmptyUtil.isNullOrEmpty(systemTask)) {
            String message = messageSource.getMessage("task.not.exists",
                    null, "该任务不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        List<SystemTaskLog> systemTaskLogs = this.list(
                new LambdaQueryWrapper<SystemTaskLog>().eq(SystemTaskLog::getSystemTaskId, taskId));
        if (EmptyUtil.isNullOrEmpty(systemTaskLogs)) {
            String message = messageSource.getMessage("task.log.not.exists",
                    null, "该任务日志不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        evictCaches(systemTask, systemTaskLogs);
        self.cancelTaskInTx(systemTask, systemTaskLogs, false);
    }

    /**
     * 取消任务 —— DB 短事务部分（package-private，仅 {@link #cancelTask} 通过 self 代理调用）。
     * <p>
     * 事务内只跑纯 SQL：SystemTaskLog 批量更新 + 批量同步 DispatchJobTask + DispatchDevicePool。
     * HTTP / Redis 已在 {@link #cancelTask} 阶段完成，事务内不再持外网连接，连接持有时间从「分钟级」压到「秒级」。
     * <p>
     * 当 {@code pauseEvent = true} 时(风控熔断暂停场景):跳过 afterCommit 阶段对
     * {@code social_dispatch_event.event_status} 的自动收敛(CANCELLED / FAILED / FINISHED),
     * 由调用方在事务外自行写 PAUSED(可恢复)。
     *
     * @param systemTask     主任务记录（已查好）
     * @param systemTaskLogs 全部任务日志（已查好，按 Phase 1 顺序保留）
     * @param pauseEvent     true 表示风控暂停模式 —— 跳过 afterCommit 事件状态维护
     */
    @Transactional(rollbackFor = Exception.class)
    public void cancelTaskInTx(SystemTask systemTask, List<SystemTaskLog> systemTaskLogs, boolean pauseEvent) {
        LocalDateTime now = LocalDateTime.now();

        // 1) 批量更新 SystemTaskLog → CANCEL（SUCCESS 跳过；非 IN_EXECUTION 的日志补 endTime）
        List<SystemTaskLog> toUpdateLogs = new ArrayList<>();
        for (SystemTaskLog systemTaskLog : systemTaskLogs) {
            if (TaskStatusEnum.SUCCESS.equals(systemTaskLog.getTaskStatus())) {
                // 保留原行为：成功的日志不动
                continue;
            }
            TaskStatusEnum before = systemTaskLog.getTaskStatus();
            systemTaskLog.setTaskStatus(TaskStatusEnum.CANCEL);
            // 与原逻辑对齐：endTime 仅对非 IN_EXECUTION 的日志设置（必须在覆盖状态前判断）
            if (!TaskStatusEnum.IN_EXECUTION.equals(before)) {
                systemTaskLog.setEndTime(now);
            }
            toUpdateLogs.add(systemTaskLog);
        }
        if (!toUpdateLogs.isEmpty()) {
            // 一次批量 UPDATE（MyBatis-Plus updateBatchById 走 JDBC executeBatch；
            // 100 条 ≈ 100 次单行 UPDATE 但都在一个事务里、连接池命中、毫秒级完成）
            this.updateBatchById(toUpdateLogs);
            log.info("取消任务-SystemTaskLog 批量置 CANCEL 完成, systemTaskId={}, pauseEvent={}, count={}",
                    systemTask.getId(), pauseEvent, toUpdateLogs.size());
        }

        // 2) 批量同步 DispatchJobTask + DispatchDevicePool（每设备 1 SELECT + 1 count + 1 UPDATE）
        Set<Long> affectedEventIds = batchSyncDispatchStateAfterCancel(systemTask, toUpdateLogs);
        if (systemTask.getEventId() != null) {
            affectedEventIds.add(systemTask.getEventId());
        }

        // 3) 更新 SystemTask 主记录状态 —— 用「变更后」的状态算优先级，与原行为一致：
        //    CANCEL 兜底，若仍有 SUCCESS 则取 SUCCESS。
        systemTask.setTaskStatus(computeMainStatusAfterCancel(systemTaskLogs));
        taskService.updateById(systemTask);

        // 4) 注册事件状态维护 afterCommit 回调
        //    风控暂停(pauseEvent=true)场景:跳过这一步,避免 handleEventAfterTaskCancelled 把 PAUSED 改成 CANCELLED/FAILED
        if (!pauseEvent && syncTaskStatusListen != null && !affectedEventIds.isEmpty()) {
            registerEventMaintenanceCallbacks(systemTask, affectedEventIds);
        }
    }

    /**
     * Redis 缓存剔除 —— 复刻原 cancelTask 的 IN_EXECUTION / 非 IN_EXECUTION 分支语义：
     * <ul>
     *     <li>IN_EXECUTION 的日志 → 剔一级缓存 {@code task/{systemTask.deviceIp 的纯 IP}}</li>
     *     <li>SUCCESS 的日志 → 跳过（与原 forEach 中的 return 一致）</li>
     *     <li>其它状态的日志 → 剔二级缓存 {@code toDoTask/{log.deviceIp 的纯 IP}}</li>
     * </ul>
     * 注意：原代码在 forEach 内对每条 IN_EXECUTION 日志都重复剔同一 key（{@code systemTask.deviceIp} 不变），
     * 这里去重为只剔一次；同时每条非 SUCCESS 非 IN_EXECUTION 的日志仍各自剔自己的二级缓存 key（key 来自 log.deviceIp，与 systemTask 不同）。
     */
    private void evictCaches(SystemTask systemTask, List<SystemTaskLog> systemTaskLogs) {
        boolean primaryCacheEvicted = false;
        for (SystemTaskLog systemTaskLog : systemTaskLogs) {
            if (TaskStatusEnum.IN_EXECUTION.equals(systemTaskLog.getTaskStatus())) {
                if (primaryCacheEvicted) {
                    continue;
                }
                String pureIp = extractPureIp(systemTask.getDeviceIp());
                if (StrUtil.isNotBlank(pureIp)) {
                    String oneKey = ONE_CACHE_KEY + pureIp;
                    Boolean deleted = redisTemplate.delete(oneKey);
                    log.info("取消任务-一级缓存已剔除, key={}, deleted={}, systemTaskId={}",
                            oneKey, deleted, systemTask.getId());
                } else {
                    log.warn("取消任务-一级缓存跳过, deviceIp 为空, systemTaskId={}", systemTask.getId());
                }
                // 释放板卡预占槽位并唤醒排队任务
                releaseBoardSlotOnCancel(systemTask);
                primaryCacheEvicted = true;
            } else if (TaskStatusEnum.SUCCESS.equals(systemTaskLog.getTaskStatus())) {
                // SUCCESS 不动缓存（与原 forEach 中的 return 一致）
                continue;
            } else {
                String pureIp = extractPureIp(systemTaskLog.getDeviceIp());
                if (StrUtil.isBlank(pureIp)) {
                    log.warn("取消任务-二级缓存跳过, deviceIp 为空, systemTaskLogId={}", systemTaskLog.getId());
                    continue;
                }
                String twoKey = TWO_CACHE_KEY + pureIp;
                boolean removed = removeMatchingFromTwoCache(twoKey, Long.valueOf(systemTask.getId()));
                log.info("取消任务-二级缓存已剔除, key={}, removed={}, systemTaskId={}",
                        twoKey, removed, systemTask.getId());

                // 同步从板卡 FIFO 队列移除（排队任务取消后不应再被 SlotDispatchListener 唤醒）
                removeFromBoardQueue(systemTask, systemTaskLog);
            }
        }
    }

    /**
     * 批量同步调度中心状态。
     * <p>
     * 与原 {@code syncDispatchStateAfterCancel} 语义一致：每个 (deviceId, rpaJobId) 找到的 DispatchJobTask
     * → CANCEL（带审计日志），设备池状态按 fail/timeout 计数重算。
     * <p>
     * 优化：所有 DispatchJobTask 用 1 次 SELECT 拉回（不再每设备 1 次），匹配后逐条
     * {@code jobTaskWriter.updateById(jt, before)} 走审计（保留每行 audit log）；
     * 设备池仍按每设备 1 次 count + 1 次 update，但全部在事务里、无外网等待，毫秒级完成。
     * <p>
     * <b>队列任务兜底：</b>对 rpaJobId 为空（仍在 L2 队列 / BE_EXECUTED / IN_QUEUE，从未派发或
     * 重入队列未拿到新 rpaJobId）的日志，按 deviceId 维度兜底匹配非终态 DispatchJobTask，
     * 找到就一并置 CANCEL。否则这些任务的 {@code social_dispatch_job_task} /
     * {@code social_dispatch_job_task_log} 不会被取消动作维护，指令控制台查询时
     * 看到残留的非终态记录，与 SystemTaskLog 已 CANCEL 的事实矛盾。
     *
     * @return 实际被改到的 DispatchJobTask.eventId 集合（去重）；调用方用它维护事件状态
     */
    private Set<Long> batchSyncDispatchStateAfterCancel(SystemTask systemTask,
                                                       List<SystemTaskLog> toUpdateLogs) {
        Long projectId = systemTask.getProjectId();
        if (projectId == null || dispatchJobTaskRepository == null) {
            return Collections.emptySet();
        }

        // 1) 收集 deviceIds + 精确匹配键（deviceId:rpaJobId）+ 队列兜底维度（仅 deviceId）
        Set<Long> deviceIds = new HashSet<>();
        List<String> deviceJobKeys = new ArrayList<>();
        List<Long> queueOnlyDeviceIds = new ArrayList<>();
        for (SystemTaskLog log : toUpdateLogs) {
            if (StrUtil.isBlank(log.getDeviceId())) {
                continue;
            }
            Long deviceId = Long.valueOf(log.getDeviceId());
            deviceIds.add(deviceId);
            if (StrUtil.isNotBlank(log.getRpaJobId())) {
                deviceJobKeys.add(log.getDeviceId() + ":" + log.getRpaJobId());
            } else {
                // ★ 队列任务 / rpaJobId 已清空 的 log：按 deviceId 维度兜底匹配 DispatchJobTask
                queueOnlyDeviceIds.add(deviceId);
            }
        }
        if (deviceIds.isEmpty()) {
            return Collections.emptySet();
        }

        Set<Long> eventIds = new HashSet<>();

        // 2) 一次 SELECT 拉回所有候选 DispatchJobTask（IN_EXECUTION/BE_EXECUTED/IN_QUEUE）
        List<DispatchJobTask> jobTasks = dispatchJobTaskRepository.getService().list(
                new LambdaQueryWrapper<DispatchJobTask>()
                        .eq(DispatchJobTask::getProjectId, projectId)
                        .in(DispatchJobTask::getDeviceId, deviceIds)
                        .in(DispatchJobTask::getTaskStatus,
                                TaskStatusEnum.IN_EXECUTION,
                                TaskStatusEnum.BE_EXECUTED,
                                TaskStatusEnum.IN_QUEUE)
                        .orderByDesc(DispatchJobTask::getTriggerTime));

        // 3) 两套索引：精确 (deviceId:rpaJobId) + 队列兜底 (deviceId)
        //    兜底映射每个 deviceId 只保留最新一条（已 orderByDesc triggerTime），避免一台设备多条
        //    历史 DispatchJobTask（不同事件）被一并置 CANCEL 导致事件状态错乱。
        Map<String, DispatchJobTask> jobTaskMap = new HashMap<>();
        Map<Long, DispatchJobTask> queueOnlyJobTaskMap = new HashMap<>();
        Set<Long> matchedQueueOnlyDeviceIds = new HashSet<>();
        for (DispatchJobTask jt : jobTasks) {
            // 精确维度（rpaJobId 非空时）
            if (StrUtil.isNotBlank(jt.getRpaJobId())) {
                String key = jt.getDeviceId() + ":" + jt.getRpaJobId();
                jobTaskMap.putIfAbsent(key, jt);
            }
            // 兜底维度（仅在还没为本 deviceId 收集过最新一条时填充）
            Long devId = Long.valueOf(jt.getDeviceId());
            if (queueOnlyDeviceIds.contains(devId)
                    && !matchedQueueOnlyDeviceIds.contains(devId)) {
                queueOnlyJobTaskMap.put(devId, jt);
                matchedQueueOnlyDeviceIds.add(devId);
            }
            if (jt.getEventId() != null) {
                eventIds.add(jt.getEventId());
            }
        }

        // 4) 逐条置 CANCEL（保留 jobTaskWriter 的逐行审计日志写入 → 自动写 DispatchJobTaskLog）
        LocalDateTime now = LocalDateTime.now();
        int updatedJobTasks = 0;
        // 4.1) 精确匹配：已派发过的 log 按 (deviceId, rpaJobId) 命中
        for (String key : deviceJobKeys) {
            DispatchJobTask jt = jobTaskMap.get(key);
            if (jt == null) {
                continue;
            }
            TaskStatusEnum before = jt.getTaskStatus();
            jt.setTaskStatus(TaskStatusEnum.CANCEL);
            jt.setFinishTime(now);
            jobTaskWriter.updateById(jt, before);
            updatedJobTasks++;
        }
        // 4.2) 队列兜底：rpaJobId 为空的 log 按 deviceId 命中（每设备仅最新一条）
        for (Long deviceId : queueOnlyDeviceIds) {
            DispatchJobTask jt = queueOnlyJobTaskMap.get(deviceId);
            if (jt == null) {
                continue;
            }
            TaskStatusEnum before = jt.getTaskStatus();
            jt.setTaskStatus(TaskStatusEnum.CANCEL);
            jt.setFinishTime(now);
            jobTaskWriter.updateById(jt, before);
            updatedJobTasks++;
        }
        log.info("取消任务-DispatchJobTask 批量置 CANCEL 完成, systemTaskId={}, count={} (精确={}, 队列兜底={})",
                systemTask.getId(), updatedJobTasks, deviceJobKeys.size(), queueOnlyDeviceIds.size());

        // 3) 设备池状态：每设备 1 次 count，然后统一走 DeviceStatusService（按失败次数分成 EXCEPTION / IDLE 两条 SQL）。
        //    ★ 仅 ACTIVE/QUEUE 的行被改（与 EventExecutionService#adjustQueueDevicesToIdleOrException 对齐）：
        //      取消任务不应改写 EXCEPTION / DISABLED 设备的 account_status（这些是已标记的坏机器或被禁用的设备，
        //      保留标记供后续派单过滤）。
        java.util.Map<String, Long> failCountByDevice = new java.util.LinkedHashMap<>();
        for (Long deviceId : deviceIds) {
            try {
                long failCount = dispatchJobTaskRepository.getService().count(
                        new LambdaQueryWrapper<DispatchJobTask>()
                                .eq(DispatchJobTask::getProjectId, projectId)
                                .eq(DispatchJobTask::getDeviceId, deviceId)
                                .and(w -> w.eq(DispatchJobTask::getTaskStatus, TaskStatusEnum.FAIL)
                                        .or().eq(DispatchJobTask::getTaskStatus, TaskStatusEnum.TIMEOUT)));
                failCountByDevice.put(String.valueOf(deviceId), failCount);
            } catch (Exception e) {
                log.error("取消任务后统计设备失败次数异常, projectId={}, deviceId={}", projectId, deviceId, e);
            }
        }
        try {
            deviceStatusService.settleBatch(projectId, failCountByDevice, true, null);
        } catch (Exception e) {
            log.error("取消任务后同步设备池状态异常, projectId={}, deviceIds={}", projectId, failCountByDevice.keySet(), e);
        }

        // 4) WS 推送设备池变更 —— 项目级再确认一次（DeviceStatusService 仅在有行被改时推送）
        eventPublisher.publishEvent(new DispatchEventChangedEvent(String.valueOf(projectId), null));
        return eventIds;
    }

    /**
     * 计算 SystemTask 主记录取消后的状态 —— 复用原 priorityOrder 语义：
     * FAIL > IN_EXECUTION > IN_QUEUE > BE_EXECUTED > SUCCESS > CANCEL。
     * 取消后大部分日志已被改为 CANCEL，所以结果通常是 SUCCESS（如有）或 CANCEL（兜底）。
     */
    private static final TaskStatusEnum[] MAIN_STATUS_PRIORITY = {
            TaskStatusEnum.FAIL,
            TaskStatusEnum.IN_EXECUTION,
            TaskStatusEnum.IN_QUEUE,
            TaskStatusEnum.BE_EXECUTED,
            TaskStatusEnum.SUCCESS,
            TaskStatusEnum.CANCEL
    };

    private static TaskStatusEnum computeMainStatusAfterCancel(List<SystemTaskLog> systemTaskLogs) {
        List<TaskStatusEnum> statuses = systemTaskLogs.stream()
                .map(SystemTaskLog::getTaskStatus).toList();
        for (TaskStatusEnum status : MAIN_STATUS_PRIORITY) {
            if (statuses.contains(status)) {
                return status;
            }
        }
        return TaskStatusEnum.CANCEL;
    }

    /**
     * 注册事件状态维护 afterCommit 回调 —— 与原 cancelTask 末段逻辑一致。
     * <p>
     * 必须注册 afterCommit 而非当前事务里直接调，原因见原 cancelTask 注释：worker 线程可能在
     * commit 前启动，读到旧状态导致 allTerminal 提前 return。
     */
    private void registerEventMaintenanceCallbacks(SystemTask systemTask, Set<Long> affectedEventIds) {
        final Long projectId = systemTask.getProjectId();
        for (final Long eventId : affectedEventIds) {
            try {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        try {
                            syncTaskStatusListen.handleEventAfterTaskCancelled(eventId, projectId);
                        } catch (Exception ex) {
                            log.error("afterCommit 维护事件状态异常, systemTaskId={}, eventId={}",
                                    systemTask.getId(), eventId, ex);
                        }
                    }
                });
            } catch (Exception ex) {
                // registerSynchronization 要求事务 active；非事务场景兜底同步调一次
                log.warn("注册事件状态维护 afterCommit 失败，改为同步调用, systemTaskId={}, eventId={}",
                        systemTask.getId(), eventId, ex);
                try {
                    syncTaskStatusListen.handleEventAfterTaskCancelled(eventId, projectId);
                } catch (Exception ex2) {
                    log.error("同步兜底维护事件状态仍异常, systemTaskId={}, eventId={}",
                            systemTask.getId(), eventId, ex2);
                }
            }
        }
    }

    /**
     * 安全地从 {@code deviceIp}（形如 {@code 192.168.1.1:8080}）中提取纯 IP。
     * <p>
     * 原代码用 {@code substring(0, indexOf(":"))}，当 deviceIp 不含 {@code ":"} 时
     * {@code indexOf} 返回 {@code -1}，{@code substring(0, -1)} 会抛
     * {@link StringIndexOutOfBoundsException}。本方法统一兼容"带端口"和"纯 IP"两种格式。
     *
     * @param deviceIp 原始 deviceIp；为 null / 空直接返回 null
     * @return 纯 IP；入参为 null / 空 / 无 {@code ":"} 时返回原值或 null
     */
    private static String extractPureIp(String deviceIp) {
        if (StrUtil.isBlank(deviceIp)) {
            return null;
        }
        int idx = deviceIp.indexOf(StrUtil.COLON);
        if (idx < 0) {
            return deviceIp;
        }
        return deviceIp.substring(0, idx);
    }

    /**
     * 校验 RPA jobId 是否合法（剔除 null / 空 / 字面量 "null" / 非 UUID 格式的脏数据）。
     * <p>
     * 历史线上曾出现 SystemTaskLog.rpaJobId 被写入字面量字符串 {@code "null"} 的脏数据
     * （上游 JSON 反序列化 / 数据迁移 / 测试残留），按 {@code StrUtil.isNotBlank} 过滤
     * 仍会放行，导致 {@code rpaClient.cancelJob(new StopJobBody("null"))} 触发 RPA
     * 接口 HTTP 400：{@code {"job":["“null”不是一个有效的UUID"]}}。
     * <p>
     * RPA {@code /jobs/stop} 要求合法 UUID（{@code java.util.UUID.fromString} 能解析），
     * 因此这里直接用 UUID 格式做强校验。
     *
     * @param jobId 候选 RPA jobId
     * @return true 表示可放心下发到 RPA；false 表示脏数据 / 缺值，需要跳过
     */
    private static boolean isValidJobId(String jobId) {
        if (StrUtil.isBlank(jobId)) {
            return false;
        }
        // 排除 JSON 反序列化或上游写入的 "null" 字面量（4 字符：n/u/l/l）
        if ("null".equalsIgnoreCase(jobId)) {
            return false;
        }
        try {
            java.util.UUID.fromString(jobId);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * 取消执行中任务时释放板卡预占槽位并唤醒排队任务。
     */
    private void releaseBoardSlotOnCancel(SystemTask systemTask) {
        try {
            if (StrUtil.isBlank(systemTask.getDeviceId())) {
                return;
            }
            Long deviceId = Long.valueOf(systemTask.getDeviceId());
            cn.callfans.mobile.api.entities.MobileDevice device = mobileDeviceService.getById(deviceId);
            if (device == null || StrUtil.isBlank(device.getNodeIp())) {
                return;
            }
            String nodeIp = device.getNodeIp();
            String deviceIp = device.getDeviceIp();
            boardQueueService.clearInflight(nodeIp, deviceIp);
            eventPublisher.publishEvent(
                    new cn.callfans.social.api.config.api.event.AiboxSlotReleasedEvent(
                            this, nodeIp, deviceIp, "CANCEL"));
            log.info("取消任务-板卡槽位已释放, nodeIp={}, deviceIp={}, systemTaskId={}",
                    nodeIp, deviceIp, systemTask.getId());
        } catch (Exception e) {
            log.warn("取消任务-板卡槽位释放异常, systemTaskId={}", systemTask.getId(), e);
        }
    }

    /**
     * 取消任务时从板卡 FIFO 队列移除。
     * <p>
     * 排队中的任务（IN_QUEUE / BE_EXECUTED）被取消后，必须从 {@code boardQueue:{nodeIp}} 移除，
     * 否则 {@link cn.callfans.social.api.config.server.job.SlotDispatchListener} 仍会把它弹出执行。
     * 通过 deviceId 查设备拿到 nodeIp，再按 logId 精确移除。
     */
    private void removeFromBoardQueue(SystemTask systemTask, SystemTaskLog systemTaskLog) {
        try {
            String deviceIdStr = StrUtil.isNotBlank(systemTaskLog.getDeviceId())
                    ? systemTaskLog.getDeviceId()
                    : systemTask.getDeviceId();
            if (StrUtil.isBlank(deviceIdStr)) {
                return;
            }
            Long deviceId = Long.valueOf(deviceIdStr);
            cn.callfans.mobile.api.entities.MobileDevice device = mobileDeviceService.getById(deviceId);
            if (device == null || StrUtil.isBlank(device.getNodeIp())) {
                return;
            }
            Long logId = systemTaskLog.getId() != null ? Long.valueOf(systemTaskLog.getId()) : null;
            if (logId == null) {
                return;
            }
            boardQueueService.remove(device.getNodeIp(), logId);
            boardQueueService.clearInflight(device.getNodeIp(), device.getDeviceIp());
            log.info("取消任务-板卡队列已移除, nodeIp={}, logId={}, systemTaskId={}",
                    device.getNodeIp(), logId, systemTask.getId());
        } catch (Exception e) {
            log.warn("取消任务-板卡队列移除异常, systemTaskId={}, systemTaskLogId={}",
                    systemTask.getId(), systemTaskLog.getId(), e);
        }
    }

    /**
     * 从二级缓存（队列任务列表）{@code toDoTask/{pureIp}} 中删除 systemTaskId 匹配的那一项。
     * <p>
     * 主路径：{@code LREM key 1 SystemTaskMessageDTO}，由 Redis 按字节比较删除第一个匹配。
     * <p>
     * 兜底：LREM 因对象序列化差异未命中时（例如 Redis 端元素来自不同 RPC 反序列化路径，
     * JDK 序列化字节流出现轻微差异），重新 range 列表 → 过滤掉匹配项 → 重建列表：
     * {@code DEL key} + {@code RPUSH key item1 item2 ...}。重建期间 key 短暂为空，
     * 对消费侧仅意味着"队列任务被取走"，可接受。
     *
     * @param cacheKey     完整 Redis key（含 {@link #TWO_CACHE_KEY} 前缀）
     * @param systemTaskId 要剔除的 systemTask.id
     * @return true 表示至少有一个元素被剔除（无论是 LREM 还是重建路径）
     */
    private boolean removeMatchingFromTwoCache(String cacheKey, Long systemTaskId) {
        if (StrUtil.isBlank(cacheKey) || systemTaskId == null) {
            return false;
        }
        // 1) 先 range 出当前列表（最多 10000，防 OOM；正常队列远小于此）
        List<Object> taskList;
        try {
            taskList = redisTemplate.opsForList().range(cacheKey, 0, 9999);
        } catch (Exception ex) {
            log.warn("取消任务-二级缓存range失败, key={}, err={}", cacheKey, ex.getMessage());
            return false;
        }
        if (taskList == null || taskList.isEmpty()) {
            return false;
        }

        // 2) 在反序列化后的列表中找出匹配项
        List<SystemTaskMessageDTO> matched = new ArrayList<>();
        for (Object obj : taskList) {
            if (obj instanceof SystemTaskMessageDTO tm
                    && tm.getSystemTask() != null
                    && systemTaskId.equals(tm.getSystemTask().getId())) {
                matched.add(tm);
            }
        }
        if (matched.isEmpty()) {
            return false;
        }

        // 3) 主路径：LREM 第一个匹配对象（按字节比较，与 Redis 端的元素一致即可命中）
        try {
            Long removed = redisTemplate.opsForList().remove(cacheKey, 1, matched.get(0));
            if (removed != null && removed > 0) {
                return true;
            }
        } catch (Exception ex) {
            log.warn("取消任务-二级缓存LREM异常, key={}, err={}", cacheKey, ex.getMessage());
        }

        // 4) 兜底：LREM 没命中，重建列表（DEL + RPUSH）
        log.warn("取消任务-二级缓存LREM未命中, 走重建列表, key={}, systemTaskId={}",
                cacheKey, systemTaskId);
        List<Object> remaining = new ArrayList<>(taskList.size());
        boolean removedAny = false;
        for (Object obj : taskList) {
            if (!removedAny
                    && obj instanceof SystemTaskMessageDTO tm
                    && tm.getSystemTask() != null
                    && systemTaskId.equals(tm.getSystemTask().getId())) {
                removedAny = true;
                continue;
            }
            remaining.add(obj);
        }
        if (!removedAny) {
            return false;
        }
        try {
            redisTemplate.delete(cacheKey);
            if (!remaining.isEmpty()) {
                redisTemplate.opsForList().rightPushAll(cacheKey, remaining.toArray());
            }
            return true;
        } catch (Exception ex) {
            log.error("取消任务-二级缓存重建列表失败, key={}, err={}", cacheKey, ex.getMessage(), ex);
            return false;
        }
    }

}

package cn.callfans.admin.social.controller.admin.task;

import cn.callfans.commons.constants.ServiceStatus;
import cn.callfans.commons.core.domain.entity.SysUsers;
import cn.callfans.commons.utils.bean.PropertyUtils;
import cn.callfans.commons.annotation.DataScope;
import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.dto.forest.body.SysUser;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.dto.task.*;
import cn.callfans.social.api.config.api.entities.DynamicForm;
import cn.callfans.social.api.config.api.entities.SystemTask;
import cn.callfans.social.api.config.api.entities.SystemTaskLog;
import cn.callfans.social.api.config.api.utils.InputStreamImageMerger;
import cn.callfans.social.api.config.api.vo.task.DownloadSystemTaskLogVO;
import cn.callfans.social.api.config.api.vo.task.SystemTaskLogExcelVO;
import cn.callfans.social.api.config.api.vo.task.TaskAddVO;
import cn.callfans.social.api.config.api.entities.UploadDevicePicBO;
import cn.callfans.social.api.config.api.service.IDynamicFormService;
import cn.callfans.social.api.config.api.service.ISystemTaskLogService;
import cn.callfans.social.api.config.api.service.ISystemTaskService;
import cn.callfans.commons.local.ISysUserService;
import cn.callfans.social.api.config.server.utils.TaskDocumentCsvReader;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.json.JSONObject;
import com.alibaba.excel.EasyExcel;
import com.alibaba.excel.write.style.column.LongestMatchColumnWidthStyleStrategy;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.gy.oss.OssUtil;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.awt.*;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.lang.reflect.Field;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.*;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

import static cn.callfans.social.api.config.api.utils.InputStreamImageMerger.mergeImageStreams;

/**
 * 任务前端控制器
 *
 * @author callfans
 */
@RestController
@RequestMapping("/social/task")
@Slf4j
public class SystemTaskController {

    @Resource
    private ISystemTaskService taskService;
    @Resource
    private ISystemTaskLogService systemTaskLogService;
    @Resource
    private IDynamicFormService dynamicFormService;
    @Resource
    private OssUtil ossUtil;
    @Value("${rpa.task.bucket:task-screenshot-bucket}")
    private String bucketName;
//    @Resource
//    private SsoClient ssoClient;

    @Resource
    private MessageSource messageSource;

    /**
     * taskDocuments 解析组件，「直接导出」与「导出到飞书文档」共用
     */
    @Resource
    private TaskDocumentCsvReader taskDocumentCsvReader;

    /**
     * 异步执行保存与设备分发的线程池，复用 framework/ThreadPoolConfig#socialThreadPoolTaskExecutor。
     */
    @Resource(name = "social-thread")
    private ThreadPoolTaskExecutor socialThreadPool;

    /**
     * 分页查询任务
     *
     * @param taskPageDTO 查询参数
     * @return 结果
     */
    @DataScope
    @PostMapping("/failure-summary")
    public AjaxResult<Map<String, Long>> failureSummary(@RequestBody TaskPageDTO criteria) {
        return AjaxResult.success(ServiceStatus.SUCCESS, taskService.failureSummary(criteria));
    }

    @DataScope
    @PostMapping("/page")
    public AjaxResult<Page<JSONObject>> findPage(@RequestBody TaskPageDTO taskPageDTO) {
        Page<JSONObject> page = taskService.findPage(taskPageDTO);
        return AjaxResult.success(ServiceStatus.SUCCESS, page);
    }

    /**
     * 保存任务并触发设备分发/执行。Plan B（修复 commit 72581136 引入的 401）：
     * <ul>
     *     <li>控制器同步返回 {@link AjaxResult}：先调
     *         {@code taskService.saveTaskAndExecute(taskDTO, true)} 完成写库 + 离线设备入 {@code toDoTask/{ip}} Redis 队列，
     *         拿到 {@link TaskAddVO}（含任务 id）后立即返回，<b>不再返回 {@link CompletableFuture}</b>，
     *         从而避免 Spring MVC 触发 async dispatch 后 Spring Security 6 在 STATELESS 模式下
     *         重新走 SecurityContextHolder 时拉到空 context 的 401。</li>
     *     <li>写库之外的分发执行交给 {@link #socialThreadPool} 上的 fire-and-forget
     *         {@link CompletableFuture#runAsync(Runnable)}：worker 线程从 DB 拉回最新
     *         {@link SystemTask}/{@code DynamicForm}/{@link SystemTaskLog}，再调
     *         {@code taskService.executeNow(...)} 完成在线设备的入队，与 servlet 线程解耦。</li>
     *     <li>与原同步版本相比保留了"不阻塞 servlet 线程做长任务"的目标，但杜绝了
     *         {@link CompletableFuture} 返回值 → Spring MVC Async → Spring Security 二次验证的链路。</li>
     * </ul>
     *
     * @param taskDTO 任务参数
     * @return 含任务 id 的响应体
     */
    @PostMapping
    public AjaxResult<TaskAddVO> saveTaskAndExecute(@RequestBody TaskDTO taskDTO) {
        log.info("开始保存任务并异步分发, title={}, creatorId={}",
                taskDTO.getTitle(), taskDTO.getCreatorId());

        // 1) 同步：写库 + 离线设备入队，立即拿到 TaskAddVO
        TaskAddVO taskAddVO = taskService.saveTaskAndExecute(taskDTO, Boolean.TRUE);

        // 2) 异步：分发执行丢到 worker 池，与 servlet 线程解耦
        dispatchExecutionToWorker(taskDTO, taskAddVO);
        return AjaxResult.success(taskAddVO);
    }

    /**
     * 在线设备分发执行放到 {@link #socialThreadPool}：
     * <ol>
     *     <li>servlet 线程把 SecurityContext 引用传给 worker</li>
     *     <li>worker 从 DB 重新加载 systemTask / dynamicForm / systemTaskLogs（防止 servlet 线程上的对象在 worker 内失效）</li>
     *     <li>调到 {@code taskService.executeNow(...)} 完成在线设备的入队</li>
     *     <li>异常在 worker 内捕获记日志，<b>不影响前端已经收到的 200 响应</b></li>
     * </ol>
     */
    private void dispatchExecutionToWorker(TaskDTO taskDTO, TaskAddVO taskAddVO) {
        if (taskAddVO == null || taskAddVO.getId() == null) {
            log.warn("异步分发跳过：TaskAddVO 或 id 为空, title={}", taskDTO.getTitle());
            return;
        }
        final SecurityContext securityContext = SecurityContextHolder.getContext();
        final Long taskId = taskAddVO.getId();
        final String programId = taskDTO.getProgramId();
        final String title = taskDTO.getTitle();

        CompletableFuture.runAsync(() -> {
            SecurityContext previousContext = SecurityContextHolder.getContext();
            try {
                SecurityContextHolder.setContext(securityContext);
                SystemTask systemTask = taskService.getById(taskId);
                if (systemTask == null) {
                    log.warn("异步分发跳过：任务记录已被删除, taskId={}", taskId);
                    return;
                }
                DynamicForm dynamicForm = programId == null ? null : dynamicFormService.getById(programId);
                if (dynamicForm == null) {
                    // ★ Fix-C：dynamicForm 缺失是 fail-fast 类问题，把 SystemTask 标 FAIL + 写日志，
                    //   不再沉默 return；前端后续可通过 rpaJobId=null / status=FAIL 排查。
                    log.error("异步分发失败：表单配置不存在, taskId={}, programId={}, title={}",
                            taskId, programId, title);
                    markSystemTaskFailed(taskId, "表单配置不存在: programId=" + programId);
                    return;
                }
                List<SystemTaskLog> logs = systemTaskLogService.list(
                        Wrappers.lambdaQuery(SystemTaskLog.class).eq(SystemTaskLog::getSystemTaskId, taskId));
                taskService.executeNow(taskDTO, systemTask, dynamicForm, logs);
                log.info("异步分发执行任务完成, taskId={}, title={}", taskId, title);
            } catch (Exception e) {
                // ★ Fix-C：把异常事件升级到 error 级别 + 写 taskData 失败原因 + 标记 FAIL，
                //   防止"前端 200 OK、DB 卡在 BE_EXECUTED/IN_EXECUTION"的沉默失败。
                log.error("异步分发执行任务失败, taskId={}, title={}, errorClass={}, errorMsg={}",
                        taskId, title, e.getClass().getSimpleName(), e.getMessage(), e);
                markSystemTaskFailed(taskId,
                        "异步分发异常: " + e.getClass().getSimpleName() + ": " + e.getMessage());
            } finally {
                // worker 线程上的 SecurityContext 仅本次任务可见，避免污染线程池被复用时的状态
                SecurityContextHolder.setContext(previousContext);
            }
        }, socialThreadPool);
    }

    /**
     * Fix-C：异步 worker 失败兜底 —— 把 SystemTask 标 FAIL 并把失败原因写进 taskData。
     * <p>
     * 失败语义：
     * <ul>
     *     <li>{@code task_status} → FAIL</li>
     *     <li>{@code task_data._async_error} = 异常类名 + message</li>
     *     <li>{@code task_data._async_failed_at} = 当前时间</li>
     * </ul>
     * 幂等：如果任务已经是终态（SUCCESS/FAIL/CANCEL/TIMEOUT）则跳过，避免覆盖。
     */
    private void markSystemTaskFailed(Long taskId, String reason) {
        try {
            SystemTask latest = taskService.getById(taskId);
            if (latest == null) {
                return;
            }
            cn.callfans.social.api.config.api.enums.TaskStatusEnum cur = latest.getTaskStatus();
            if (cur == cn.callfans.social.api.config.api.enums.TaskStatusEnum.SUCCESS
                    || cur == cn.callfans.social.api.config.api.enums.TaskStatusEnum.FAIL
                    || cur == cn.callfans.social.api.config.api.enums.TaskStatusEnum.CANCEL
                    || cur == cn.callfans.social.api.config.api.enums.TaskStatusEnum.TIMEOUT
                    || cur == cn.callfans.social.api.config.api.enums.TaskStatusEnum.NOT_EXECUTED) {
                return;
            }
            Map<String, Object> data = latest.getTaskData();
            if (data == null) {
                data = new HashMap<>();
            }
            data.put("_async_error", reason);
            data.put("_async_failed_at", LocalDateTime.now().toString());
            latest.setTaskData(data);
            latest.setTaskStatus(cn.callfans.social.api.config.api.enums.TaskStatusEnum.FAIL);
            taskService.updateById(latest);
            // 子任务日志还停在 BE_EXECUTED/IN_EXECUTION/IN_QUEUE 时会挡住同设备后续任务（isDeviceBusyInDb 判忙），
            // 这里同步收口为 FAIL，避免下一次任务被误判“设备运行中”而进入无法消费的队列。
            try {
                List<SystemTaskLog> activeLogs = systemTaskLogService.list(
                        Wrappers.lambdaQuery(SystemTaskLog.class)
                                .eq(SystemTaskLog::getSystemTaskId, taskId)
                                .in(SystemTaskLog::getTaskStatus,
                                        cn.callfans.social.api.config.api.enums.TaskStatusEnum.BE_EXECUTED,
                                        cn.callfans.social.api.config.api.enums.TaskStatusEnum.IN_EXECUTION,
                                        cn.callfans.social.api.config.api.enums.TaskStatusEnum.IN_QUEUE));
                for (SystemTaskLog l : activeLogs) {
                    l.setTaskStatus(cn.callfans.social.api.config.api.enums.TaskStatusEnum.FAIL);
                    if (l.getFailReason() == null || l.getFailReason().isBlank()) l.setFailReason(reason);
                    systemTaskLogService.updateById(l);
                }
            } catch (Exception logEx) {
                log.warn("异步 worker 失败同步子任务日志失败, taskId={}, err={}", taskId, logEx.getMessage());
            }
            log.warn("异步 worker 失败已落库, taskId={}, status=FAIL, reason={}", taskId, reason);
        } catch (Exception e) {
            log.error("markSystemTaskFailed 二次失败, taskId={}", taskId, e);
        }
    }

    /**
     * 批量删除任务
     *
     * @param taskIdsDTO 任务参数
     * @return 结果
     */
    @DeleteMapping
    public AjaxResult<?> deleteBatchTask(@RequestBody TaskIdsDTO taskIdsDTO) {
        taskService.deleteBatchTask(taskIdsDTO.getTaskIds());
        return AjaxResult.success();
    }

    /**
     * 根据id查询任务
     *
     * @param id 任务id
     * @return 结果
     */
    @GetMapping("/{id}")
    public AjaxResult<JSONObject> getTaskById(@PathVariable("id") String id) {
        JSONObject taskVO = taskService.getTaskById(id);
        return AjaxResult.success(taskVO);
    }


    /**
     * 执行任务
     *
     * @param taskPerformDTO 任务参数
     * @return 结果
     */
    @PostMapping("/perform")
    public AjaxResult<?> performTasks(@RequestBody TaskPerformDTO taskPerformDTO) {
        taskService.performTasks(taskPerformDTO);
        return AjaxResult.success();
    }

    /**
     * 计划任务查询应用和表单配置
     *
     * @param systemTaskPlanDTO 查询参数
     * @return 结果
     */
    @PostMapping("/plan/page")
    public AjaxResult<Page<JSONObject>> queryTaskPlanPage(@RequestBody SystemTaskPlanDTO systemTaskPlanDTO) {
        Page<JSONObject> page = taskService.queryTaskPlanPage(systemTaskPlanDTO);
        return AjaxResult.success(page);
    }


    /**
     * 更新任务
     * @param dto 更新参数
     * @return 结果
     */
    @PutMapping("/update")
    public AjaxResult<?> updateBySystemTask(@RequestBody SystemTaskUpdateDTO dto) {
        taskService.updateBySystemTask(dto);
        return AjaxResult.success();
    }
    @Resource
    private ISysUserService userService;

    /**
     * 下载任务日志信息
     *
     * @param response HTTP响应
     * @param downloadTaskDTO 下载参数
     * @throws IOException 写响应流失败时抛出
     */
    // 修改 download 方法中的相关代码段
    @PostMapping("/download")
    public void download(HttpServletResponse response, @RequestBody DownloadTaskDTO downloadTaskDTO) throws IOException {
        // 获取当前请求的语言环境
        Locale locale = LocaleContextHolder.getLocale();

        Map<String, String> userMaps = new HashMap<>();
        List<SysUser> users = PropertyUtils.toBean(userService.selectUser(new SysUsers()), SysUser.class);
        userMaps.putAll(users.stream().collect(Collectors.toMap(SysUser::getUserId, SysUser::getNickName)));

        List<DownloadSystemTaskLogVO> downloadSystemTaskLogVOS = taskService.downloadTaskLog(downloadTaskDTO);
        List<SystemTaskLogExcelVO> vos = PropertyUtils.copy(downloadSystemTaskLogVOS, SystemTaskLogExcelVO.class);

        vos.forEach(vo -> {
            if (userMaps.containsKey(vo.getCreatorId())) {
                vo.setCreatorName(userMaps.get(vo.getCreatorId()));
            }

            // 使用国际化获取任务状态的本地化显示值
            TaskStatusEnum taskStatusEnum = TaskStatusEnum.convert(vo.getTaskStatus());
            String localizedTaskStatus = messageSource.getMessage(
                    taskStatusEnum != null ? taskStatusEnum.getContent() : vo.getTaskStatus(),
                    null,
                    vo.getTaskStatus(),
                    LocaleContextHolder.getLocale()
            );
            vo.setTaskStatus(localizedTaskStatus);

            // 处理任务截图，增加 MinIO 文件不存在的容错处理
            if (CollUtil.isNotEmpty(vo.getTaskPics())) {
                List<InputStream> pics = new ArrayList<>();
                for (UploadDevicePicBO.UploadTaskPic taskPic : vo.getTaskPics()) {
                    try {
                        InputStream stream = ossUtil.getObject(bucketName, taskPic.getFileOriginalName());
                        if (stream != null) {
                            pics.add(stream);
                        }
                    } catch (Exception e) {
                        // 忽略单个图片获取失败（如 NoSuchKey），防止阻断整个导出
                        log.warn("获取任务截图失败，已跳过: {}", taskPic.getFileOriginalName());
                    }
                }

                // 仅当成功获取到图片时才执行合并
                if (!pics.isEmpty()) {
                    vo.setTaskPicIns((
                            mergeImageStreams(pics, InputStreamImageMerger.MergeConfig
                                    .builder().imagesPerRow(pics.size()).maxWidth(111900).maxHeight(1111600)
                                    .backgroundColor(Color.LIGHT_GRAY).spacing(15).padding(20).outputFormat("PNG")
                                    .build())).getImageData());
                }
            }
        });

        // 获取国际化标题
        String sheetName = messageSource.getMessage("excel.sheet.task.log", null, "Task Execution Log", locale);

        // 获取国际化头部
        List<List<String>> localizedHead = getLocalizedHead(SystemTaskLogExcelVO.class, locale, messageSource);

        // 设置响应头
        response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setCharacterEncoding("utf-8");
        String fileName = URLEncoder.encode("TASK-" + System.currentTimeMillis() + ".xlsx", "UTF-8").replaceAll("\\+", "%20");
        response.setHeader("Content-disposition", "attachment;filename*=" + fileName);

        // 导出 Excel
        EasyExcel.write(response.getOutputStream())
                .head(localizedHead)
                .registerWriteHandler(new LongestMatchColumnWidthStyleStrategy())
                .sheet(sheetName)
                .doWrite(vos);
    }


    /**
     * 汇总下载多个任务日志中的 taskDocuments 为单个 CSV 文件。
     * <p>
     * 聚合规则:首份 CSV 的表头作为输出表头,其余 CSV 跳过表头只追加数据行(假定所有 CSV schema 一致)。
     * 单个文档拉取失败(OSS NoSuchKey、网络错误等)仅 warn 跳过,不阻断整次导出。
     * 输出文件带 UTF-8 BOM,确保 Excel 直接打开不乱码。
     *
     * @param response    HTTP 响应
     * @param taskIdsDTO  请求体,见 {@link TaskIdsDTO}
     * @throws IOException 写响应流失败时抛出
     */
    @PostMapping("/downloadTaskDocuments")
    public void downloadTaskDocuments(HttpServletResponse response, @RequestBody TaskIdsDTO taskIdsDTO) throws IOException {
        List<String> taskIds = taskIdsDTO.getTaskIds();
        if (CollUtil.isEmpty(taskIds)) {
            throw new IllegalArgumentException("taskIds 不能为空");
        }

        List<SystemTaskLog> logs = systemTaskLogService.list(new LambdaQueryWrapper<SystemTaskLog>().in(SystemTaskLog::getSystemTaskId, taskIds));

        // 设置响应头
        response.setContentType("text/csv; charset=UTF-8");
        response.setCharacterEncoding("utf-8");
        String fileName = "TASK-DOCS-" + System.currentTimeMillis() + ".csv";
        // RFC 5987:同时给 filename(老浏览器/Postman)和 filename*(UTF-8'')双兜底
        String contentDisposition = "attachment; filename=\"" + fileName + "\"; "
                + "filename*=UTF-8''" + URLEncoder.encode(fileName, "UTF-8").replaceAll("\\+", "%20");
        response.setHeader("Content-Disposition", contentDisposition);

        BufferedWriter writer = new BufferedWriter(
                new OutputStreamWriter(response.getOutputStream(), StandardCharsets.UTF_8));
        try {
            // UTF-8 BOM,Excel 打开不乱码
            writer.write('﻿');

            // 解析与拼接逻辑已下沉到 TaskDocumentCsvReader，与「导出到飞书文档」共用
            taskDocumentCsvReader.writeCsv(writer, logs);
            writer.flush();
        } finally {
            writer.close();
        }
    }

    // 在 SystemTaskController.java 中添加以下方法
    private List<List<String>> getLocalizedHead(Class<?> headClass, Locale locale, MessageSource messageSource) {
        List<List<String>> headList = new ArrayList<>();

        // 定义字段与国际化键的映射关系（确保所有字段都有对应键）
        Map<String, String> fieldKeyMap = new HashMap<>();
        fieldKeyMap.put("creatorName", "excel.header.creator");
        fieldKeyMap.put("title", "excel.header.task.name");
        fieldKeyMap.put("appName", "excel.header.app.name");
        fieldKeyMap.put("taskType", "excel.header.task.type");
        fieldKeyMap.put("cellGroup", "excel.header.group");
        fieldKeyMap.put("createTime", "excel.header.create.time");
        fieldKeyMap.put("deviceIp", "excel.header.device.ip");
        fieldKeyMap.put("deviceAliases", "excel.header.device.alias");
        fieldKeyMap.put("appAccount", "excel.header.account");
        fieldKeyMap.put("nickName", "excel.header.nickname");
        fieldKeyMap.put("startTime", "excel.header.start.time");
        fieldKeyMap.put("endTime", "excel.header.end.time");
        fieldKeyMap.put("taskStatus", "excel.header.task.status");
        fieldKeyMap.put("taskPicIns", "excel.header.task.screenshots");
        fieldKeyMap.put("projectName", "excel.header.project.name");

        // 获取所有字段并按顺序处理
        Field[] fields = headClass.getDeclaredFields();
        for (Field field : fields) {
            field.setAccessible(true);
            String fieldName = field.getName();

            if (fieldKeyMap.containsKey(fieldName)) {
                String key = fieldKeyMap.get(fieldName);
                String localizedHeader = messageSource.getMessage(key, null, fieldName, locale);
                headList.add(Collections.singletonList(localizedHeader));
            }
        }

        return headList;
    }
}

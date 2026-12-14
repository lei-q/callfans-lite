package cn.callfans.admin.social.controller.admin.schedule;

import cn.callfans.framework.cache.RedisUtil;
import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.commons.utils.SecurityUtils;
import cn.callfans.mobile.api.service.notice.INoticeCenterService;
import cn.callfans.mobile.api.service.notice.param.NoticeReportParam;
import org.springframework.beans.factory.ObjectProvider;
import cn.callfans.social.api.config.api.dto.account.ScheduleAccountListDTO;
import cn.callfans.social.api.config.api.dto.sechedule.*;
import cn.callfans.social.api.config.server.listener.excel.model.WorkDesExcelModel;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import cn.callfans.social.api.config.api.repository.SystemTaskScheduleRepository;
import cn.callfans.social.api.config.api.service.task.SystemTaskScheduleAdminService;
import cn.callfans.social.api.config.api.vo.schedule.ScheduleAccountVo;
import cn.callfans.social.api.config.api.vo.schedule.ScheduleBatchUpdateTimeVO;
import cn.callfans.social.api.config.api.vo.schedule.ScheduleBoardLoadVO;
import cn.callfans.social.api.config.api.vo.schedule.ScheduleIntervalRangeVO;
import cn.callfans.social.api.config.api.entities.Account;
import com.alibaba.excel.EasyExcel;
import com.alibaba.excel.ExcelWriter;
import com.alibaba.excel.write.metadata.WriteSheet;
import com.alibaba.excel.write.style.column.LongestMatchColumnWidthStyleStrategy;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.simpleframework.xml.core.Validate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSource;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;


/**
 * 系统计划日程 前端控制器
 *
 * @創建人： Harman/Kardon
 * @創建時間：2024年12月02日 16:06
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@RestController
@RequestMapping("/social/system-schedule")
public class SystemScheduleController {

    private static final Logger logger = LoggerFactory.getLogger(SystemScheduleController.class);
    @Resource
    private SystemTaskScheduleRepository scheduleRepository;
    @Resource
    private SystemTaskScheduleAdminService systemTaskScheduleService;

    @Resource
    private ObjectProvider<INoticeCenterService> noticeCenterServiceProvider;
    @Resource
    private RedisUtil redisUtil;
    @Resource
    private AccountRepository accountRepository;
    public static String redisTaskKey = "plan:schedule:task:";

    @Resource
    private MessageSource messageSource;
    /**
     * 新增缓存任务
     *
     * @param jsonNode 任务信息
     * @return 任务编号
     */
    @PostMapping("/cache/task")
    public AjaxResult<String> cacheTask(@RequestBody ObjectNode jsonNode) {
        String uuid = UUID.randomUUID().toString();
        jsonNode.put("taskId", uuid);
        jsonNode.put("@class", Object.class.getName());
        redisUtil.set(redisTaskKey + uuid, jsonNode);
        return AjaxResult.success(uuid);
    }

    /**
     * 获取账号下日程信息
     *
     * @param dto 账号查询条件
     * @return 日程信息列表
     */
    @PostMapping("/acc/schedule")
    public AjaxResult<List<ScheduleAccountVo>> acc(@Validate @RequestBody ScheduleAccountListDTO dto) {
        logger.info("开始查询账号下日程信息列表： {}", dto.getAccountIds());
        List<ScheduleAccountVo> scheduleAccounts = scheduleRepository.getScheduleAccounts(dto);
        logger.info("查询账号下日程信息列表： {} 结束", dto.getAccountIds());
        return AjaxResult.success(scheduleAccounts);
    }

    /**
     * 更新日程信息
     *
     * @param schedules 更新参数
     * @return 结果
     */
    @PostMapping("/update")
    public AjaxResult<String> update(@Valid @RequestBody ScheduleUpdDTO schedules) {
        List<Account> accounts = accountRepository.listAccounts(schedules.getAccIds());
        // 兜底默认 0：前端漏传 delayTimeRange 时，PropertyUtils.copy 不会把 null 写入实体，
        // 让后续 cron 重建路径拿到 0 = 不延后，避免 NPE。
        if (schedules.getTaskSchedule() != null && schedules.getTaskSchedule().get("delayTimeRange") == null) {
            schedules.getTaskSchedule().put("delayTimeRange", 0);
        }
        scheduleRepository.updateScheduleAccounts(schedules, accounts);
        return AjaxResult.success();
    }

    /**
     * 批量修改日程的任务参数
     * <p>
     * <b>只改任务参数与延后时间，不改执行时间</b>：只更新 {@code taskData}（按应用功能表单重建）、
     * {@code title}/{@code scheduleName} 与执行延后时间 {@code delayTimeRange}；执行时间、截止时间、
     * 重复类型、持续时间等调度字段即使传了也会被忽略。延后时间确实变更时，服务端会按新范围
     * 重算下一次触发时间并同步 job 平台的 cron，保证 job 平台与库里一致。
     * <p>
     * 前置条件：所选日程的任务类型必须一致，否则抛业务异常、整批不执行。任务类型口径：
     * programId 相同即视为同一类型；programId 为空/0 时退化为 taskType 比较，
     * 并要求 taskCategory 一致（普通任务 / 设备重启任务不能混选）。
     *
     * @param dto 日程 ID 列表 + 任务参数
     * @return 结果
     */
    @PostMapping("/batch/update")
    public AjaxResult<String> batchUpdate(@Valid @RequestBody ScheduleBatchUpdDTO dto) {
        logger.info("批量修改日程开始, count={}", dto.getScheduleIds() == null ? 0 : dto.getScheduleIds().size());
        systemTaskScheduleService.batchUpdateSchedules(dto);
        return AjaxResult.success();
    }

    /**
     * 删除日程信息
     *
     * @param delDTO 日程编号信息（支持批量）
     * @return 结果
     */
    @DeleteMapping("/del")
    public AjaxResult delete(@RequestBody ScheduleDelDTO delDTO) {
        scheduleRepository.deleteBatchTaskSchedule(delDTO.getScheduleIds());
        return AjaxResult.success();
    }

    /**
     * 批量保存日程信息
     *
     * @param schedules 日程信息
     * @return 结果
     */
    @PostMapping("/saveBatch")
    public AjaxResult<String> saveBatch(@Valid @RequestBody ScheduleSaveBatchDTO schedules) {
        systemTaskScheduleService.saveBatchSchedule(schedules);
        return AjaxResult.success();
    }

    /**
     * 下载内容模板
     *
     * @param response HTTP 响应
     * @param locale 当前语言环境
     * @throws IOException 异常
     */
    @GetMapping("/download/temp/csv")
    public void downloadTemp(HttpServletResponse response, Locale locale) throws IOException {
        // 获取国际化消息
        String fileName = messageSource.getMessage("download.template.name", null, locale);
        String contentText = messageSource.getMessage("work.des.content", null, locale);
        String tagText = messageSource.getMessage("work.des.tag", null, locale);
        String sheetName = messageSource.getMessage("work.sheet.name", null, locale);

        // 设置响应头
        response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setCharacterEncoding("utf-8");
        String encodedFileName = URLEncoder.encode(fileName, "UTF-8").replaceAll("\\+", "%20");
        response.setHeader("Content-disposition", "attachment;filename=" + encodedFileName + ".csv");

        // 创建ExcelWriter并设置列宽自适应策略
        ExcelWriter excelWriter = EasyExcel.write(response.getOutputStream(), WorkDesExcelModel.class)
                .registerWriteHandler(new LongestMatchColumnWidthStyleStrategy())
                .build();

        ArrayList<WorkDesExcelModel> workDesExcelModels = new ArrayList<>();
        workDesExcelModels.add(new WorkDesExcelModel(contentText, tagText));
        WriteSheet writeSheet = EasyExcel.writerSheet(sheetName).build();
        excelWriter.write(workDesExcelModels, writeSheet);
        excelWriter.finish();
    }
    /**
     * 获取账号下冲突日程信息
     *
     * @param scheduleCacheDTO 账号列表
     * @return 冲突日程列表
     */
    @PostMapping("/conflict")
    public AjaxResult<List<ScheduleAccountVo>> getAccountConflictSchedules(@RequestBody ScheduleCacheQueryDTO scheduleCacheDTO) {
        logger.info("开始获取账号：【{}】下冲突列表", scheduleCacheDTO.getAccountIds());
        return AjaxResult.success(scheduleRepository.getConflictSchedulesByAccId(scheduleCacheDTO.getAccountIds()));
    }

    /**
     * 删除账号下冲突日程信息
     *
     * @param dto 删除参数
     * @return 结果
     */
    @DeleteMapping("/conflict")
    public AjaxResult delAccountConflictSchedules(@RequestBody DelScheduleConflictDTO dto) {
        scheduleRepository.delConflictSchedulesByAccId(dto);
        return AjaxResult.success();
    }

    /**
     * 批量操作日程
     * <p>
     * 间隔时间由调用方传入 {@code interval}（分钟），服务端直接使用、不再随机取值；
     * 不传则沿用历史行为（1-20 分钟随机）。
     * 可用区间可先调 {@code POST /social/system-schedule/batch/interval-range} 获取。
     *
     * @param dto 日程信息
     * @return 结果
     */
    @PostMapping("/batch/operate")
    public AjaxResult<String> batchOperateSchedules(@Validated @RequestBody ScheduleBatchOperateDTO dto) {
        systemTaskScheduleService.batchOperateSchedules(dto);
        reportBatchDispatch(dto);
        return AjaxResult.success();
    }

    private void reportBatchDispatch(ScheduleBatchOperateDTO dto) {
        try {
            int count = dto.getScheduleParams() != null && !dto.getScheduleParams().isEmpty()
                    ? dto.getScheduleParams().size()
                    : (dto.getAccountIds() == null ? 0 : dto.getAccountIds().size());
            Long loginUserId = SecurityUtils.getUserId();
            String userId = loginUserId == null ? "1" : String.valueOf(loginUserId);
            NoticeReportParam param = new NoticeReportParam();
            String batchId = UUID.randomUUID().toString();
            param.setEventId("n6-batch-dispatch-" + batchId);
            param.setNoticeType("N6");
            param.setPhase("open");
            param.setStage(2);
            param.setLevel("NEUTRAL");
            param.setTitle("批量下发任务完成");
            param.setImpactText("本次下发 " + count + " 个任务");
            param.setActionText("查看任务");
            param.setBizType("batch");
            param.setBizId(batchId);
            param.setAggregationKey("N6:batch:BATCH_DISPATCH:" + batchId);
            param.setReasonCode("BATCH_FINISHED");
            param.setBizLink("/Task");
            param.setBadge(false);
            param.setTargetUserIds(List.of(userId));
            noticeCenterServiceProvider.getObject().report(param);
        } catch (Exception e) {
            logger.warn("N6 批量下发完成通知失败", e);
        }
    }

    /**
     * 计算日程的间隔上下限。
     * <p>
     * 按与批量保存日程一致的校验口径计算：最小间隔固定 5 分钟，
     * 最大间隔 = 窗口总分钟数 / 执行次数（向下取整）。
     *
     * @param dto 窗口起止时间 + 执行次数
     * @return 间隔上下限（分钟）
     */
    @PostMapping("/batch/interval-range")
    public AjaxResult<ScheduleIntervalRangeVO> calcIntervalRange(@Validated @RequestBody ScheduleIntervalRangeDTO dto) {
        return AjaxResult.success(systemTaskScheduleService.calcIntervalRange(dto));
    }

    /**
     * 批量修改日程执行时间（REQ-2609-113）。
     * <p>
     * 支持日程视图多选任务块后：
     * <ul>
     *   <li>SHIFT 平移（拖拽）：传 deltaMinutes，保持任务块相对间隔整体移动；</li>
     *   <li>SET 设定（统一改点）：传 targetExecutionTime。</li>
     * </ul>
     * 采用部分成功策略，失败明细逐条返回（不存在/执行中/时间已过/冲突/调度器失败）。
     *
     * @param dto 批量改时间请求
     * @return 成功/失败明细
     */
    @PostMapping("/batch/update-time")
    public AjaxResult<ScheduleBatchUpdateTimeVO> batchUpdateTime(@Validated @RequestBody ScheduleBatchUpdateTimeDTO dto) {
        logger.info("批量修改日程执行时间开始, mode={}, count={}", dto.getMode(),
                dto.getScheduleIds() == null ? 0 : dto.getScheduleIds().size());
        ScheduleBatchUpdateTimeVO result = systemTaskScheduleService.batchUpdateExecutionTime(dto);
        logger.info("批量修改日程执行时间结束, total={}, success={}, fail={}",
                result.getTotal(), result.getSuccessCount(), result.getFailures().size());
        return AjaxResult.success(result);
    }

    /**
     * 日程进入暂存区
     *
     * @param scheduleCacheDTO 暂存参数
     * @return 结果
     */
    @PostMapping("/cache-schedule")
    public AjaxResult<String> cacheSchedule(@RequestBody ScheduleCacheDTO scheduleCacheDTO) {
        scheduleRepository.cacheSchedule(scheduleCacheDTO.getScheduleIds());
        return AjaxResult.success();
    }

    /**
     * 查询暂存区
     *
     * @param scheduleCacheDTO 查询参数
     * @return 暂存区日程列表
     */
    @PostMapping("/cache-hold-schedule")
    public AjaxResult<List<ScheduleAccountVo>> getCacheSchedule(@RequestBody ScheduleCacheQueryDTO scheduleCacheDTO) {
        return AjaxResult.success(scheduleRepository.getCacheSchedule(scheduleCacheDTO));
    }

    /**
     * 脱离循环日程的某一期：该期由脱离生成的单次日程执行，源循环日程不再执行该期。
     *
     * @param dto 脱离参数
     * @return 脱离生成的单次日程ID
     */
    @PostMapping("/detach")
    public AjaxResult<String> detach(@Validated @RequestBody ScheduleDetachDTO dto) {
        logger.info("脱离循环日程开始, scheduleId={}, occurrenceTime={}", dto.getScheduleId(), dto.getOccurrenceTime());
        Long detachedId = systemTaskScheduleService.detachSchedule(dto);
        return AjaxResult.success(String.valueOf(detachedId));
    }

    /**
     * 取消脱离：删除脱离生成的单次日程，源循环日程恢复执行该期。
     *
     * @param dto 取消参数
     * @return 结果
     */
    @PostMapping("/detach/cancel")
    public AjaxResult<String> cancelDetach(@Validated @RequestBody ScheduleDetachCancelDTO dto) {
        logger.info("取消日程脱离开始, detachedScheduleId={}", dto.getDetachedScheduleId());
        systemTaskScheduleService.cancelDetachSchedule(dto);
        return AjaxResult.success();
    }

    /**
     * 统计日程看板涉及的芯片板卡在给定时间段内的日程任务数。
     * <p>
     * 统计维度是整块板卡（优先 armId，缺失时用 nodeIp）：该板卡上全部设备/账号在窗口内实际发生的
     * 每一次执行（循环日程按窗口展开、持续任务按覆盖到的格子占用），前端按 {@code slots[].level}
     * 给看板格子上色，{@code slots[].taskCount >= limit} 时禁止新建。
     *
     * @param dto 账号集合 + 统计起止时间 + 时间格粒度
     * @return 每块板卡的任务条数、峰值、时间格明细与超限标记
     */
    @PostMapping("/board-load")
    public AjaxResult<List<ScheduleBoardLoadVO>> boardLoad(@Validated @RequestBody ScheduleBoardLoadDTO dto) {
        return AjaxResult.success(systemTaskScheduleService.getBoardTaskLoad(dto));
    }

    /**
     * 删除暂存区日程
     *
     * @param scheduleCacheDTO 删除参数
     * @return 结果
     */
    @DeleteMapping("/del-cache-schedule")
    public AjaxResult delCacheSchedule(@RequestBody ScheduleCDelCacheDTO scheduleCacheDTO) {
        scheduleRepository.delCacheSchedule(scheduleCacheDTO);
        return AjaxResult.success();
    }
}

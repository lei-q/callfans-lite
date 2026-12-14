package cn.callfans.social.api.config.server.job;

import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.mobile.server.impl.notice.mapper.NoticeCapacityMapper;
import cn.callfans.mobile.api.service.notice.INoticeCenterService;
import cn.callfans.mobile.api.service.notice.param.NoticeReportParam;
import cn.callfans.social.api.config.api.entities.Account;
import cn.callfans.social.api.config.api.entities.MaterialLibrary;
import cn.callfans.social.api.config.api.entities.SystemTask;
import cn.callfans.social.api.config.api.entities.SystemTaskSchedule;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import cn.callfans.social.api.config.api.repository.MaterialLibraryRepository;
import cn.callfans.social.api.config.api.repository.SystemTaskRepository;
import cn.callfans.social.api.config.api.repository.SystemTaskScheduleRepository;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * N4 任务未执行：计划到点后 15 分钟仍没有执行记录。
 *
 * <p>每 15 分钟扫描一次，覆盖两种场景：</p>
 * <ul>
 *   <li>NO_RESOURCE：计划过点 15 分钟无执行记录</li>
 *   <li>QUEUE_TIMEOUT：任务已创建但排队/执行中超 60 分钟未完成</li>
 * </ul>
 * <p>eventId 包含日期，同一计划同一天只上报一次（24h 冷却）。</p>
 */
@Slf4j
@Component
public class NoticeN4ScanJob {

    private static final List<String> N4_REASONS = List.of(
            "NO_RESOURCE", "ACCOUNT_DELETED", "ACCOUNT_NO_DEVICE",
            "DEVICE_LOCKED", "MATERIAL_DELETED", "CONCURRENCY_FULL",
            "QUEUE_TIMEOUT");

    @Resource
    private SystemTaskScheduleRepository scheduleRepository;

    @Resource
    private SystemTaskRepository taskRepository;

    @Resource
    private INoticeCenterService noticeCenterService;

    @Resource
    private AccountRepository accountRepository;

    @Resource
    private IMobileDeviceService mobileDeviceService;

    @Resource
    private MaterialLibraryRepository materialLibraryRepository;

    @Resource
    private NoticeCapacityMapper capacityMapper;

    @org.springframework.beans.factory.annotation.Value("${notice.n4-scan-limit:200}")
    private int scanLimit;

    @Scheduled(cron = "${notice.n4-scan-cron:0 */15 * * * ?}")
    public void scanPlanNotExecuted() {
        LocalDateTime now = LocalDateTime.now();
        log.info("N4 扫描开始, now={}", now);
        long lastId = 0;
        while (true) {
            List<SystemTaskSchedule> schedules = scheduleRepository.list(
                    new LambdaQueryWrapper<SystemTaskSchedule>()
                            .eq(SystemTaskSchedule::getIsActive, 0)
                            .and(w -> w
                                    .le(SystemTaskSchedule::getLastTriggerTime, now.minusMinutes(15))
                                    .ge(SystemTaskSchedule::getLastTriggerTime, now.minusDays(1))
                                    .or(x -> x.isNull(SystemTaskSchedule::getLastTriggerTime)
                                            .isNotNull(SystemTaskSchedule::getNextTime)
                                            .le(SystemTaskSchedule::getNextTime, now.minusMinutes(15))
                                            .ge(SystemTaskSchedule::getNextTime, now.minusDays(1))))
                            .gt(SystemTaskSchedule::getId, lastId)
                            .orderByAsc(SystemTaskSchedule::getId)
                            .last("LIMIT " + scanLimit));
            if (schedules.isEmpty()) break;
            log.info("N4 扫描批次, size={}, firstId={}, lastId={}",
                    schedules.size(), schedules.get(0).getId(),
                    schedules.get(schedules.size() - 1).getId());
            fillNotices(schedules, now);
            lastId = schedules.get(schedules.size() - 1).getId();
        }
    }

    private void fillNotices(List<SystemTaskSchedule> schedules, LocalDateTime now) {
        for (SystemTaskSchedule schedule : schedules) {
            try {
                LocalDateTime triggerTime = schedule.getLastTriggerTime() != null
                    ? schedule.getLastTriggerTime() : schedule.getNextTime();
            List<SystemTask> tasks = taskRepository.getService().list(new LambdaQueryWrapper<SystemTask>()
                        .eq(SystemTask::getScheduleId, schedule.getId())
                        .ge(SystemTask::getCreateTime, triggerTime));
                if (tasks.isEmpty()) {
                    reportNoExecution(schedule);
                    continue;
                }
                // 任务存在但还在排队/执行中超过 60 分钟 → QUEUE_TIMEOUT
                boolean allDone = tasks.stream().allMatch(t ->
                        TaskStatusEnum.SUCCESS.equals(t.getTaskStatus())
                                || TaskStatusEnum.FAIL.equals(t.getTaskStatus())
                                || TaskStatusEnum.CANCEL.equals(t.getTaskStatus())
                                || TaskStatusEnum.TIMEOUT.equals(t.getTaskStatus()));
                if (allDone) {
                    resolveStale(schedule);
                } else {
                    // 文档口径：已入队但 60 分钟仍未开始执行；执行中不算“未开始”
                    boolean queueTooLong = tasks.stream().anyMatch(t ->
                            t.getCreateTime() != null && t.getCreateTime().isBefore(now.minusMinutes(60))
                                    && (TaskStatusEnum.IN_QUEUE.equals(t.getTaskStatus())
                                    || TaskStatusEnum.BE_EXECUTED.equals(t.getTaskStatus())));
                    if (queueTooLong) {
                        reportQueueTimeout(schedule);
                    }
                }
            } catch (Exception e) {
                log.warn("N4 计划未执行扫描失败, scheduleId={}", schedule.getId(), e);
            }
        }
    }

    private void resolveStale(SystemTaskSchedule schedule) {
        try {
            String bizId = String.valueOf(schedule.getPlanId() == null ? schedule.getId() : schedule.getPlanId());
            for (String reason : N4_REASONS) {
                NoticeReportParam param = new NoticeReportParam();
                param.setEventId("n4-resolve-" + schedule.getId() + "-" + reason + "-" + LocalDate.now());
                param.setNoticeType("N4");
                param.setPhase("resolve");
                param.setAggregationKey("N4:plan:" + bizId + ":" + reason);
                param.setBizId(bizId);
                noticeCenterService.report(param);
            }
        } catch (Exception e) {
            log.warn("N4 resolveStale 失败, scheduleId={}", schedule.getId(), e);
        }
    }

    private void reportNoExecution(SystemTaskSchedule schedule) {
        String reason = "NO_RESOURCE";
        String title = "计划到点未执行";
        LocalDateTime actualTime = schedule.getLastTriggerTime() != null
                ? schedule.getLastTriggerTime() : schedule.getExecutionTime();
        String impact = "计划：" + scheduleName(schedule) + "，预计执行时间：" + actualTime;
        try {
            Account account = schedule.getAccountId() == null ? null
                    : accountRepository.getById(schedule.getAccountId());
            if (account == null) {
                reason = "ACCOUNT_DELETED";
                title = "计划关联账号已删除，任务未执行";
                impact = "计划：" + scheduleName(schedule) + "，原账号已不存在";
            } else if (StringUtils.isBlank(account.getDeviceId()) || "-".equals(account.getDeviceId())) {
                reason = "ACCOUNT_NO_DEVICE";
                title = "计划账号未绑定设备，任务未执行";
                impact = "计划：" + scheduleName(schedule) + "，账号 " + account.getAppAccount() + " 未绑定设备";
            } else {
                Long deviceId = null;
                try {
                    deviceId = Long.valueOf(account.getDeviceId().trim());
                } catch (NumberFormatException e) {
                    reason = "ACCOUNT_NO_DEVICE";
                    title = "计划账号绑定设备无效，任务未执行";
                    impact = "计划：" + scheduleName(schedule) + "，账号绑定的设备编号无效";
                }
                if (deviceId != null) {
                    MobileDevice device = mobileDeviceService.getById(deviceId);
                    if (device == null || Boolean.TRUE.equals(device.getIsLock())) {
                        reason = "DEVICE_LOCKED";
                        title = "计划关联设备不可用，任务未执行";
                        impact = "计划：" + scheduleName(schedule) + "，设备已回收或锁定";
                    } else if (isMaterialDeleted(schedule)) {
                        reason = "MATERIAL_DELETED";
                        title = "计划引用的素材已删除，任务未执行";
                        impact = "计划：" + scheduleName(schedule) + "，素材文件已不存在";
                    } else if (isConcurrencyFull(device)) {
                        reason = "CONCURRENCY_FULL";
                        title = "设备并发已满，任务未执行";
                        impact = "计划：" + scheduleName(schedule) + "，目标芯片同时开机数已达上限";
                    }
                }
            }
        } catch (Exception e) {
            log.warn("N4 未执行原因判定失败, scheduleId={}", schedule.getId(), e);
        }
        doReport(schedule, reason, title, impact);
    }

    private void resolveOtherNoExecutionReasons(SystemTaskSchedule schedule, String currentReason) {
        String bizId = String.valueOf(schedule.getPlanId() == null ? schedule.getId() : schedule.getPlanId());
        for (String reason : N4_REASONS) {
            if (reason.equals(currentReason)) continue;
            try {
                NoticeReportParam param = new NoticeReportParam();
                param.setEventId("n4-reason-switch-" + schedule.getId() + "-" + reason + "-" + LocalDate.now());
                param.setNoticeType("N4");
                param.setPhase("resolve");
                param.setAggregationKey("N4:plan:" + bizId + ":" + reason);
                param.setBizId(bizId);
                noticeCenterService.report(param);
            } catch (Exception e) {
                log.warn("N4 旧原因 resolve 失败, scheduleId={}, reason={}", schedule.getId(), reason, e);
            }
        }
    }

    private boolean isMaterialDeleted(SystemTaskSchedule schedule) {
        String fileUrl = schedule.getFileUrl();
        if (StringUtils.isBlank(fileUrl)) return false;
        return materialLibraryRepository.getService().count(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<MaterialLibrary>()
                        .eq(MaterialLibrary::getFileUrl, fileUrl)
                        .eq(MaterialLibrary::getDeleted, false)) == 0;
    }

    private boolean isConcurrencyFull(MobileDevice device) {
        if (device.getArmId() == null || device.getNodeId() == null) return false;
        List<Map<String, Object>> warnings = capacityMapper.selectCapacityWarnings();
        for (Map<String, Object> row : warnings) {
            Object arm = row.get("armId");
            Object node = row.get("nodeId");
            Object online = row.get("online");
            if (arm != null && node != null
                    && String.valueOf(device.getArmId()).equals(String.valueOf(arm))
                    && String.valueOf(device.getNodeId()).equals(String.valueOf(node))
                    && online instanceof Number
                    && ((Number) online).intValue() >= 5) {
                return true;
            }
        }
        return false;
    }

    private void reportQueueTimeout(SystemTaskSchedule schedule) {
        doReport(schedule, "QUEUE_TIMEOUT", "任务排队超时",
                "计划：" + scheduleName(schedule) + "，任务已创建超 60 分钟仍未完成");
    }

    private void doReport(SystemTaskSchedule schedule, String reason, String title, String impact) {
        String bizId = String.valueOf(schedule.getPlanId() == null ? schedule.getId() : schedule.getPlanId());
        // 原因切换：先关闭同计划其它 reason 的旧卡，避免旧原因一直挂着
        resolveOtherNoExecutionReasons(schedule, reason);
        NoticeReportParam param = new NoticeReportParam();
        param.setEventId("n4-" + schedule.getId() + "-" + reason + "-" + LocalDate.now());
        param.setNoticeType("N4");
        param.setPhase("open");
        param.setStage(3);
        param.setLevel("AMBER");
        param.setTitle(title);
        param.setImpactText(impact);
        param.setActionText(actionText(reason));
        param.setBizType("plan");
        param.setBizId(bizId);
        param.setAggregationKey("N4:plan:" + bizId + ":" + reason);
        param.setReasonCode(reason);
        param.setBizLink("/Planned/list");
        param.setBadge(true);
        if (StringUtils.isNotBlank(schedule.getCreatorId())) {
            param.setTargetUserIds(List.of(schedule.getCreatorId()));
        }
        Map<String, Object> filter = new HashMap<>();
        filter.put("planId", String.valueOf(schedule.getPlanId() == null ? schedule.getId() : schedule.getPlanId()));
        filter.put("scheduleId", String.valueOf(schedule.getId()));
        filter.put("reason", reason);
        param.setFilterPayload(filter);
        noticeCenterService.report(param);
    }

    private String actionText(String reason) {
        return switch (reason) {
            case "ACCOUNT_DELETED" -> "去更新计划账号";
            case "ACCOUNT_NO_DEVICE" -> "去绑定设备";
            case "DEVICE_LOCKED" -> "去换绑设备";
            case "MATERIAL_DELETED" -> "去替换素材";
            case "CONCURRENCY_FULL" -> "去调整并发";
            case "QUEUE_TIMEOUT" -> "去查看队列";
            default -> "查看计划";
        };
    }

    private String scheduleName(SystemTaskSchedule s) {
        return StringUtils.defaultIfBlank(s.getScheduleName(),
                StringUtils.defaultIfBlank(s.getTitle(), String.valueOf(s.getId())));
    }
}
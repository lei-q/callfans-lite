package cn.callfans.social.api.config.server.job;

import cn.callfans.mobile.api.entities.InstallRecord;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.entities.NoticeCenterDO;
import cn.callfans.mobile.api.service.app.IAppInstallRecordService;
import cn.callfans.mobile.api.service.notice.INoticeCenterService;
import cn.callfans.mobile.api.service.notice.param.NoticeReportParam;
import cn.callfans.mobile.server.impl.device.mapper.MobileDeviceMapper;
import cn.callfans.mobile.server.impl.notice.mapper.NoticeCapacityMapper;
import cn.callfans.mobile.server.impl.notice.mapper.NoticeCenterMapper;
import cn.callfans.social.api.config.api.entities.Account;
import cn.callfans.social.api.config.api.entities.MaterialLibrary;
import cn.callfans.social.api.config.api.entities.SystemPlan;
import cn.callfans.social.api.config.api.entities.SystemPlanRel;
import cn.callfans.social.api.config.api.entities.SystemTaskSchedule;
import cn.callfans.social.api.config.api.enums.PlanAccountState;
import cn.callfans.social.api.config.api.enums.PlanState;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import cn.callfans.social.api.config.api.repository.MaterialLibraryRepository;
import cn.callfans.social.api.config.api.repository.SystemPlanRelRepository;
import cn.callfans.social.api.config.api.repository.SystemPlanRepository;
import cn.callfans.social.api.config.api.repository.SystemTaskScheduleRepository;
import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * N9 配置待完善：已发布但最近 7 天没有启用账号/设备目标的计划。
 *
 * <p>这是 N9 的第一条检查；应用/脚本参数校验后续接入计划保存链路。</p>
 */
@Slf4j
@Component
public class NoticeN9ScanJob {

    @Resource
    private SystemPlanRepository planRepository;

    @Resource
    private SystemPlanRelRepository planRelRepository;

    @Resource
    private AccountRepository accountRepository;

    @Resource
    private MobileDeviceMapper mobileDeviceMapper;

    @Resource
    private IAppInstallRecordService appInstallRecordService;

    @Resource
    private INoticeCenterService noticeCenterService;

    @Resource
    private SystemTaskScheduleRepository scheduleRepository;

    @Resource
    private MaterialLibraryRepository materialLibraryRepository;

    @Resource
    private NoticeCapacityMapper capacityMapper;

    @Resource
    private NoticeCenterMapper noticeCenterMapper;

    @Scheduled(cron = "${notice.n9-scan-cron:0 */5 * * * ?}")
    public void scanIncompletePlan() {
        List<SystemPlan> plans = planRepository.list(new LambdaQueryWrapper<SystemPlan>()
                .eq(SystemPlan::getPlanState, PlanState.PUBLISH)
                .ge(SystemPlan::getUpdateTime, LocalDateTime.now().minusDays(7))
                .last("LIMIT 100"));
        for (SystemPlan plan : plans) {
            try {
                List<SystemPlanRel> enabledRels = planRelRepository.getService().list(
                        new LambdaQueryWrapper<SystemPlanRel>()
                                .eq(SystemPlanRel::getPlanId, plan.getId())
                                .eq(SystemPlanRel::getState, PlanAccountState.ENABLE));
                if (StringUtils.isBlank(plan.getCreatorId())) continue;
                if (enabledRels.isEmpty()) {
                    report(plan);
                    continue;
                }
                // 第二条检查：启用账号没有绑定设备
                for (SystemPlanRel rel : enabledRels) {
                    checkAccountDevice(plan, rel);
                }
                checkScheduleMaterial(plan);
            } catch (Exception e) {
                log.warn("N9 计划配置扫描失败, planId={}", plan.getId(), e);
            }
        }
        resolveActiveNotices();
    }

    /** 已上报的问题每轮直接复核，不受新问题扫描范围限制。 */
    private void resolveActiveNotices() {
        List<NoticeCenterDO> active = noticeCenterMapper.selectList(
                new LambdaQueryWrapper<NoticeCenterDO>()
                        .eq(NoticeCenterDO::getNoticeType, "N9")
                        .eq(NoticeCenterDO::getStatus, "ACTIVE")
                        .isNull(NoticeCenterDO::getMergedIntoId));
        for (NoticeCenterDO notice : active) {
            try {
                for (String bizId : noticeObjectIds(notice)) {
                    try {
                        try {
                            if (!isResolved(notice, Long.valueOf(bizId))) continue;
                        } catch (NumberFormatException invalidId) {
                            // 非数字对象 ID 一定不存在，按僵尸卡关闭
                        }
                        NoticeReportParam param = new NoticeReportParam();
                        param.setNoticeType("N9");
                        param.setPhase("resolve");
                        param.setAggregationKey(notice.getAggregationKey());
                        param.setReasonCode(notice.getReasonCode());
                        param.setBizId(bizId);
                        noticeCenterService.reconcile(param);
                    } catch (Exception e) {
                        log.warn("N9 配置问题复核失败, noticeId={}, bizId={}", notice.getId(), bizId, e);
                    }
                }
            } catch (Exception e) {
                log.warn("N9 通知对象读取失败, noticeId={}", notice.getId(), e);
            }
        }
    }

    private List<String> noticeObjectIds(NoticeCenterDO notice) {
        String key = notice.getAggregationKey();
        if (StringUtils.startsWith(key, "N9:")) {
            String[] parts = key.split(":");
            if (parts.length >= 3) return List.of(parts[2]);
        }
        return JSON.parseArray(StringUtils.defaultIfBlank(notice.getBizIds(), "[]"), String.class);
    }

    private boolean isResolved(NoticeCenterDO notice, Long id) {
        String reason = StringUtils.defaultString(notice.getReasonCode());
        return switch (StringUtils.defaultString(notice.getBizType())) {
            case "plan" -> !isPublished(id) || "CONFIG_INCOMPLETE".equals(reason)
                    && planRelRepository.getService().count(new LambdaQueryWrapper<SystemPlanRel>()
                            .eq(SystemPlanRel::getPlanId, id)
                            .eq(SystemPlanRel::getState, PlanAccountState.ENABLE)) > 0;
            case "schedule" -> {
                SystemTaskSchedule schedule = scheduleRepository.getById(id);
                yield schedule == null || !isPublished(schedule.getPlanId())
                        || "MATERIAL_DELETED".equals(reason) && !materialMissing(schedule.getFileUrl());
            }
            case "account" -> accountIssueResolved(accountRepository.getById(id), reason);
            default -> false;
        };
    }

    private boolean isPublished(Long id) {
        SystemPlan plan = planRepository.getById(id);
        return plan != null && plan.getPlanState() == PlanState.PUBLISH;
    }

    private boolean accountIssueResolved(Account account, String reason) {
        if (account == null) return true;
        if ("ACCOUNT_NO_DEVICE".equals(reason)) return hasDevice(account);
        if ("ACCOUNT_NO_PROXY".equals(reason)) return StringUtils.isNotBlank(account.getProxyIp());
        if ("ACCOUNT_NO_APP".equals(reason)) return account.getAppId() != null;
        if (!hasDevice(account)) {
            return switch (reason) {
                case "ACCOUNT_DEVICE_LOCKED", "ACCOUNT_CONCURRENCY_FULL", "ACCOUNT_APP_NOT_INSTALLED" -> true;
                default -> false;
            };
        }
        MobileDevice device = mobileDeviceMapper.selectById(Long.valueOf(account.getDeviceId()));
        if (device == null || Boolean.TRUE.equals(device.getIsLock())) return false;
        return switch (reason) {
            case "ACCOUNT_DEVICE_LOCKED" -> true;
            case "ACCOUNT_CONCURRENCY_FULL" -> !concurrencyFull(device);
            case "ACCOUNT_APP_NOT_INSTALLED" -> account.getAppId() != null && appInstalled(account, device);
            default -> false;
        };
    }

    private boolean hasDevice(Account account) {
        return StringUtils.isNotBlank(account.getDeviceId()) && !"-".equals(account.getDeviceId());
    }

    private void checkAccountDevice(SystemPlan plan, SystemPlanRel rel) {
        try {
            if (StringUtils.isBlank(rel.getTargetValue())) return;
            Account account = accountRepository.getById(Long.valueOf(rel.getTargetValue()));
            if (account == null) return;
            if (!hasDevice(account)) {
                reportAccountIssue(plan, account, "NO_DEVICE", "计划账号未绑定设备",
                        "账号 " + account.getAppAccount() + " 未绑定设备", "去绑定设备");
                return;
            }
            if (StringUtils.isBlank(account.getProxyIp())) {
                reportAccountIssue(plan, account, "NO_PROXY", "计划账号未配置代理",
                        "账号 " + account.getAppAccount() + " 已绑定设备但未配置代理", "去配置代理");
            }
            try {
                MobileDevice device = mobileDeviceMapper.selectById(Long.valueOf(account.getDeviceId()));
                if (device == null || Boolean.TRUE.equals(device.getIsLock())) {
                    reportAccountIssue(plan, account, "DEVICE_LOCKED", "计划关联设备已锁定或回收",
                            "账号 " + account.getAppAccount() + " 绑定的设备不可用", "去换绑设备");
                } else {
                    checkConcurrency(plan, account, device);
                    checkAppInstalled(plan, account, device);
                }
            } catch (Exception ignored) {
                // 设备 id 非数字等情况跳过
            }
            if (account.getAppId() == null) {
                reportAccountIssue(plan, account, "NO_APP", "计划账号未配置应用",
                        "账号 " + account.getAppAccount() + " 未关联应用", "去完善账号");
            }
        } catch (Exception e) {
            log.warn("N9 账号设备检查失败, planId={}, target={}", plan.getId(), rel.getTargetValue(), e);
        }
    }

    private void checkConcurrency(SystemPlan plan, Account account, MobileDevice device) {
        try {
            if (concurrencyFull(device)) {
                reportAccountIssue(plan, account, "CONCURRENCY_FULL", "设备并发已满",
                        "账号 " + account.getAppAccount() + " 所在芯片同时开机数已达上限", "去调整并发");
            }
        } catch (Exception e) {
            log.warn("N9 并发检查失败, planId={}, accountId={}", plan.getId(), account.getId(), e);
        }
    }

    private boolean concurrencyFull(MobileDevice device) {
        if (device.getArmId() == null || device.getNodeId() == null) return false;
        return capacityMapper.selectCapacityWarnings().stream().anyMatch(row ->
                String.valueOf(device.getArmId()).equals(String.valueOf(row.get("armId")))
                        && String.valueOf(device.getNodeId()).equals(String.valueOf(row.get("nodeId")))
                        && row.get("online") instanceof Number online && online.intValue() >= 5);
    }

    private void checkAppInstalled(SystemPlan plan, Account account, MobileDevice device) {
        try {
            if (account.getAppId() != null && !appInstalled(account, device)) {
                reportAccountIssue(plan, account, "APP_NOT_INSTALLED", "设备未安装账号所属应用",
                        "账号 " + account.getAppAccount() + " 的平台应用未安装在该设备", "去安装应用");
            }
        } catch (Exception e) {
            log.warn("N9 应用安装检查失败, planId={}, accountId={}", plan.getId(), account.getId(), e);
        }
    }

    private boolean appInstalled(Account account, MobileDevice device) {
        return appInstallRecordService.list(new LambdaQueryWrapper<InstallRecord>()
                        .eq(InstallRecord::getDeviceId, device.getId())
                        .eq(InstallRecord::getInstallResult, 1)).stream()
                .anyMatch(record -> account.getAppId().equals(record.getAppId())
                        || (StringUtils.isNotBlank(account.getAppName())
                        && account.getAppName().equalsIgnoreCase(record.getAppName())));
    }

    private void checkScheduleMaterial(SystemPlan plan) {
        List<SystemTaskSchedule> schedules = scheduleRepository.list(
                new LambdaQueryWrapper<SystemTaskSchedule>()
                        .eq(SystemTaskSchedule::getPlanId, plan.getId()));
        for (SystemTaskSchedule schedule : schedules) {
            try {
                if (materialMissing(schedule.getFileUrl())) {
                    reportScheduleMaterial(plan, schedule);
                }
            } catch (Exception e) {
                log.warn("N9 素材检查失败, scheduleId={}", schedule.getId(), e);
            }
        }
    }

    private boolean materialMissing(String fileUrl) {
        return StringUtils.isNotBlank(fileUrl) && materialLibraryRepository.getService().count(
                new LambdaQueryWrapper<MaterialLibrary>()
                        .eq(MaterialLibrary::getFileUrl, fileUrl)
                        .eq(MaterialLibrary::getDeleted, false)) == 0;
    }

    private void reportScheduleMaterial(SystemPlan plan, SystemTaskSchedule schedule) {
        NoticeReportParam param = new NoticeReportParam();
        param.setNoticeType("N9");
        param.setPhase("open");
        param.setStage(2);
        param.setLevel("AMBER");
        param.setTitle("计划引用的素材已删除");
        param.setImpactText("计划：" + StringUtils.defaultIfBlank(plan.getPlanName(), String.valueOf(plan.getId()))
                + "，日程素材文件不存在");
        param.setActionText("去替换素材");
        param.setBizType("schedule");
        param.setBizId(String.valueOf(schedule.getId()));
        param.setAggregationKey("N9:schedule:" + schedule.getId() + ":MATERIAL_DELETED");
        param.setReasonCode("MATERIAL_DELETED");
        param.setBizLink("/Planned/list");
        param.setBadge(false);
        param.setTargetUserIds(List.of(plan.getCreatorId()));
        Map<String, Object> filter = new HashMap<>();
        filter.put("planId", String.valueOf(plan.getId()));
        filter.put("scheduleId", String.valueOf(schedule.getId()));
        param.setFilterPayload(filter);
        noticeCenterService.reconcile(param);
    }

    private void reportAccountIssue(SystemPlan plan, Account account, String reason,
                                    String title, String impact, String action) {
        try {
            NoticeReportParam param = new NoticeReportParam();
            param.setNoticeType("N9");
            param.setPhase("open");
            param.setStage(2);
            param.setLevel("AMBER");
            param.setTitle(title);
            param.setImpactText("计划："
                    + StringUtils.defaultIfBlank(plan.getPlanName(), String.valueOf(plan.getId()))
                    + "，" + impact);
            param.setActionText(action);
            param.setBizType("account");
            param.setBizId(String.valueOf(account.getId()));
            param.setAggregationKey("N9:account:" + account.getId() + ":" + reason);
            param.setReasonCode("ACCOUNT_" + reason);
            param.setBizLink("/Account");
            param.setBadge(false);
            param.setTargetUserIds(List.of(plan.getCreatorId()));
            noticeCenterService.reconcile(param);
        } catch (Exception e) {
            log.warn("N9 账号检查上报失败, planId={}, accountId={}", plan.getId(), account.getId(), e);
        }
    }

    private void report(SystemPlan plan) {
        NoticeReportParam param = new NoticeReportParam();
        param.setNoticeType("N9");
        param.setPhase("open");
        param.setStage(2);
        param.setLevel("AMBER");
        param.setTitle("计划配置待完善");
        param.setImpactText("计划：" + StringUtils.defaultIfBlank(plan.getPlanName(), String.valueOf(plan.getId()))
                + "，还没有启用账号或设备");
        param.setActionText("去完善计划");
        param.setBizType("plan");
        param.setBizId(String.valueOf(plan.getId()));
        param.setAggregationKey("N9:plan:" + plan.getId() + ":CONFIG_INCOMPLETE");
        param.setReasonCode("CONFIG_INCOMPLETE");
        param.setBizLink("/Planned/list");
        param.setBadge(false);
        param.setTargetUserIds(List.of(plan.getCreatorId()));
        Map<String, Object> filter = new HashMap<>();
        filter.put("planId", String.valueOf(plan.getId()));
        param.setFilterPayload(filter);
        noticeCenterService.reconcile(param);
    }
}

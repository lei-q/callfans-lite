package cn.callfans.social.api.config.server.job;

import cn.callfans.mobile.api.entities.NoticeCenterDO;
import cn.callfans.mobile.api.service.notice.INoticeCenterService;
import cn.callfans.mobile.api.service.notice.param.NoticeReportParam;
import cn.callfans.mobile.server.impl.notice.mapper.NoticeCenterMapper;
import cn.callfans.social.api.config.server.mapper.NoticeLicenseMapper;
import com.alibaba.fastjson2.JSON;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * N5 到期：许可证剩余 15 天 / 3 天 / 已到期。
 * <p>
 * 许可证在平台的 plat_form 库，Lite 单库（SQLite）没有这张表，
 * 用 notice.n5-license-scan-enabled 关掉（application-lite.yaml 里为 false），避免每天打一条失败日志。
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "notice.n5-license-scan-enabled", matchIfMissing = true)
public class NoticeN5LicenseScanJob {

    @Resource
    private NoticeLicenseMapper licenseMapper;

    @Resource
    private INoticeCenterService noticeCenterService;

    @Resource
    private NoticeCenterMapper noticeCenterMapper;

    @Scheduled(cron = "${notice.n5-license-cron:0 10 9 * * ?}")
    public void scanLicenseExpiration() {
        LocalDateTime now = LocalDateTime.now();
        try {
            List<Map<String, Object>> rows = licenseMapper.selectExpiring(now.plusDays(15));
            Set<String> aliveIds = new HashSet<>();
            for (Map<String, Object> row : rows) {
                if (row.get("id") != null) aliveIds.add(String.valueOf(row.get("id")));
                report(row, now);
            }
            resolveRenewed(aliveIds);
        } catch (Exception e) {
            // plat_form 库在部分环境可能不在同一实例，扫描失败不影响其它通知
            log.warn("N5 许可证扫描失败（检查 plat_form.license 是否存在）", e);
        }
    }

    private void resolveRenewed(Set<String> aliveIds) {
        List<NoticeCenterDO> active = noticeCenterMapper.selectList(
                new LambdaQueryWrapper<NoticeCenterDO>()
                        .eq(NoticeCenterDO::getNoticeType, "N5")
                        .eq(NoticeCenterDO::getStatus, "ACTIVE")
                        .eq(NoticeCenterDO::getDeleted, 0)
                        .in(NoticeCenterDO::getReasonCode,
                                "LICENSE_EXPIRED", "LICENSE_EXPIRING_3D", "LICENSE_EXPIRING_15D"));
        for (NoticeCenterDO notice : active) {
            try {
                List<String> ids = JSON.parseArray(notice.getBizIds(), String.class);
                String licenseId = ids == null || ids.isEmpty() ? null : ids.get(0);
                if (licenseId == null || aliveIds.contains(licenseId)) continue;
                NoticeReportParam param = new NoticeReportParam();
                param.setEventId("n5-license-resolve-" + licenseId + "-" + LocalDate.now());
                param.setNoticeType("N5");
                param.setPhase("resolve");
                param.setAggregationKey(notice.getAggregationKey());
                param.setBizId(licenseId);
                noticeCenterService.report(param);
            } catch (Exception e) {
                log.warn("N5 许可证 resolve 失败, id={}", notice.getId(), e);
            }
        }
    }

    private void report(Map<String, Object> row, LocalDateTime now) {
        Object rawTime = row.get("expirationTime");
        LocalDateTime expiration;
        if (rawTime instanceof LocalDateTime value) {
            expiration = value;
        } else if (rawTime instanceof java.sql.Timestamp value) {
            expiration = value.toLocalDateTime();
        } else {
            return;
        }
        boolean expired = !expiration.isAfter(now);
        long days = Math.abs(Duration.between(now, expiration).toDays());
        Object id = row.get("id");
        String customer = String.valueOf(row.getOrDefault("customerName", ""));

        NoticeReportParam param = new NoticeReportParam();
        String reason = expired ? "LICENSE_EXPIRED"
                : days <= 3 ? "LICENSE_EXPIRING_3D" : "LICENSE_EXPIRING_15D";
        // 同一到期日只报一次，避免 15 天内每天重推；续费后到期日变化可重新上报
        param.setEventId("n5-license-" + id + "-" + reason + "-" + expiration.toLocalDate());
        param.setNoticeType("N5");
        param.setPhase("open");
        param.setStage(3);
        param.setLevel("AMBER");
        param.setTitle(expired ? "许可证已到期"
                : days <= 3 ? "许可证 3 天内到期" : "许可证即将到期");
        param.setImpactText("客户：" + customer
                + (expired ? "，已过期 " : "，剩余 ") + days + " 天");
        param.setActionText("联系管理员");
        param.setBizType("license");
        param.setBizId(String.valueOf(id));
        param.setReasonCode(reason);
        param.setAggregationKey("N5:license:" + id + ":" + reason);
        param.setBadge(true);
        resolveOtherLicenseReasons(String.valueOf(id), reason);
        noticeCenterService.report(param);
    }

    private void resolveOtherLicenseReasons(String licenseId, String currentReason) {
        for (String other : List.of("LICENSE_EXPIRED", "LICENSE_EXPIRING_3D", "LICENSE_EXPIRING_15D")) {
            if (other.equals(currentReason)) continue;
            NoticeReportParam stale = new NoticeReportParam();
            stale.setEventId("n5-license-switch-" + licenseId + "-" + other + "-" + LocalDate.now());
            stale.setNoticeType("N5");
            stale.setPhase("resolve");
            stale.setAggregationKey("N5:license:" + licenseId + ":" + other);
            stale.setBizId(licenseId);
            noticeCenterService.report(stale);
        }
    }
}
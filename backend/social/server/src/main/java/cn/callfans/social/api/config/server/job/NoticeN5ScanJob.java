package cn.callfans.social.api.config.server.job;

import cn.callfans.mobile.api.entities.NoticeCenterDO;
import cn.callfans.mobile.api.service.notice.INoticeCenterService;
import cn.callfans.mobile.api.service.notice.param.NoticeReportParam;
import cn.callfans.mobile.server.impl.notice.mapper.NoticeCapacityMapper;
import cn.callfans.mobile.server.impl.notice.mapper.NoticeCenterMapper;
import com.alibaba.fastjson2.JSON;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import cn.callfans.social.api.config.api.entities.MobileNetwork;
import cn.callfans.social.api.config.api.repository.MobileNetworkRepository;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * N5 到期与容量：先接入代理到期扫描。
 *
 * <p>许可证到期、单芯片 50/5 容量扫描需要许可证/芯片服务就绪后再接，避免在本类里拼多套数据源。</p>
 */
@Slf4j
@Component
public class NoticeN5ScanJob {

    @Resource
    private MobileNetworkRepository mobileNetworkRepository;

    @Resource
    private INoticeCenterService noticeCenterService;

    @Resource
    private NoticeCapacityMapper capacityMapper;

    @Resource
    private NoticeCenterMapper noticeCenterMapper;

    /** 默认每天 09:00 扫描，可通过配置覆盖。 */
    @Scheduled(cron = "${notice.n5-scan-cron:0 0 9 * * ?}")
    public void scanProxyExpiration() {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime deadline = now.plusDays(7);
        List<MobileNetwork> networks = mobileNetworkRepository.list(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<MobileNetwork>()
                        .isNotNull(MobileNetwork::getExpirationTime)
                        .le(MobileNetwork::getExpirationTime, deadline)
                        .eq(MobileNetwork::getDeleted, false));
        Set<Long> warnedIds = new java.util.HashSet<>();
        for (MobileNetwork network : networks) {
            try {
                reportProxy(network, now);
                warnedIds.add(network.getId());
            } catch (Exception e) {
                log.warn("N5 代理到期上报失败, networkId={}", network.getId(), e);
            }
        }
        // resolveStale：已续费（到期时间 > 7天后）的代理自动 resolve
        resolveStaleProxy(warnedIds);
        scanCapacity();
    }

    private void scanCapacity() {
        // 按整机（arm_id）聚合，附芯片占用明细
        Map<String, List<String>> poolByArm = new java.util.LinkedHashMap<>();
        Map<String, List<String>> concByArm = new java.util.LinkedHashMap<>();
        for (Map<String, Object> row : capacityMapper.selectCapacityWarnings()) {
            try {
                long total = toLong(row.get("total"));
                long online = toLong(row.get("online"));
                String armId = String.valueOf(row.get("armId"));
                String nodeId = String.valueOf(row.get("nodeId"));
                if (total >= 50) {
                    poolByArm.computeIfAbsent(armId, k -> new java.util.ArrayList<>())
                            .add(nodeId + "(" + total + "/50)");
                }
                if (online >= 5) {
                    concByArm.computeIfAbsent(armId, k -> new java.util.ArrayList<>())
                            .add(nodeId + "(" + online + "/5)");
                }
            } catch (Exception e) {
                log.warn("N5 容量上报失败, row={}", row, e);
            }
        }
        poolByArm.forEach((armId, chips) -> reportCapacity(armId, "DEVICE_POOL_FULL",
                "整机虚拟设备已达上限",
                "整机 " + armId + " 已满芯片：" + String.join("、", chips)));
        concByArm.forEach((armId, chips) -> reportCapacity(armId, "CONCURRENCY_FULL",
                "整机同时开机数已达上限",
                "整机 " + armId + " 并发占满芯片：" + String.join("、", chips)));
        resolveCapacityStale(poolByArm.keySet(), concByArm.keySet());
    }

    private void resolveCapacityStale(Set<String> poolArms, Set<String> concArms) {
        List<NoticeCenterDO> active = noticeCenterMapper.selectList(
                new LambdaQueryWrapper<NoticeCenterDO>()
                        .eq(NoticeCenterDO::getNoticeType, "N5")
                        .eq(NoticeCenterDO::getStatus, "ACTIVE")
                        .isNull(NoticeCenterDO::getMergedIntoId)
                        .in(NoticeCenterDO::getReasonCode, "DEVICE_POOL_FULL", "CONCURRENCY_FULL"));
        for (NoticeCenterDO notice : active) {
            try {
                List<String> ids = JSON.parseArray(notice.getBizIds(), String.class);
                String armId = ids == null || ids.isEmpty() ? null : ids.get(0);
                boolean stillFull = "DEVICE_POOL_FULL".equals(notice.getReasonCode())
                        ? poolArms.contains(armId) : concArms.contains(armId);
                if (stillFull || armId == null) continue;
                NoticeReportParam param = new NoticeReportParam();
                param.setEventId("n5-cap-resolve-" + armId + "-" + notice.getReasonCode() + "-" + LocalDate.now());
                param.setNoticeType("N5");
                param.setPhase("resolve");
                param.setAggregationKey(notice.getAggregationKey());
                param.setBizId(armId);
                noticeCenterService.report(param);
            } catch (Exception e) {
                log.warn("N5 容量 resolve 失败, noticeId={}", notice.getId(), e);
            }
        }
    }

    private void reportCapacity(String armId, String reason, String title, String impact) {
        NoticeReportParam param = new NoticeReportParam();
        param.setEventId("n5-cap-" + armId + "-" + reason + "-" + LocalDate.now());
        param.setNoticeType("N5");
        param.setPhase("open");
        param.setStage(3);
        param.setLevel("AMBER");
        param.setTitle(title);
        param.setImpactText(impact);
        param.setActionText("去扩容");
        param.setBizType("instance");
        param.setBizId(armId);
        param.setAggregationKey("N5:instance:" + armId + ":" + reason);
        param.setReasonCode(reason);
        param.setBizLink("/Device/ProjectionMatrix");
        param.setBadge(true);
        noticeCenterService.report(param);
    }

    private void resolveStaleProxy(Set<Long> currentWarnedIds) {
        // 查所有未到期/已续费的代理（到期 > 7天后 或 到期为空）
        List<MobileNetwork> healthy = mobileNetworkRepository.list(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<MobileNetwork>()
                        .eq(MobileNetwork::getDeleted, false)
                        .and(w -> w.isNull(MobileNetwork::getExpirationTime)
                                .or().gt(MobileNetwork::getExpirationTime, LocalDateTime.now().plusDays(7))));
        for (MobileNetwork network : healthy) {
            if (currentWarnedIds.contains(network.getId())) continue;
            try {
                for (String reason : List.of("PROXY_EXPIRED", "PROXY_EXPIRING")) {
                    NoticeReportParam param = new NoticeReportParam();
                    param.setEventId("n5-proxy-resolve-" + network.getId() + "-" + reason + "-" + LocalDate.now());
                    param.setNoticeType("N5");
                    param.setPhase("resolve");
                    param.setAggregationKey("N5:proxy:" + network.getId() + ":" + reason);
                    param.setBizId(String.valueOf(network.getId()));
                    noticeCenterService.report(param);
                }
            } catch (Exception e) {
                log.warn("N5 代理 resolveStale 失败, id={}", network.getId(), e);
            }
        }
    }

    private long toLong(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }

    private void reportProxy(MobileNetwork network, LocalDateTime now) {
        LocalDateTime expiration = network.getExpirationTime();
        if (expiration == null) return;
        boolean expired = !expiration.isAfter(now);
        long days = Math.abs(Duration.between(now, expiration).toDays());
        String ip = StringUtils.defaultIfBlank(network.getProxyIp(), network.getIp());

        NoticeReportParam param = new NoticeReportParam();
        param.setEventId("n5-proxy-" + network.getId() + "-" + LocalDate.now());
        param.setNoticeType("N5");
        param.setPhase("open");
        param.setStage(3);
        param.setLevel("AMBER");
        param.setTitle(expired
                ? "代理 " + ip + " 已到期"
                : "代理 " + ip + " 即将到期");
        param.setImpactText(expired
                ? "已过期 " + days + " 天，绑定账号可能无法联网"
                : "剩余 " + days + " 天，到期后绑定账号会断网");
        param.setActionText("去续费");
        param.setBizType("proxy");
        param.setBizId(String.valueOf(network.getId()));
        param.setReasonCode(expired ? "PROXY_EXPIRED" : "PROXY_EXPIRING");
        param.setAggregationKey("N5:proxy:" + network.getId() + ":" + param.getReasonCode());
        param.setBizLink("/Device/NetWorkConfig");
        param.setBadge(true);
        noticeCenterService.report(param);
    }
}
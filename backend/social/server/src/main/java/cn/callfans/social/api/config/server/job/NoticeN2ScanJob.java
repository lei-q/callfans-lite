package cn.callfans.social.api.config.server.job;

import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.mobile.api.service.notice.INoticeCenterService;
import cn.callfans.mobile.server.impl.device.mapper.MobileDeviceMapper;
import cn.callfans.mobile.api.service.notice.param.NoticeReportParam;
import cn.callfans.social.api.config.api.entities.Account;
import cn.callfans.social.api.config.api.entities.MobileNetwork;
import cn.callfans.social.api.config.api.enums.MobileNetworkEnum;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import cn.callfans.social.api.config.api.repository.MobileNetworkRepository;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * N2 网络异常：扫描欠费/不可用代理和 Redis 连通性缓存。
 */
@Slf4j
@Component
public class NoticeN2ScanJob {

    private static final String NETWORK_TEST_CACHE_KEY = "network:test:result";

    @Resource
    private MobileNetworkRepository mobileNetworkRepository;

    @Resource
    private AccountRepository accountRepository;

    @Resource
    private IMobileDeviceService mobileDeviceService;

    @Resource
    private MobileDeviceMapper mobileDeviceMapper;

    @Resource
    private INoticeCenterService noticeCenterService;

    @Resource
    private cn.callfans.mobile.server.impl.notice.mapper.NoticeCenterMapper noticeCenterMapper;

    @Resource
    private RedisTemplate<String, Object> redisTemplate;

    @Scheduled(cron = "${notice.n2-scan-cron:0 */5 * * * ?}")
    public void scanNetworkAbnormal() {
        // 0. Redis 被清空时用 ACTIVE 卡重建告警周期，避免已发卡永远无法 resolve
        restoreActiveFromDb("PROXY_ARREARAGE");
        restoreActiveFromDb("PROXY_UNREACHABLE");

        // 1. 欠费代理：连续 2 次巡检命中，且当前没有 active 告警周期才上报
        List<MobileNetwork> arrears = mobileNetworkRepository.list(
                new LambdaQueryWrapper<MobileNetwork>()
                        .eq(MobileNetwork::getNetworkStatus, MobileNetworkEnum.ARREARAGE)
                        .eq(MobileNetwork::getDeleted, false));
        // 同供应商/同网段 ≥5 合并；聚合键和 eventId 只用短摘要
        Map<String, List<MobileNetwork>> groups = new java.util.LinkedHashMap<>();
        for (MobileNetwork n : arrears) {
            try {
                String id = String.valueOf(n.getId());
                if (!hasBoundAccount(n)) continue;
                // 先判断是否已在告警周期内，避免已告警代理每 5 分钟无意义 INCR
                if (isActive(id, "PROXY_ARREARAGE")) continue;
                if (!passesTwice(id, "PROXY_ARREARAGE")) continue;
                String key = StringUtils.defaultIfBlank(n.getNodeId(),
                        StringUtils.defaultIfBlank(n.getBatchNumber(), id));
                groups.computeIfAbsent(key, k -> new java.util.ArrayList<>()).add(n);
            } catch (Exception e) {
                log.warn("N2 欠费代理上报失败, id={}", n.getId(), e);
            }
        }
        groups.forEach((key, list) -> {
            if (list.size() >= 5) {
                String cycle = shortCycle();
                reportNetworkGroup(key, list, "PROXY_ARREARAGE",
                        "同网段 " + list.size() + " 个代理欠费", cycle);
                // 成员与批次共用同一 cycle，保证 resolve eventId 稳定
                list.forEach(n -> markActive(String.valueOf(n.getId()), "PROXY_ARREARAGE", cycle));
            } else {
                list.forEach(n -> {
                    String id = String.valueOf(n.getId());
                    String cycle = shortCycle();
                    reportNetwork(n, "PROXY_ARREARAGE", "代理欠费",
                            "代理 " + resolveIp(n) + " 已欠费，绑定账号可能断网", cycle);
                    markActive(id, "PROXY_ARREARAGE", cycle);
                });
            }
        });

        // 2. Redis 连通性缓存中不可用的代理
        try {
            Map<Object, Object> cache = redisTemplate.opsForHash().entries(NETWORK_TEST_CACHE_KEY);
            for (Map.Entry<Object, Object> entry : cache.entrySet()) {
                String networkId = String.valueOf(entry.getKey());
                if (Boolean.FALSE.equals(entry.getValue())) {
                    if (passesTwice(networkId, "PROXY_UNREACHABLE")
                            && !isActive(networkId, "PROXY_UNREACHABLE")) {
                        String cycle = shortCycle();
                        reportNetwork(networkId, "PROXY_UNREACHABLE", "代理不可达",
                                "代理 ID " + networkId + " 连通性检测失败", cycle);
                        markActive(networkId, "PROXY_UNREACHABLE", cycle);
                    }
                } else if (Boolean.TRUE.equals(entry.getValue())) {
                    // 连通性恢复 → 只有发过告警的才 resolve 一次
                    redisTemplate.delete(counterKey(networkId, "PROXY_UNREACHABLE"));
                    String cycle = activeCycle(networkId, "PROXY_UNREACHABLE");
                    if (cycle != null) {
                        resolveNetwork(networkId, "PROXY_UNREACHABLE", cycle);
                        clearActive(networkId, "PROXY_UNREACHABLE");
                    }
                }
            }
        } catch (Exception e) {
            log.warn("N2 Redis 连通性缓存扫描失败", e);
        }

        // 3. 只遍历发过告警的代理，恢复后 resolve 一次
        resolveStaleArrears();
    }

    private String shortCycle() {
        return java.util.UUID.randomUUID().toString().substring(0, 12);
    }

    /** Redis 丢失后，从仍为 ACTIVE 的通知卡恢复本地告警周期。 */
    private void restoreActiveFromDb(String reason) {
        try {
            List<cn.callfans.mobile.api.entities.NoticeCenterDO> cards =
                    noticeCenterMapper.selectList(
                            new LambdaQueryWrapper<cn.callfans.mobile.api.entities.NoticeCenterDO>()
                                    .eq(cn.callfans.mobile.api.entities.NoticeCenterDO::getNoticeType, "N2")
                                    .eq(cn.callfans.mobile.api.entities.NoticeCenterDO::getStatus, "ACTIVE")
                                    .eq(cn.callfans.mobile.api.entities.NoticeCenterDO::getReasonCode, reason)
                                    .isNull(cn.callfans.mobile.api.entities.NoticeCenterDO::getMergedIntoId));
            for (cn.callfans.mobile.api.entities.NoticeCenterDO card : cards) {
                if (StringUtils.isBlank(card.getBizIds())) continue;
                List<String> ids = com.alibaba.fastjson.JSON.parseArray(card.getBizIds(), String.class);
                for (String id : ids) {
                    if (StringUtils.isNotBlank(id) && !isActive(id, reason)) {
                        markActive(id, reason);
                    }
                }
            }
        } catch (Exception e) {
            log.warn("N2 active 状态重建失败, reason={}", reason, e);
        }
    }

    private String activeKey(String reason, String networkId) {
        return "notice:n2:active:" + reason + ":" + networkId;
    }

    private String activeIndexKey(String reason) {
        return "notice:n2:active:ids:" + reason;
    }

    private boolean isActive(String networkId, String reason) {
        return Boolean.TRUE.equals(redisTemplate.hasKey(activeKey(reason, networkId)));
    }

    private String activeCycle(String networkId, String reason) {
        Object v = redisTemplate.opsForValue().get(activeKey(reason, networkId));
        return v == null ? null : String.valueOf(v);
    }

    private void markActive(String networkId, String reason) {
        markActive(networkId, reason, shortCycle());
    }

    private void markActive(String networkId, String reason, String cycle) {
        redisTemplate.opsForValue().set(activeKey(reason, networkId),
                cycle, java.time.Duration.ofDays(30));
        redisTemplate.opsForSet().add(activeIndexKey(reason), networkId);
        redisTemplate.expire(activeIndexKey(reason), java.time.Duration.ofDays(30));
    }

    private void clearActive(String networkId, String reason) {
        redisTemplate.delete(activeKey(reason, networkId));
        redisTemplate.opsForSet().remove(activeIndexKey(reason), networkId);
    }

    /**
     * 连续 2 次命中才返回 true，避免瞬时抖动误报。
     */
    private boolean hasBoundAccount(MobileNetwork network) {
        String ip = StringUtils.defaultIfBlank(network.getProxyIp(), network.getIp());
        if (StringUtils.isBlank(ip)) return false;
        List<Account> accounts = accountRepository.getService().list(
                new LambdaQueryWrapper<Account>()
                        .eq(Account::getProxyIp, ip)
                        .eq(Account::getDeleted, false));
        if (accounts.isEmpty()) return false;
        // 文档边界：设备关机/轮换时跳过，只有绑定的设备处于开机态才巡检
        List<Long> deviceIds = accounts.stream()
                .map(Account::getDeviceId)
                .filter(StringUtils::isNotBlank)
                .map(id -> {
                    try {
                        return Long.valueOf(id);
                    } catch (Exception e) {
                        return null;
                    }
                })
                .filter(java.util.Objects::nonNull)
                .toList();
        if (deviceIds.isEmpty()) return false;
        for (Long deviceId : deviceIds) {
            MobileDevice device = mobileDeviceMapper.selectById(deviceId);
            if (device != null && isOnline(device.getDeviceStatus())) {
                return true;
            }
        }
        return false;
    }

    private boolean isOnline(String deviceStatus) {
        return "1".equals(deviceStatus)
                || "ONLINE".equalsIgnoreCase(deviceStatus);
    }

    private boolean passesTwice(String networkId, String reason) {
        String key = counterKey(networkId, reason);
        try {
            Long count = redisTemplate.opsForValue().increment(key);
            redisTemplate.expire(key, java.time.Duration.ofHours(1));
            return count != null && count >= 2;
        } catch (Exception e) {
            log.warn("N2 连续次数计数失败, networkId={}, reason={}", networkId, reason, e);
            return true;
        }
    }

    private String counterKey(String networkId, String reason) {
        return "notice:n2:fail:" + reason + ":" + networkId;
    }

    private void resolveStaleArrears() {
        Set<Object> activeIds = redisTemplate.opsForSet().members(activeIndexKey("PROXY_ARREARAGE"));
        if (activeIds == null || activeIds.isEmpty()) return;
        for (Object value : activeIds) {
            String id = String.valueOf(value);
            String cycle = activeCycle(id, "PROXY_ARREARAGE");
            if (cycle == null) {
                clearActive(id, "PROXY_ARREARAGE");
                continue;
            }
            MobileNetwork network = mobileNetworkRepository.getById(id);
            if (network == null || !MobileNetworkEnum.ARREARAGE.equals(network.getNetworkStatus())) {
                redisTemplate.delete(counterKey(id, "PROXY_ARREARAGE"));
                resolveNetwork(id, "PROXY_ARREARAGE", cycle);
                clearActive(id, "PROXY_ARREARAGE");
            }
        }
    }

    private void resolveNetwork(String networkId, String reason, String cycle) {
        try {
            NoticeReportParam param = new NoticeReportParam();
            param.setEventId("n2-resolve-" + reason + "-" + networkId + "-" + cycle);
            param.setNoticeType("N2");
            param.setPhase("resolve");
            param.setAggregationKey("N2:proxy:" + networkId + ":" + reason);
            param.setBizId(networkId);
            noticeCenterService.report(param);
        } catch (Exception e) {
            log.warn("N2 resolve 上报失败, networkId={}, reason={}", networkId, reason, e);
        }
    }

    private void reportNetworkGroup(String key, List<MobileNetwork> list, String reason,
                                    String title, String cycle) {
        String groupKey = groupDigest(key);
        // 先关掉已存在的同原因单卡，避免升批后单卡和批次卡并存
        for (MobileNetwork n : list) {
            // 用批次 cycle，重复扫描时 resolve eventId 不变
            resolveNetwork(String.valueOf(n.getId()), reason, cycle);
        }
        NoticeReportParam param = new NoticeReportParam();
        param.setEventId("n2-open-g-" + reason + "-" + groupKey + "-" + cycle);
        param.setNoticeType("N2");
        param.setPhase("open");
        param.setStage(3);
        param.setLevel("RED");
        param.setTitle(title);
        param.setImpactText("同网段 " + list.size() + " 个代理欠费，绑定账号可能断网");
        param.setActionText("去检查");
        param.setBizType("proxy");
        param.setBizIds(list.stream().map(n -> String.valueOf(n.getId())).toList());
        param.setAggregationKey("N2:group:" + groupKey + ":" + reason);
        param.setReasonCode(reason);
        param.setBizLink("/Device/NetWorkConfig");
        param.setBadge(true);
        noticeCenterService.report(param);
    }

    private String groupDigest(String key) {
        return cn.hutool.crypto.digest.DigestUtil
                .md5Hex(StringUtils.defaultString(key)).substring(0, 8);
    }

    private void reportNetwork(MobileNetwork network, String reason, String title, String impact, String cycle) {
        NoticeReportParam param = new NoticeReportParam();
        param.setEventId("n2-open-" + reason + "-" + network.getId() + "-" + cycle);
        param.setNoticeType("N2");
        param.setPhase("open");
        param.setStage(3);
        param.setLevel("RED");
        param.setTitle(title);
        param.setImpactText(impact);
        param.setActionText("去检查");
        param.setBizType("proxy");
        param.setBizId(String.valueOf(network.getId()));
        param.setAggregationKey("N2:proxy:" + network.getId() + ":" + reason);
        param.setReasonCode(reason);
        param.setBizLink("/Device/NetWorkConfig");
        param.setBadge(true);
        noticeCenterService.report(param);
    }

    

    private void reportNetwork(String networkId, String reason, String title, String impact, String cycle) {
        NoticeReportParam param = new NoticeReportParam();
        param.setEventId("n2-open-" + reason + "-" + networkId + "-" + cycle);
        param.setNoticeType("N2");
        param.setPhase("open");
        param.setStage(3);
        param.setLevel("RED");
        param.setTitle(title);
        param.setImpactText(impact);
        param.setActionText("去检查");
        param.setBizType("proxy");
        param.setBizId(networkId);
        param.setAggregationKey("N2:proxy:" + networkId + ":" + reason);
        param.setReasonCode(reason);
        param.setBizLink("/Device/NetWorkConfig");
        param.setBadge(true);
        noticeCenterService.report(param);
    }

    private String resolveIp(MobileNetwork n) {
        return StringUtils.defaultIfBlank(n.getProxyIp(), n.getIp());
    }
}
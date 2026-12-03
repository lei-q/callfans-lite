package cn.callfans.ingest.server.service;

import cn.callfans.ingest.server.dao.entity.RxDeviceDO;
import cn.callfans.ingest.server.dao.entity.RxEventDO;
import cn.callfans.ingest.server.dao.entity.RxNotifyAlertStatDO;
import cn.callfans.ingest.server.dao.mapper.RxDeviceMapper;
import cn.callfans.ingest.server.dao.mapper.RxNotifyAlertStatMapper;
import cn.callfans.ingest.server.event.AlertChangedEvent;
import com.baomidou.dynamic.datasource.annotation.DS;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static cn.callfans.ingest.server.config.IngestAsyncConfig.ALERT_EXECUTOR;

/**
 * 通知未读统计写入器。
 *
 * <p>必须独立成 Bean：{@code @Async} / {@code @DS} 依赖 Spring AOP 代理，
 * 同一个 Bean 内部方法自调用不会经过代理，异步与数据源切换会同时失效。</p>
 *
 * <p>一次上送批次里同一 (device, app) 的多条事件在内存里聚合为一次 upsert，
 * 因此天然不存在「一条消息一次写库 / 一次推送」的放大问题，无需额外合并窗口。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AlertStatWriter {

    /** 与 rx_notify_alert_stat.last_summary 列宽一致 */
    private static final int MAX_SUMMARY_LENGTH = 200;

    /** 包名为空时的归一值（与前端约定） */
    private static final String UNKNOWN_PACKAGE = "unknown";

    private final RxNotifyAlertStatMapper alertStatMapper;
    private final RxDeviceMapper deviceMapper;
    private final ApplicationEventPublisher eventPublisher;

    /**
     * 按 (deviceId, appPackage) 聚合累加未读数，并发布 {@link AlertChangedEvent}。
     *
     * <p>任何异常都在此吞掉只打 warn：统计是旁路能力，绝不影响上送主链路的成败。
     */
    @Async(ALERT_EXECUTOR)
    @DS("rx")
    public void applyDelta(String deviceId, String deviceIp, List<RxEventDO> events) {
        if (events == null || events.isEmpty()) {
            return;
        }
        Long platformDeviceId = resolvePlatformDeviceId(deviceId);
        for (Map.Entry<String, AppBucket> entry : aggregate(events).entrySet()) {
            String appPackage = entry.getKey();
            AppBucket bucket = entry.getValue();
            try {
                alertStatMapper.upsertDelta(deviceId, appPackage, bucket.appName, bucket.appCategory,
                        deviceIp, bucket.delta, bucket.lastEventAt, bucket.lastSummary);
                RxNotifyAlertStatDO stat = alertStatMapper.selectByDeviceApp(deviceId, appPackage);
                if (stat != null) {
                    eventPublisher.publishEvent(AlertChangedEvent.builder()
                            .platformDeviceId(platformDeviceId)
                            .deviceId(deviceId)
                            .deviceIp(stat.getDeviceIp() != null ? stat.getDeviceIp() : deviceIp)
                            .appPackage(appPackage)
                            .appName(stat.getAppName())
                            .appCategory(stat.getAppCategory())
                            .unreadCount(stat.getUnreadCount())
                            .delta(bucket.delta)
                            .totalCount(stat.getTotalCount())
                            .revision(stat.getRevision())
                            .lastEventAt(toEpochMilli(stat.getLastEventAt()))
                            .lastSummary(stat.getLastSummary())
                            .build());
                }
            } catch (Exception e) {
                log.warn("[AlertStatWriter] device={} app={} 统计写入失败: {}",
                        deviceId, appPackage, e.getMessage());
            }
        }
    }

    /** 取采集端设备对应的平台设备 ID（未绑定时为 null，推送照常但标记 bound=false） */
    private Long resolvePlatformDeviceId(String deviceId) {
        try {
            RxDeviceDO device = deviceMapper.selectById(deviceId);
            return device == null ? null : device.getPlatformDeviceId();
        } catch (Exception e) {
            log.warn("[AlertStatWriter] device={} 平台设备ID解析失败: {}", deviceId, e.getMessage());
            return null;
        }
    }

    /** 按包名聚合，跳过常驻通知与群消息汇总（口径见设计文档 §5.3） */
    private Map<String, AppBucket> aggregate(List<RxEventDO> events) {
        Map<String, AppBucket> buckets = new LinkedHashMap<>();
        for (RxEventDO ev : events) {
            if (Boolean.TRUE.equals(ev.getIsOngoing()) || Boolean.TRUE.equals(ev.getIsGroupSummary())) {
                continue;
            }
            String appPackage = isBlank(ev.getSourceApp()) ? UNKNOWN_PACKAGE : ev.getSourceApp();
            AppBucket bucket = buckets.computeIfAbsent(appPackage, k -> new AppBucket());
            bucket.delta++;
            if (isBlank(bucket.appName) && !isBlank(ev.getAppName())) {
                bucket.appName = ev.getAppName();
            }
            if (isBlank(bucket.appCategory) && !isBlank(ev.getAppCategory())) {
                bucket.appCategory = ev.getAppCategory();
            }
            if (ev.getEventTs() != null
                    && (bucket.lastEventAt == null || ev.getEventTs().isAfter(bucket.lastEventAt))) {
                bucket.lastEventAt = ev.getEventTs();
            }
            if (!isBlank(ev.getSummary())) {
                bucket.lastSummary = truncate(ev.getSummary(), MAX_SUMMARY_LENGTH);
            }
        }
        buckets.values().removeIf(b -> b.delta <= 0);
        return buckets;
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }

    private static Long toEpochMilli(LocalDateTime time) {
        return time == null ? null : time.toInstant(ZoneOffset.UTC).toEpochMilli();
    }

    /** 单个 (device, app) 的批内聚合结果 */
    private static final class AppBucket {
        private int delta;
        private String appName;
        private String appCategory;
        private LocalDateTime lastEventAt;
        private String lastSummary;
    }
}

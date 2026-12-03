package cn.callfans.admin.ingest.service;

import cn.callfans.admin.ingest.event.NotifyAlertAckedEvent;
import cn.callfans.admin.ingest.resp.NotifyAlertAckResp;
import cn.callfans.ingest.server.dao.entity.RxEventDO;
import cn.callfans.ingest.server.dao.entity.RxNotifyAlertStatDO;
import cn.callfans.ingest.server.dao.mapper.RxEventMapper;
import cn.callfans.ingest.server.dao.mapper.RxNotifyAlertStatMapper;
import com.baomidou.dynamic.datasource.annotation.DS;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 未读消除（rx 库）。
 *
 * <p>三档粒度都在单条 SQL 内完成 {@code acked_count = total_count}，天然幂等：
 * 重复点击时 {@code unread_count > 0} 不成立，返回 {@code cleared = 0} 且 revision 不再增长。</p>
 *
 * <p><b>设备定位</b>：{@code platformDeviceId}（平台 bigint，前端使用）优先；
 * 未绑定平台设备的采集端实例用 {@code ingestDeviceId}（32 位 hex）兜底。两者都给时取并集。</p>
 */
@Slf4j
@Service
@DS("rx")
@RequiredArgsConstructor
public class NotifyAlertAckService {

    public static final String SCOPE_APP = "APP";
    public static final String SCOPE_DEVICE = "DEVICE";
    public static final String SCOPE_ALL = "ALL";
    /** 逐条已读：按 rx_event.acked_at 精确标记 */
    public static final String SCOPE_MESSAGE = "MESSAGE";
    /** 订阅范围一键已读 */
    public static final String SCOPE_SUB = "SUB";

    /** 与 {@code AlertStatWriter} 保持一致：空包名归一为 unknown */
    private static final String UNKNOWN_PACKAGE = "unknown";

    private final RxNotifyAlertStatMapper alertStatMapper;
    private final RxEventMapper eventMapper;
    private final ApplicationEventPublisher eventPublisher;

    /** 单设备单应用 */
    public NotifyAlertAckResp ackApp(Long platformDeviceId, String ingestDeviceId,
                                     String appPackage, String operator) {
        List<RxNotifyAlertStatDO> before = alertStatMapper.selectUnread(
                platformDeviceId, ingestDeviceId, appPackage);
        int cleared = before.stream().mapToInt(this::unread).sum();
        if (alertStatMapper.ackByDevice(platformDeviceId, ingestDeviceId, appPackage, now()) == 0) {
            return build(0, List.of());
        }
        List<NotifyAlertAckResp.Affected> affected = new ArrayList<>(before.size());
        for (RxNotifyAlertStatDO row : before) {
            addAffected(affected, row);
        }
        publish(SCOPE_APP, operator, affected);
        return build(cleared, affected);
    }

    /** 单设备全部应用 */
    public NotifyAlertAckResp ackDevice(Long platformDeviceId, String ingestDeviceId, String operator) {
        List<RxNotifyAlertStatDO> before = alertStatMapper.selectUnread(
                platformDeviceId, ingestDeviceId, null);
        int cleared = before.stream().mapToInt(this::unread).sum();
        if (alertStatMapper.ackByDevice(platformDeviceId, ingestDeviceId, null, now()) == 0) {
            return build(0, List.of());
        }
        List<NotifyAlertAckResp.Affected> affected = new ArrayList<>(before.size());
        for (RxNotifyAlertStatDO row : before) {
            addAffected(affected, row);
        }
        publish(SCOPE_DEVICE, operator, affected);
        return build(cleared, affected);
    }

    /** 项目内全部（平台设备 ID 集合由 {@code ProjectDeviceResolver} 换算好再传进来） */
    public NotifyAlertAckResp ackByPlatformDeviceIds(List<Long> platformDeviceIds, String operator) {
        if (platformDeviceIds == null || platformDeviceIds.isEmpty()) {
            return build(0, List.of());
        }
        List<RxNotifyAlertStatDO> before = alertStatMapper.selectUnreadByPlatformDeviceIds(platformDeviceIds);
        int cleared = before.stream().mapToInt(this::unread).sum();
        if (alertStatMapper.ackByPlatformDeviceIds(platformDeviceIds, now()) == 0) {
            return build(0, List.of());
        }
        List<NotifyAlertAckResp.Affected> affected = new ArrayList<>(before.size());
        for (RxNotifyAlertStatDO row : before) {
            addAffected(affected, row);
        }
        publish(SCOPE_ALL, operator, affected);
        return build(cleared, affected);
    }

    /**
     * 逐条标记已读：{@code rx_event.acked_at} 置为当前时间，并同步扣减
     * {@code rx_notify_alert_stat} 的未读数（保证角标与消息列表一致）。
     *
     * <p>按 {@code (device_id, app_package)} 分组逐组更新：MySQL 的 UPDATE 只返回总行数，
     * 分组后每组各自拿到精确的 affected 数，并发重复标记时靠 {@code acked_at IS NULL} 天然幂等。</p>
     */
    public NotifyAlertAckResp ackMessages(List<String> eventIds, String operator) {
        List<String> ids = eventIds == null ? List.of() : eventIds.stream()
                .filter(StringUtils::hasText).map(String::trim).distinct().toList();
        if (ids.isEmpty()) {
            return build(0, List.of());
        }
        List<RxEventDO> before = eventMapper.selectUnackedByIds(ids);
        if (before.isEmpty()) {
            return build(0, List.of());
        }

        Map<String, List<String>> groupedIds = new LinkedHashMap<>();
        Map<String, RxEventDO> groupSample = new LinkedHashMap<>();
        for (RxEventDO ev : before) {
            String key = ev.getDeviceId() + "|" + normalizeAppPackage(ev.getSourceApp());
            groupedIds.computeIfAbsent(key, k -> new ArrayList<>()).add(ev.getEventId());
            groupSample.putIfAbsent(key, ev);
        }

        LocalDateTime now = now();
        int cleared = 0;
        List<NotifyAlertAckResp.Affected> affected = new ArrayList<>(groupedIds.size());
        for (Map.Entry<String, List<String>> entry : groupedIds.entrySet()) {
            int updated = eventMapper.ackByIds(entry.getValue(), now);
            if (updated <= 0) {
                continue;
            }
            cleared += updated;
            RxEventDO sample = groupSample.get(entry.getKey());
            String appPackage = normalizeAppPackage(sample.getSourceApp());
            alertStatMapper.decrementUnread(sample.getDeviceId(), appPackage, updated, now);
            RxNotifyAlertStatDO after = alertStatMapper.selectByDeviceAppWithDevice(sample.getDeviceId(), appPackage);
            Long platformDeviceId = after == null ? null : after.getPlatformDeviceId();
            affected.add(NotifyAlertAckResp.Affected.builder()
                    .deviceId(platformDeviceId == null ? null : String.valueOf(platformDeviceId))
                    .ingestDeviceId(platformDeviceId == null ? sample.getDeviceId() : null)
                    .bound(platformDeviceId != null)
                    .appPackage(appPackage)
                    .unreadCount(after == null ? null : after.getUnreadCount())
                    .revision(after == null ? null : after.getRevision())
                    .build());
        }
        publish(SCOPE_MESSAGE, operator, affected);
        return build(cleared, affected);
    }

    /**
     * 订阅范围一键已读：{@code ingestDeviceIds} 为空 = 不限设备。
     *
     * <p>先按 {@code rx_event} 标记已读（{@code cleared} 取实际更新条数），
     * 再按统计行整行清零并回读 affected。</p>
     */
    public NotifyAlertAckResp ackAllMessages(List<String> ingestDeviceIds, String appPackage, String operator) {
        List<String> devices = ingestDeviceIds == null || ingestDeviceIds.isEmpty() ? null
                : ingestDeviceIds.stream().filter(StringUtils::hasText).map(String::trim).distinct().toList();
        String pkg = StringUtils.hasText(appPackage) ? appPackage.trim() : null;
        LocalDateTime now = now();

        List<RxNotifyAlertStatDO> before = alertStatMapper.selectUnreadByDeviceIds(devices, pkg);
        int cleared = eventMapper.ackAll(devices, pkg, now);
        List<NotifyAlertAckResp.Affected> affected = new ArrayList<>(before.size());
        if (alertStatMapper.ackByDeviceIds(devices, pkg, now) > 0) {
            for (RxNotifyAlertStatDO row : before) {
                addAffected(affected, row);
            }
        }
        publish(SCOPE_SUB, operator, affected);
        return build(cleared, affected);
    }

    /** 与 {@code AlertStatWriter} 的统计口径保持一致：空包名归一为 {@code unknown} */
    private static String normalizeAppPackage(String appPackage) {
        return StringUtils.hasText(appPackage) ? appPackage.trim() : UNKNOWN_PACKAGE;
    }

    private void publish(String scope, String operator, List<NotifyAlertAckResp.Affected> affected) {
        if (affected.isEmpty()) {
            return;
        }
        try {
            eventPublisher.publishEvent(NotifyAlertAckedEvent.builder()
                    .scope(scope)
                    .operator(operator)
                    .affected(affected)
                    .build());
        } catch (Exception e) {
            log.warn("[NotifyAlertAckService] acked 广播失败: {}", e.getMessage());
        }
    }

    /** 消除后回读该行最新 unread/revision，并带上 before 行解析出的平台设备 ID */
    private void addAffected(List<NotifyAlertAckResp.Affected> affected, RxNotifyAlertStatDO before) {
        RxNotifyAlertStatDO after = alertStatMapper.selectByDeviceApp(before.getDeviceId(), before.getAppPackage());
        RxNotifyAlertStatDO source = after != null ? after : before;
        Long platformDeviceId = before.getPlatformDeviceId();
        affected.add(NotifyAlertAckResp.Affected.builder()
                .deviceId(platformDeviceId == null ? null : String.valueOf(platformDeviceId))
                .ingestDeviceId(platformDeviceId == null ? source.getDeviceId() : null)
                .bound(platformDeviceId != null)
                .appPackage(source.getAppPackage())
                .unreadCount(source.getUnreadCount())
                .revision(source.getRevision())
                .build());
    }

    private int unread(RxNotifyAlertStatDO row) {
        return row == null || row.getUnreadCount() == null ? 0 : row.getUnreadCount();
    }

    private NotifyAlertAckResp build(int cleared, List<NotifyAlertAckResp.Affected> affected) {
        NotifyAlertAckResp resp = new NotifyAlertAckResp();
        resp.setCleared(cleared);
        resp.setAffected(affected);
        return resp;
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }
}

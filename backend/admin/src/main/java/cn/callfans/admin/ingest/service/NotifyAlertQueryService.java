package cn.callfans.admin.ingest.service;

import cn.callfans.admin.ingest.resp.NotifyAlertSummaryResp;
import cn.callfans.ingest.server.dao.entity.RxEventDO;
import cn.callfans.ingest.server.dao.entity.RxNotifyAlertStatDO;
import cn.callfans.ingest.server.dao.mapper.RxDeviceMapper;
import cn.callfans.ingest.server.dao.mapper.RxEventMapper;
import cn.callfans.ingest.server.dao.mapper.RxNotifyAlertStatMapper;
import com.baomidou.dynamic.datasource.annotation.DS;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 通知未读汇总查询（rx 库）。
 *
 * <p>WS {@code /ws/notify-alert} 的 {@code snapshot} / {@code events} 帧共用这里的构建逻辑，
 * 保证「首屏」和「增量刷新」拿到的是完全一致的结构。本模块不再暴露 HTTP 接口。</p>
 *
 * <p><b>设备主键</b>：对外一律使用平台 bigint 设备 ID（{@code rx_device.platform_device_id}，
 * 序列化为字符串避免 JS 精度丢失）。采集端 32 位 hex 只在未绑定时作为兜底字段
 * {@code ingestDeviceId} 返回。</p>
 */
@Service
@DS("rx")
@RequiredArgsConstructor
public class NotifyAlertQueryService {

    private static final int MAX_EVENT_LIMIT = 100;

    /** 未读消息列表默认 / 最大条数 */
    private static final int DEFAULT_MESSAGE_LIMIT = 100;
    private static final int MAX_MESSAGE_LIMIT = 200;

    private final RxNotifyAlertStatMapper alertStatMapper;
    private final RxEventMapper eventMapper;
    private final RxDeviceMapper rxDeviceMapper;

    /**
     * 按设备聚合的未读汇总。
     *
     * @param platformDeviceIds 平台设备ID过滤，空 = 不限
     * @param appPackages       包名过滤，空 = 不限
     * @param minUnread         最小未读数，null 视为 0
     */
    public NotifyAlertSummaryResp summary(List<Long> platformDeviceIds, List<String> appPackages,
                                          Integer minUnread) {
        List<RxNotifyAlertStatDO> rows = alertStatMapper.selectSummary(
                emptyToNull(platformDeviceIds), emptyToNull(appPackages), minUnread);

        Map<String, NotifyAlertSummaryResp.DeviceGroup> groups = new LinkedHashMap<>();
        int totalUnread = 0;

        for (RxNotifyAlertStatDO row : rows) {
            int unread = row.getUnreadCount() == null ? 0 : row.getUnreadCount();
            totalUnread += unread;

            Long platformDeviceId = row.getPlatformDeviceId();
            boolean bound = platformDeviceId != null;
            // 已绑定按平台 ID 聚合（同一平台设备下挂的重装实例合并成一组），未绑定按采集端 ID 各自成组
            String groupKey = bound ? "p:" + platformDeviceId : "i:" + row.getDeviceId();
            NotifyAlertSummaryResp.DeviceGroup group = groups.computeIfAbsent(groupKey, k -> {
                NotifyAlertSummaryResp.DeviceGroup g = new NotifyAlertSummaryResp.DeviceGroup();
                g.setDeviceId(bound ? String.valueOf(platformDeviceId) : null);
                g.setIngestDeviceId(bound ? null : row.getDeviceId());
                g.setBound(bound);
                g.setDeviceIp(row.getDeviceIp());
                g.setDeviceName(row.getDeviceName());
                g.setTotalUnread(0);
                g.setApps(new ArrayList<>());
                return g;
            });
            group.setTotalUnread(group.getTotalUnread() + unread);
            group.getApps().add(toAppItem(row));
        }

        NotifyAlertSummaryResp resp = new NotifyAlertSummaryResp();
        resp.setGeneratedAt(System.currentTimeMillis());
        resp.setTotalUnread(totalUnread);
        resp.setDevices(new ArrayList<>(groups.values()));
        return resp;
    }

    /**
     * 角标明细：某设备某应用最近的事件。
     *
     * <p>未读状态只存在于统计行粒度（没有逐条已读标记），这里只按时间倒序返回最近记录。</p>
     *
     * <p>设备定位优先用平台设备 ID；未绑定设备（前端只拿到 {@code ingestDeviceId}）时走采集端 ID。</p>
     */
    public List<Map<String, Object>> recentEvents(Long platformDeviceId, String ingestDeviceId,
                                                  String appPackage, Integer limit) {
        int size = limit == null || limit <= 0 ? 20 : Math.min(limit, MAX_EVENT_LIMIT);
        List<RxEventDO> rows = platformDeviceId != null
                ? eventMapper.selectRecentByPlatformDeviceApp(platformDeviceId, appPackage, size)
                : eventMapper.selectRecentByDeviceApp(ingestDeviceId, appPackage, size);
        List<Map<String, Object>> list = new ArrayList<>(rows.size());
        for (RxEventDO ev : rows) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("eventId", ev.getEventId());
            item.put("eventTs", toEpochMilli(ev.getEventTs()));
            item.put("appName", ev.getAppName());
            item.put("appCategory", ev.getAppCategory());
            item.put("title", ev.getTitle());
            item.put("text", ev.getText());
            item.put("summary", ev.getSummary());
            item.put("severity", ev.getSeverity());
            list.add(item);
        }
        return list;
    }

    /**
     * 订阅范围内的未读消息列表（逐条，按时间倒序）。
     *
     * @param deviceIds  订阅里的设备 ID：平台 bigint 字符串或采集端 32 位 hex，空 = 不限设备
     * @param appPackage 包名，null = 不限应用
     * @param limit      条数上限，默认 100、最大 200；{@code total} 始终是完整未读数
     */
    public Map<String, Object> unreadMessages(Collection<String> deviceIds, String appPackage, Integer limit) {
        int size = limit == null || limit <= 0 ? DEFAULT_MESSAGE_LIMIT : Math.min(limit, MAX_MESSAGE_LIMIT);
        List<String> ingestDeviceIds = emptyToNull(resolveIngestDeviceIds(deviceIds));
        String appPackageFilter = StringUtils.hasText(appPackage) ? appPackage.trim() : null;
        List<RxEventDO> rows = eventMapper.selectUnreadMessages(ingestDeviceIds, appPackageFilter, size);
        long total = eventMapper.countUnreadMessages(ingestDeviceIds, appPackageFilter);

        List<Map<String, Object>> messages = new ArrayList<>(rows.size());
        for (RxEventDO ev : rows) {
            boolean bound = ev.getPlatformDeviceId() != null;
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("eventId", ev.getEventId());
            item.put("deviceId", bound ? String.valueOf(ev.getPlatformDeviceId()) : null);
            item.put("ingestDeviceId", bound ? null : ev.getDeviceId());
            item.put("bound", bound);
            item.put("appPackage", ev.getSourceApp());
            item.put("appName", ev.getAppName());
            item.put("title", ev.getTitle());
            item.put("text", ev.getText());
            item.put("summary", ev.getSummary());
            item.put("severity", ev.getSeverity());
            item.put("eventType", ev.getEventType());
            item.put("eventTs", toEpochMilli(ev.getEventTs()));
            messages.add(item);
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("total", total);
        body.put("limit", size);
        body.put("messages", messages);
        return body;
    }

    /**
     * 订阅里的设备 ID → 采集端 32 位 hex 集合。
     * <p>平台 bigint 走 {@code rx_device.platform_device_id} 映射（可能对应多个重装实例），
     * 非数字的按采集端 hex 原样保留。</p>
     */
    public List<String> resolveIngestDeviceIds(Collection<String> deviceIds) {
        List<String> result = new ArrayList<>();
        if (deviceIds == null || deviceIds.isEmpty()) {
            return result;
        }
        List<Long> platformDeviceIds = new ArrayList<>();
        for (String raw : deviceIds) {
            if (!StringUtils.hasText(raw)) {
                continue;
            }
            try {
                platformDeviceIds.add(Long.valueOf(raw.trim()));
            } catch (NumberFormatException e) {
                result.add(raw.trim());
            }
        }
        if (!platformDeviceIds.isEmpty()) {
            List<String> mapped = rxDeviceMapper.selectDeviceIdsByPlatformDeviceIds(platformDeviceIds);
            if (mapped != null) {
                result.addAll(mapped);
            }
        }
        return result.stream().distinct().toList();
    }

    private NotifyAlertSummaryResp.AppItem toAppItem(RxNotifyAlertStatDO row) {
        NotifyAlertSummaryResp.AppItem item = new NotifyAlertSummaryResp.AppItem();
        item.setAppPackage(row.getAppPackage());
        item.setAppName(StringUtils.hasText(row.getAppName()) ? row.getAppName() : row.getAppPackage());
        item.setAppCategory(row.getAppCategory());
        item.setUnreadCount(row.getUnreadCount());
        item.setTotalCount(row.getTotalCount());
        item.setLastEventAt(toEpochMilli(row.getLastEventAt()));
        item.setLastSummary(row.getLastSummary());
        item.setRevision(row.getRevision());
        return item;
    }

    private static Long toEpochMilli(LocalDateTime time) {
        return time == null ? null : time.toInstant(ZoneOffset.UTC).toEpochMilli();
    }

    private static <T> List<T> emptyToNull(List<T> list) {
        return list == null || list.isEmpty() ? null : list;
    }
}

package cn.callfans.ingest.server.service;

import cn.callfans.ingest.api.dto.req.NotifyEventDTO;
import cn.callfans.ingest.api.dto.req.NotifyEventsRequest;
import cn.callfans.ingest.api.dto.resp.IngestResponse;
import cn.callfans.ingest.api.dto.resp.RejectedItem;
import cn.callfans.ingest.api.enums.BodyQuality;
import cn.callfans.ingest.api.enums.ErrorCode;
import cn.callfans.ingest.api.enums.RejectReason;
import cn.callfans.ingest.server.config.IngestProperties;
import cn.callfans.ingest.server.dao.entity.RxBatchDO;
import cn.callfans.ingest.server.dao.entity.RxEventDO;
import cn.callfans.ingest.server.dao.mapper.RxBatchMapper;
import cn.callfans.ingest.server.dao.mapper.RxDeviceMapper;
import cn.callfans.ingest.server.dao.mapper.RxEventMapper;
import cn.callfans.ingest.server.event.NotifyEventsAcceptedEvent;
import cn.callfans.ingest.server.infra.IdHash;
import cn.callfans.ingest.server.infra.SensitiveMatcher;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;
import java.util.stream.Collectors;

import static cn.callfans.ingest.api.constant.IngestConstants.*;

/**
 * 通知事件批次上送 Service — 接收方核心业务
 *
 * <p>判定优先级（技术设计 §5.2）：
 *   结构非法(400 整批) > 批内重复 > 字段非法 > 过期 > 敏感 > 已存在(duplicates) > 入库</p>
 *
 * <p>幂等：batchId + fingerprint 唯一键抢占，同批次重复请求 → result_json 快照重放；
 * 同 batchId 指纹不同 → 409 IDEMPOTENCY_CONFLICT。</p>
 *
 * <p>恒等式：accepted + duplicates + rejected.size() == events.length</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IngestService {

    private final RxBatchMapper batchMapper;
    private final RxEventMapper eventMapper;
    private final RxDeviceMapper deviceMapper;
    private final ConfigService configService;
    private final SensitiveMatcher sensitiveMatcher;
    private final ObjectMapper objectMapper;
    private final ApplicationEventPublisher eventPublisher;

    /**
     * 处理上送批次 — 对外主入口
     *
     * @return IngestResponse；内部通过 RuntimeException 抛错（由 IngestExceptionHandler 转码）
     */
    @Transactional(rollbackFor = Exception.class)
    @DS("rx")
    public IngestResponse ingest(NotifyEventsRequest req, String sourceIp, String userAgent) {
        String batchId = req.getBatchId();
        List<NotifyEventDTO> events = req.getEvents();

        // ---- 1. 指纹计算 ----
        List<String> eventIds = events.stream().map(NotifyEventDTO::getEventId).collect(Collectors.toList());
        String fingerprint = IdHash.batchFingerprint(eventIds);

        // ---- 2. 幂等检查：同 batchId 已存在 ----
        RxBatchDO existingBatch = batchMapper.selectById(batchId);
        if (existingBatch != null) {
            if (!fingerprint.equals(existingBatch.getFingerprint())) {
                // 同 batchId 指纹不同 → 客户端重试时变更了 body → 409
                log.warn("[IngestService] batchId={} 指纹冲突：已存={} 新={}",
                        batchId, existingBatch.getFingerprint(), fingerprint);
                throw new RuntimeException(ErrorCode.IDEMPOTENCY_CONFLICT.getCode());
            }
            // 同批次同指纹 → 重放快照
            log.info("[IngestService] batchId={} 幂等重放", batchId);
            return replay(existingBatch);
        }

        // 2b. 指纹幂等：同设备同指纹（不同 batchId）也视为重复上送 → 重放原批次快照
        RxBatchDO sameFingerprintBatch = batchMapper.selectByFingerprint(req.getDeviceId(), fingerprint);
        if (sameFingerprintBatch != null) {
            log.info("[IngestService] device={} fingerprint={} 指纹幂等重放，原批次={}",
                    req.getDeviceId(), fingerprint, sameFingerprintBatch.getBatchId());
            return replay(sameFingerprintBatch);
        }

        // ---- 3. 逐条校验 + 判定 ----
        int accepted = 0;
        int duplicates = 0;
        List<RejectedItem> rejectedItems = new ArrayList<>();
        List<RxEventDO> toInsert = new ArrayList<>();
        int sensitiveHits = 0;
        int fieldIllegal = 0;
        int expired = 0;
        boolean batchDupHit = false;

        // 3a. 批内 eventId 重复快速检测
        Map<String, Integer> idFirstIdx = new HashMap<>();
        List<String> batchDupIds = new ArrayList<>();
        for (int i = 0; i < events.size(); i++) {
            String eid = events.get(i).getEventId();
            if (eid == null) {
                rejectedItems.add(new RejectedItem(i, null, RejectReason.INVALID_FIELD, "eventId 不能为空"));
                fieldIllegal++;
                continue;
            }
            Integer prevIdx = idFirstIdx.put(eid, i);
            if (prevIdx != null) {
                // 第 i 条和第 prevIdx 条 eventId 重复
                rejectedItems.add(new RejectedItem(i, eid, RejectReason.DUPLICATE_IN_BATCH,
                        String.format("与 batch 第 %d 条 eventId 重复", prevIdx)));
                batchDupHit = true;
            }
        }
        // 已在 rejectedItems 中的重复项，不参与后续入库判定

        // 3b. 批量查询哪些 eventId 已在 DB（duplicates 判定）
        Set<String> alreadyKnown = new HashSet<>(eventMapper.findExistingEventIds(eventIds));

        // 3c. 逐条过审
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        long nowEpochMs = System.currentTimeMillis();
        for (int i = 0; i < events.size(); i++) {
            NotifyEventDTO e = events.get(i);
            String eid = e.getEventId();

            // 已被标记批内重复的跳过
            if (isAlreadyRejected(rejectedItems, i)) {
                continue;
            }

            // 字段合法性
            if (eid == null || !eid.matches(EVENT_ID_REGEX)) {
                rejectedItems.add(new RejectedItem(i, eid, RejectReason.INVALID_FIELD, "eventId 必须为 64 位小写 hex"));
                fieldIllegal++;
                continue;
            }
            if (e.getTimestamp() == null || e.getTimestamp() < 0) {
                rejectedItems.add(new RejectedItem(i, eid, RejectReason.INVALID_FIELD, "timestamp 必须为正整数"));
                fieldIllegal++;
                continue;
            }

            // 过期判定
            long diff = Math.abs(nowEpochMs - e.getTimestamp());
            if (diff > EVENT_EXPIRE_SECONDS * 1000L) {
                rejectedItems.add(new RejectedItem(i, eid, RejectReason.EVENT_EXPIRED,
                        String.format("timestamp 距当前 %d 秒超过 7 天", diff / 1000)));
                expired++;
                continue;
            }

            // 敏感词检测
            List<String> hits = sensitiveMatcher.findHitsInFields(
                    e.getTitle(), e.getText(), e.getBigText(), jsonToString(e.getMessages()));
            if (!hits.isEmpty()) {
                rejectedItems.add(new RejectedItem(i, eid, RejectReason.SENSITIVE_REJECTED,
                        "命中敏感词: " + String.join(", ", hits)));
                sensitiveHits++;
                continue;
            }

            // duplicates 判定
            if (alreadyKnown.contains(eid)) {
                duplicates++;
                continue;
            }

            // 通过全部校验 → 待入库
            toInsert.add(buildEvent(e, req.getDeviceId(), batchId, now));
        }

        // ---- 4. 入库 rx_event（批量） ----
        List<RxEventDO> inserted = new ArrayList<>(toInsert.size());
        for (RxEventDO ev : toInsert) {
            try {
                eventMapper.insert(ev);
                accepted++;
                inserted.add(ev);
            } catch (DuplicateKeyException dke) {
                // 并发撞唯一键（极低概率）— 重查是否已存在
                duplicates++;
            }
        }

        // ---- 5. 入库 rx_batch ----
        BodyQuality quality = assessQuality(accepted, duplicates, rejectedItems.size(),
                sensitiveHits, fieldIllegal, expired, batchDupHit);

        RxBatchDO batch = new RxBatchDO();
        batch.setBatchId(batchId);
        batch.setDeviceId(req.getDeviceId());
        batch.setFingerprint(fingerprint);
        batch.setSchemaVersion(req.getSchemaVersion() != null ? req.getSchemaVersion() : SCHEMA_VERSION);
        batch.setBatchCreatedAt(req.getBatchCreatedAt() != null
                ? LocalDateTime.ofInstant(Instant.ofEpochMilli(req.getBatchCreatedAt()), ZoneOffset.UTC)
                : now);
        batch.setReceivedAt(now);
        batch.setEventCount(events.size());
        batch.setAcceptedCount(accepted);
        batch.setDuplicateCount(duplicates);
        batch.setRejectedCount(rejectedItems.size());
        batch.setBodyQuality(quality.name());
        String requestSnippet = null;
        try {
            requestSnippet = truncate(objectMapper.writeValueAsString(req), 1024);
        } catch (JsonProcessingException ignored) {
            log.debug("[IngestService] requestSnippet 序列化失败");
        }
        batch.setRequestSnippet(requestSnippet);
        // 先不写 resultJson，入库成功后再 update
        try {
            batchMapper.insert(batch);
        } catch (DuplicateKeyException dke) {
            // 幂等并发抢占（PK 或 uk_device_fingerprint 撞键）— 重放已存在批次
            existingBatch = batchMapper.selectById(batchId);
            if (existingBatch == null) {
                existingBatch = batchMapper.selectByFingerprint(req.getDeviceId(), fingerprint);
            }
            if (existingBatch != null) {
                return replay(existingBatch);
            }
            throw dke;
        }

        // ---- 6. 更新 device 统计 + 写入快照 ----
        deviceMapper.touchIngest(req.getDeviceId(), sourceIp, userAgent, accepted);
        if (rejectedItems.size() > 0) {
            deviceMapper.addRejectedCount(req.getDeviceId(), rejectedItems.size());
        }

        // ---- 7. 未读统计旁路（事务提交后异步执行，失败不影响上送） ----
        if (!inserted.isEmpty()) {
            eventPublisher.publishEvent(new NotifyEventsAcceptedEvent(req.getDeviceId(), sourceIp, inserted));
        }

        // 构建响应 + 写快照
        IngestResponse resp = buildResponse(batchId, accepted, duplicates, rejectedItems, quality);
        try {
            batch.setResultJson(objectMapper.writeValueAsString(resp));
            batchMapper.updateById(batch);
        } catch (JsonProcessingException e) {
            log.warn("[IngestService] resultJson 序列化失败: {}", e.getMessage());
        }

        log.info("[IngestService] device={} batch={} accepted={} dup={} rejected={} quality={}",
                req.getDeviceId(), batchId, accepted, duplicates, rejectedItems.size(), quality);

        return resp;
    }

    // ========== 内部工具方法 ==========

    private boolean isAlreadyRejected(List<RejectedItem> items, int idx) {
        for (RejectedItem r : items) {
            if (idx == r.getIndex()) return true;
        }
        return false;
    }

    private RxEventDO buildEvent(NotifyEventDTO e, String deviceId, String batchId, LocalDateTime now) {
        RxEventDO ev = new RxEventDO();
        ev.setEventId(e.getEventId());
        ev.setDeviceId(deviceId);
        ev.setBatchId(batchId);
        ev.setEventTs(LocalDateTime.ofInstant(Instant.ofEpochMilli(e.getTimestamp()), ZoneOffset.UTC));
        ev.setCapturedAt(e.getCapturedAt() != null && e.getCapturedAt() > 0
                ? LocalDateTime.ofInstant(Instant.ofEpochMilli(e.getCapturedAt()), ZoneOffset.UTC)
                : ev.getEventTs());
        ev.setSource(normalizeSource(e.getSource()));
        ev.setEventType(e.getEventType());
        ev.setSeverity(e.getSeverity());
        ev.setSummary(truncate(firstNonBlank(e.getSummary(), deriveSummary(e)), 200));
        ev.setSourceApp(truncate(firstNonBlank(e.getSourceApp(), e.getPackageName()), 128));
        ev.setAppName(truncate(e.getAppName(), 64));
        ev.setAppCategory(truncate(e.getAppCategory(), 32));
        ev.setNotificationKey(truncate(e.getNotificationKey(), 255));
        ev.setChannelId(truncate(e.getChannelId(), 128));
        ev.setConversationTitle(truncate(e.getConversationTitle(), 128));
        ev.setBodyQuality(truncate(e.getBodyQuality(), 16));
        ev.setSeq(e.getSeq());
        ev.setIsGroupSummary(Boolean.TRUE.equals(e.getIsGroupSummary()));
        ev.setIsOngoing(Boolean.TRUE.equals(e.getIsOngoing()));
        ev.setSensitive(Boolean.TRUE.equals(e.getSensitive()));
        ev.setTitle(e.getTitle());
        ev.setText(e.getText());
        ev.setBigText(e.getBigText());
        ev.setMessages(jsonToString(e.getMessages()));
        ev.setSubText(e.getSubText());
        ev.setForegroundApp(e.getForegroundApp());
        ev.setScreenState(e.getScreenState());
        ev.setNetworkType(e.getNetworkType());
        ev.setBatteryPercent(e.getBatteryPercent());
        ev.setCaptureLatencyMs(e.getCaptureLatencyMs());
        try {
            ev.setTags(e.getTags() != null ? objectMapper.writeValueAsString(e.getTags()) : null);
        } catch (JsonProcessingException ex) {
            ev.setTags(null);
        }
        ev.setEncrypted(false); // v0.2 先明文字段，AES 二期恢复
        ev.setCreatedAt(now);
        return ev;
    }

    private BodyQuality assessQuality(int accepted, int duplicates, int rejected,
                                      int sensitive, int fieldIllegal, int expired, boolean batchDupHit) {
        int total = accepted + duplicates + rejected;
        if (sensitive > 0 || total > 0 && fieldIllegal * 2 >= total) return BodyQuality.HIGH;
        if (batchDupHit || rejected > 0 && sensitive == 0) return BodyQuality.MEDIUM;
        if (duplicates > 0 || expired > 0) return BodyQuality.LOW_RISK;
        return BodyQuality.CLEAN;
    }

    private IngestResponse buildResponse(String batchId, int accepted, int duplicates,
                                         List<RejectedItem> rejectedItems, BodyQuality quality) {
        return IngestResponse.builder()
                .schemaVersion(SCHEMA_VERSION)
                .batchId(batchId)
                .processedAt(Instant.now())
                .accepted(accepted)
                .duplicates(duplicates)
                .rejected(rejectedItems.isEmpty() ? null : rejectedItems)
                .bodyQuality(quality)
                .configVersion(configService.getCurrentConfigVersion())
                .build();
    }

    private IngestResponse replay(RxBatchDO batch) {
        if (batch.getResultJson() != null) {
            try {
                return objectMapper.readValue(batch.getResultJson(), IngestResponse.class);
            } catch (Exception e) {
                log.warn("[IngestService] batch={} resultJson 反序列化失败，重建响应", batch.getBatchId());
            }
        }
        // 兜底重建（rejected 丢失）
        return IngestResponse.builder()
                .schemaVersion(SCHEMA_VERSION)
                .batchId(batch.getBatchId())
                .processedAt(Instant.now())
                .accepted(batch.getAcceptedCount())
                .duplicates(batch.getDuplicateCount())
                .bodyQuality(BodyQuality.valueOf(batch.getBodyQuality() != null ? batch.getBodyQuality() : "CLEAN"))
                .configVersion(configService.getCurrentConfigVersion())
                .build();
    }

    private String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() <= max ? s : s.substring(0, max);
    }

    /** 客户端 messages 为数组节点，落库时统一转为 JSON 字符串。 */
    private String jsonToString(com.fasterxml.jackson.databind.JsonNode node) {
        if (node == null || node.isNull()) return null;
        return node.isTextual() ? node.asText() : node.toString();
    }

    private String firstNonBlank(String first, String second) {
        return first != null && !first.isBlank() ? first : second;
    }

    /**
     * 客户端未上报 summary 时按「会话/标题: 正文」派生，保证 rx_event.summary 与
     * rx_notify_alert_stat.last_summary 不会对新数据恒为空。
     *
     * <p>正文优先 bigText → text → messages[].text；都为空时回落标题。</p>
     */
    private String deriveSummary(NotifyEventDTO e) {
        String head = firstNonBlank(e.getConversationTitle(), e.getTitle());
        String body = firstNonBlank(e.getBigText(), e.getText());
        if (body == null || body.isBlank()) {
            body = firstMessageText(e.getMessages());
        }
        if (body == null || body.isBlank()) {
            return head;
        }
        if (head == null || head.isBlank()) {
            return body;
        }
        return head + ": " + body;
    }

    /** 从 messages 数组里取第一个非空 text。 */
    private String firstMessageText(com.fasterxml.jackson.databind.JsonNode messages) {
        if (messages == null || !messages.isArray() || messages.isEmpty()) {
            return null;
        }
        for (com.fasterxml.jackson.databind.JsonNode node : messages) {
            String text = node.path("text").asText(null);
            if (text != null && !text.isBlank()) {
                return text;
            }
        }
        return null;
    }

    /** 客户端 source 枚举（NLS/ACCESSIBILITY）归一化为服务端契约取值。 */
    private String normalizeSource(String source) {
        if (source == null || source.isBlank()) return null;
        String upper = source.trim().toUpperCase(Locale.ROOT);
        switch (upper) {
            case "NLS":
                return "notification_listener";
            case "ACCESSIBILITY":
                return "accessibility";
            case "MEDIA_PROJECTION":
                return "media_projection";
            case "NOTIFICATION_LISTENER":
            case "OTHER":
                return upper.toLowerCase(Locale.ROOT);
            default:
                String lower = source.trim().toLowerCase(Locale.ROOT);
                return "notification_listener".equals(lower) || "accessibility".equals(lower)
                        || "media_projection".equals(lower) ? lower : "other";
        }
    }
}

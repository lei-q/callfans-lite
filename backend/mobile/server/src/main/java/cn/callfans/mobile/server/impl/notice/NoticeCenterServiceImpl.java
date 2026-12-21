package cn.callfans.mobile.server.impl.notice;

import cn.callfans.commons.config.DB;
import cn.callfans.mobile.api.entities.NoticeCenterDO;
import cn.callfans.mobile.api.entities.NoticeEventDO;
import cn.callfans.mobile.api.entities.NoticeRecipientDO;
import cn.callfans.mobile.api.entities.SystemNotify;
import cn.callfans.mobile.api.enums.MessageState;
import cn.callfans.mobile.api.enums.MessageType;
import cn.callfans.mobile.api.enums.NotifyType;
import cn.callfans.mobile.api.service.notice.INoticeCenterService;
import cn.callfans.mobile.server.impl.notify.NotifyPublisher;
import cn.callfans.mobile.api.service.notice.param.NoticePageParam;
import cn.callfans.mobile.api.service.notice.param.NoticeReportParam;
import cn.callfans.mobile.api.service.notice.vo.NoticeItemVO;
import cn.callfans.mobile.api.service.notice.vo.NoticePageVO;
import cn.callfans.mobile.server.impl.notice.mapper.NoticeCenterMapper;
import cn.callfans.mobile.server.impl.notice.mapper.NoticeEventMapper;
import cn.callfans.mobile.server.impl.notice.mapper.NoticeRecipientMapper;
import cn.callfans.mobile.server.impl.notify.mapper.SystemNotifyMapper;
import com.alibaba.fastjson.JSON;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import jakarta.annotation.Resource;
import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 站内通知中心 S1：通知主体 + 收件人 + 事件幂等。
 *
 * <p>本版负责单对象聚合、分页、角标、已读、忽略；批次提升和多角色权限解析在后续 S3 接入。</p>
 */
@Service
@DS(DB.CS)
@Transactional(rollbackFor = Exception.class)
public class NoticeCenterServiceImpl implements INoticeCenterService {

    private static final org.slf4j.Logger logger = org.slf4j.LoggerFactory.getLogger(NoticeCenterServiceImpl.class);

    private static final String STATUS_ACTIVE = "ACTIVE";
    private static final String STATUS_RESOLVED = "RESOLVED";
    private static final String STATUS_IGNORED = "IGNORED";
    private static final String SECTION_PENDING = "PENDING";
    private static final String SECTION_WATCH = "WATCH";
    private static final String SECTION_AUTO = "AUTO";
    private static final Set<String> ONE_TIME_TYPES = Set.of("N6", "N7", "N8");

    @Resource
    private NoticeCenterMapper noticeCenterMapper;

    @Resource
    private NoticeRecipientMapper noticeRecipientMapper;

    @Resource
    private NoticeEventMapper noticeEventMapper;

    @Resource
    private NoticeRecipientResolver recipientResolver;

    @Resource
    private NotifyPublisher notifyPublisher;

    @Resource
    private SystemNotifyMapper systemNotifyMapper;

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Override
    public void reconcile(NoticeReportParam param) {
        String key = resolveAggregationKey(param);
        boolean active = noticeCenterMapper.exists(new LambdaQueryWrapper<NoticeCenterDO>()
                .eq(NoticeCenterDO::getAggregationKey, key)
                .eq(NoticeCenterDO::getStatus, STATUS_ACTIVE)
                .isNull(NoticeCenterDO::getMergedIntoId));
        if (!active && StringUtils.isNotBlank(param.getBizId()) && StringUtils.isNotBlank(param.getReasonCode())) {
            String prefix = "BATCH:" + param.getNoticeType() + ":" + param.getReasonCode() + ":";
            active = noticeCenterMapper.selectList(new LambdaQueryWrapper<NoticeCenterDO>()
                            .select(NoticeCenterDO::getBizIds)
                            .likeRight(NoticeCenterDO::getAggregationKey, prefix)
                            .eq(NoticeCenterDO::getStatus, STATUS_ACTIVE)
                            .isNull(NoticeCenterDO::getMergedIntoId)).stream()
                    .anyMatch(batch -> parseStringList(batch.getBizIds()).contains(param.getBizId()));
        }
        if (active != "resolve".equalsIgnoreCase(param.getPhase())) return;
        report(param);
    }

    @Override
    public void report(NoticeReportParam param) {
        if (param == null || StringUtils.isBlank(param.getNoticeType())) {
            throw new IllegalArgumentException("noticeType 不能为空");
        }
        // 兼容文档的 N1_ACCOUNT_LOGGED_OUT 形式，内部统一存 N1..N9
        String rawType = param.getNoticeType();
        if (rawType.contains("_")) {
            param.setNoticeType(rawType.substring(0, rawType.indexOf('_')));
        }
        String eventId = StringUtils.defaultIfBlank(param.getEventId(), IdWorker.getIdStr());
        String phase = StringUtils.defaultIfBlank(param.getPhase(), "open").toLowerCase();
        long eventRowId = IdWorker.getId();
        int inserted = noticeEventMapper.insertIgnore(
                eventRowId,
                eventId,
                param.getNoticeType(),
                phase,
                JSON.toJSONString(param),
                toTime(param.getOccurredAt())
        );
        if (inserted == 0) {
            return;
        }

        String aggregationKey = resolveAggregationKey(param);
        if ("resolve".equals(phase)) {
            resolve(param, aggregationKey);
            return;
        }
        open(param, aggregationKey);
    }

    private void open(NoticeReportParam param, String aggregationKey) {
        LocalDateTime now = LocalDateTime.now();
        List<String> bizIds = new ArrayList<>();
        if (param.getBizIds() != null && !param.getBizIds().isEmpty()) {
            param.getBizIds().stream()
                    .filter(StringUtils::isNotBlank)
                    .forEach(bizIds::add);
        } else if (StringUtils.isNotBlank(param.getBizId())) {
            bizIds.add(param.getBizId());
        }

        if (ONE_TIME_TYPES.contains(param.getNoticeType())) {
            openSingle(param, aggregationKey, now, bizIds);
            return;
        }

        // 同一类型 + 同原因的 ACTIVE 批次已存在：直接并入，不再新建。
        // 注意不能按精确 batchKey 匹配：batchKey 含小时/日期后缀，跨小时后会匹配不到旧卡，
        // 于是同一批欠费对象被反复建成新的 ACTIVE 批次卡，成员重叠且数量无上限增长。
        String batchKey = batchKey(param, now);
        String batchPrefix = "BATCH:" + param.getNoticeType() + ":" + StringUtils.defaultIfBlank(param.getReasonCode(), "GENERAL") + ":";
        NoticeCenterDO batch = noticeCenterMapper.selectOne(new LambdaQueryWrapper<NoticeCenterDO>()
                .likeRight(NoticeCenterDO::getAggregationKey, batchPrefix)
                .eq(NoticeCenterDO::getStatus, STATUS_ACTIVE)
                .isNull(NoticeCenterDO::getMergedIntoId)
                .orderByDesc(NoticeCenterDO::getId)
                .last("LIMIT 1"));
        if (batch != null) {
            mergeNotice(batch, param, bizIds, now);
            upsertTargets(batch.getId(), param, bizIds, now);
            pushNotice(batch, param);
            return;
        }

        // 文档：N3 按「账号×脚本 24h」聚合、批量阈值 5；其余类型阈值 3、窗口 1h
        boolean n3 = "N3".equalsIgnoreCase(param.getNoticeType());
        // N2 文档要求同供应商/同网段 ≥5 才升批次；其余类型阈值 3
        boolean n2 = "N2".equalsIgnoreCase(param.getNoticeType());
        int threshold = (n3 || n2) ? 5 : 3;
        int windowHours = n3 ? 24 : 1;
        List<NoticeCenterDO> siblings = noticeCenterMapper.selectList(new LambdaQueryWrapper<NoticeCenterDO>()
                .eq(NoticeCenterDO::getNoticeType, param.getNoticeType())
                .eq(StringUtils.isNotBlank(param.getReasonCode()), NoticeCenterDO::getReasonCode, param.getReasonCode())
                .eq(NoticeCenterDO::getStatus, STATUS_ACTIVE)
                .isNull(NoticeCenterDO::getMergedIntoId)
                .ne(NoticeCenterDO::getAggregationKey, aggregationKey)
                .ge(NoticeCenterDO::getFirstAt, now.minusHours(windowHours))
                .last("LIMIT 20"));
        if (siblings.size() >= threshold - 1) {
            createBatch(param, aggregationKey, batchKey, now, siblings, bizIds);
            return;
        }

        openSingle(param, aggregationKey, now, bizIds);
    }

    private void openSingle(NoticeReportParam param, String aggregationKey, LocalDateTime now, List<String> bizIds) {
        NoticeCenterDO notice = noticeCenterMapper.selectOne(new LambdaQueryWrapper<NoticeCenterDO>()
                .eq(NoticeCenterDO::getAggregationKey, aggregationKey)
                .eq(NoticeCenterDO::getStatus, STATUS_ACTIVE)
                .isNull(NoticeCenterDO::getMergedIntoId)
                .last("LIMIT 1"));

        if (notice == null) {
            notice = buildNotice(param, aggregationKey, now, bizIds, 1);
            try {
                noticeCenterMapper.insert(notice);
            } catch (DuplicateKeyException e) {
                // 并发下另一个请求已插入同一 active_flag，回退为合并
                notice = noticeCenterMapper.selectOne(new LambdaQueryWrapper<NoticeCenterDO>()
                        .eq(NoticeCenterDO::getAggregationKey, aggregationKey)
                        .eq(NoticeCenterDO::getStatus, STATUS_ACTIVE)
                        .isNull(NoticeCenterDO::getMergedIntoId)
                        .last("LIMIT 1"));
                if (notice == null) {
                    // 历史脏数据：RESOLVED/IGNORED 行仍占着 active_flag（updateById 默认跳过 null），
                    // 清掉后重试插入，避免 N4 等扫描永远 DuplicateKey。
                    noticeCenterMapper.update(null, new LambdaUpdateWrapper<NoticeCenterDO>()
                            .eq(NoticeCenterDO::getActiveFlag, aggregationKey)
                            .ne(NoticeCenterDO::getStatus, STATUS_ACTIVE)
                            .set(NoticeCenterDO::getActiveFlag, null)
                            .set(NoticeCenterDO::getUpdateTime, now));
                    notice = buildNotice(param, aggregationKey, now, bizIds, 1);
                    noticeCenterMapper.insert(notice);
                } else {
                    mergeNotice(notice, param, bizIds, now);
                }
            }
        } else {
            mergeNotice(notice, param, bizIds, now);
        }

        upsertTargets(notice.getId(), param, bizIds, now);
        pushNotice(notice, param);
    }

    private void resolve(NoticeReportParam param, String aggregationKey) {
        NoticeCenterDO notice = noticeCenterMapper.selectOne(new LambdaQueryWrapper<NoticeCenterDO>()
                .eq(NoticeCenterDO::getAggregationKey, aggregationKey)
                .eq(NoticeCenterDO::getStatus, STATUS_ACTIVE)
                .orderByDesc(NoticeCenterDO::getId)
                .last("LIMIT 1"));
        if (notice == null) {
            // 批次中的对象不一定有自己的单卡记录，按 bizId 找到所属批次
            if (StringUtils.isNotBlank(param.getBizId())) {
                List<NoticeCenterDO> active = noticeCenterMapper.selectList(
                        new LambdaQueryWrapper<NoticeCenterDO>()
                                .eq(NoticeCenterDO::getNoticeType, param.getNoticeType())
                                .eq(StringUtils.isNotBlank(param.getReasonCode()),
                                        NoticeCenterDO::getReasonCode, param.getReasonCode())
                                .eq(NoticeCenterDO::getStatus, STATUS_ACTIVE)
                                .isNull(NoticeCenterDO::getMergedIntoId));
                for (NoticeCenterDO candidate : active) {
                    if (parseStringList(candidate.getBizIds()).contains(param.getBizId())) {
                        resolveFromBatch(param, candidate.getId());
                    }
                }
            }
            return;
        }

        if (notice.getMergedIntoId() != null) {
            resolveFromBatch(param, notice.getMergedIntoId());
            return;
        }
        if ((isBatchKey(aggregationKey) && StringUtils.isNotBlank(param.getBizId()))
                || (StringUtils.startsWith(aggregationKey, "N1:device:") && "account".equals(param.getBizType()))) {
            resolveFromBatch(param, notice.getId());
            return;
        }
        resolveNotice(notice, param);
    }

    private void createBatch(NoticeReportParam param, String currentKey, String batchKey,
                             LocalDateTime now, List<NoticeCenterDO> siblings, List<String> currentBizIds) {
        List<NoticeCenterDO> singles = new ArrayList<>(siblings);
        NoticeCenterDO current = noticeCenterMapper.selectOne(new LambdaQueryWrapper<NoticeCenterDO>()
                .eq(NoticeCenterDO::getAggregationKey, currentKey)
                .eq(NoticeCenterDO::getStatus, STATUS_ACTIVE)
                .isNull(NoticeCenterDO::getMergedIntoId)
                .last("LIMIT 1"));
        if (current != null) singles.add(current);

        Set<String> allBizIds = new LinkedHashSet<>(currentBizIds);
        int occurrences = 1;
        LocalDateTime firstAt = now;
        for (NoticeCenterDO single : singles) {
            allBizIds.addAll(parseStringList(single.getBizIds()));
            occurrences += single.getOccurrenceCount() == null ? 1 : single.getOccurrenceCount();
            if (single.getFirstAt() != null && single.getFirstAt().isBefore(firstAt)) {
                firstAt = single.getFirstAt();
            }
        }

        NoticeCenterDO batch = buildNotice(param, batchKey, now, new ArrayList<>(allBizIds), occurrences);
        batch.setFirstAt(firstAt);
        batch.setImpactText(batchImpactText(param, allBizIds.size(), false, occurrences));
        String batchTitle = batchTitle(param, allBizIds.size());
        if (StringUtils.isNotBlank(batchTitle)) {
            batch.setTitle(batchTitle);
        }
        noticeCenterMapper.insert(batch);

        for (NoticeCenterDO single : singles) {
            List<NoticeRecipientDO> recipients = noticeRecipientMapper.selectList(
                    new LambdaQueryWrapper<NoticeRecipientDO>()
                            .eq(NoticeRecipientDO::getNoticeId, single.getId()));
            for (NoticeRecipientDO recipient : recipients) {
                if (Integer.valueOf(1).equals(recipient.getIgnoredFlag())) continue;
                List<String> memberIds = parseStringList(single.getBizIds());
                List<String> visibleIds = parseStringList(recipient.getVisibleBizIds());
                if (!visibleIds.isEmpty()) memberIds.retainAll(visibleIds);
                upsertRecipient(batch.getId(), recipient.getUserId(),
                        Integer.valueOf(1).equals(recipient.getBadgeFlag()) ? 1 : 0,
                        memberIds, now);
            }
            single.setStatus(STATUS_RESOLVED);
            single.setMergedIntoId(batch.getId());
            single.setResolvedAt(now);
            single.setUpdateTime(now);
            // active_flag 必须用 UpdateWrapper 显式置 null，不能依赖 updateById（默认跳过 null）
            noticeCenterMapper.update(null, new LambdaUpdateWrapper<NoticeCenterDO>()
                    .eq(NoticeCenterDO::getId, single.getId())
                    .set(NoticeCenterDO::getStatus, STATUS_RESOLVED)
                    .set(NoticeCenterDO::getActiveFlag, null)
                    .set(NoticeCenterDO::getMergedIntoId, batch.getId())
                    .set(NoticeCenterDO::getResolvedAt, now)
                    .set(NoticeCenterDO::getUpdateTime, now));
            noticeRecipientMapper.update(null, new LambdaUpdateWrapper<NoticeRecipientDO>()
                    .eq(NoticeRecipientDO::getNoticeId, single.getId())
                    .set(NoticeRecipientDO::getBadgeFlag, 0)
                    .set(NoticeRecipientDO::getUpdateTime, now));
        }
        upsertTargets(batch.getId(), param, currentBizIds, now);
        pushNotice(batch, param);
    }

    /**
     * 站内通知中心 -> 统一通知通道（mobile_system_notify + /ws/notify）。
     *
     * <p>必须先落库再广播。只广播不落库会让三条链路同时断掉：
     * <ul>
     *   <li>用户离线时消息直接丢失（Redis Pub/Sub 无订阅者即丢弃）；</li>
     *   <li>用户重连时 pullUndeliveredAndPush 从库里补，查不到这条；</li>
     *   <li>客户端回 ACK 时 acknowledge(msgId) 更新不到任何行，delivered 永远是 0。</li>
     * </ul>
     */
    private void pushNotice(NoticeCenterDO notice, NoticeReportParam param) {
        List<NoticeRecipientDO> recipients = noticeRecipientMapper.selectList(new LambdaQueryWrapper<NoticeRecipientDO>()
                .eq(NoticeRecipientDO::getNoticeId, notice.getId()).eq(NoticeRecipientDO::getIgnoredFlag, 0));
        for (NoticeRecipientDO recipient : recipients) {
            String userId = recipient.getUserId();
            NoticeItemVO item = toVO(notice, recipient);
            if (!allowPush(notice, param, userId, item != null)) continue;
            boolean invalidateOnly = NoticeRecipientResolver.ASSIGNED_ASSET_TYPES.contains(StringUtils.defaultString(notice.getBizType()))
                    && !recipientResolver.isSystemAdmin(userId);
            // 收件人当前看不到资产明细时仍要推一条“通知已更新”，否则实时通道会静默丢事件
            String title = item == null || invalidateOnly ? "通知已更新" : item.getTitle();
            String impact = item == null || invalidateOnly ? null : item.getImpactText();
            String action = item == null || invalidateOnly
                    ? "请打开通知中心查看"
                    : StringUtils.defaultIfBlank(item.getActionText(),
                    StringUtils.defaultIfBlank(item.getTitle(), "有一条新的待处理事项"));
            SystemNotify frame = new SystemNotify();
            // 先分配 notifyId 再派生 msgId，让 ACK / 补偿 / 去重三者锚点一致
            frame.setNotifyId(IdWorker.getId());
            frame.setNotifyUser(userId);
            frame.setMessageTitle(title);
            frame.setMessageDesc(impact);
            frame.setMessageContent(action);
            frame.setMessageState(MessageState.UNREAD);
            frame.setMessageType(MessageType.SYSTEM);
            frame.setNotifyType(NotifyType.LOCALHOST);
            frame.setDelivered(0);
            frame.setPushTime(new Date());
            frame.ensureMsgId();
            Map<String, Object> payload = new HashMap<>();
            payload.put("frameType", "noticeCenter");
            if (item != null) {
                payload.put("noticeId", item.getId());
                payload.put("section", item.getSection());
            }
            frame.setPayloadJson(JSON.toJSONString(payload));
            boolean persisted = true;
            try {
                // 必须先落库：否则离线消息丢失、重连补偿查不到、ACK 更新不到行
                systemNotifyMapper.insert(frame);
            } catch (Exception e) {
                persisted = false;
                logger.warn("通知中心落库失败，仅广播, noticeId={}, userId={}", notice.getId(), userId, e);
            }
            // 事务内广播会让前端收到帧后立刻拉列表却查不到数据（事务未提交），
            // 表现为 N3 等实时通知要等轮询才出现，因此提交后再推。
            broadcastAfterCommit(frame, persisted);
        }
    }

    private boolean allowPush(NoticeCenterDO notice, NoticeReportParam param, String userId, boolean visible) {
        if ("resolve".equalsIgnoreCase(param.getPhase())) return true;
        String prefix = visible ? "notice:push:" : "notice:refresh:";
        String key = prefix + notice.getId() + ":" + userId + ":" + notice.getLevel();
        try {
            return Boolean.TRUE.equals(stringRedisTemplate.opsForValue().setIfAbsent(key, "1", Duration.ofHours(24)));
        } catch (Exception e) {
            logger.warn("通知推送冷却检查失败, noticeId={}", notice.getId(), e);
            return true;
        }
    }

    /**
     * 事务提交后再广播；无事务（如定时任务直调）时立即广播。
     *
     * @param frame     待推送帧
     * @param persisted 是否已成功落库（未落库时仍推送，保证在线用户至少看到）
     */
    private void broadcastAfterCommit(SystemNotify frame, boolean persisted) {
        Runnable push = () -> notifyPublisher.broadcastOne(frame);
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager
                    .registerSynchronization(new org.springframework.transaction.support.TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            push.run();
                        }
                    });
        } else {
            push.run();
        }
    }

    private NoticeCenterDO buildNotice(NoticeReportParam param, String key, LocalDateTime now,
                                       List<String> bizIds, int occurrence) {
        return new NoticeCenterDO()
                .setNoticeType(param.getNoticeType())
                .setStage(param.getStage() == null ? 3 : param.getStage())
                .setLevel(StringUtils.defaultIfBlank(param.getLevel(), "AMBER"))
                .setStatus(STATUS_ACTIVE)
                .setAggregationKey(key)
                .setActiveFlag(key)
                .setTitle(StringUtils.defaultIfBlank(param.getTitle(), "有一条新的待处理事项"))
                .setImpactText(param.getImpactText())
                .setActionText(param.getActionText())
                .setBizType(param.getBizType())
                .setBizIds(JSON.toJSONString(bizIds))
                .setBizLink(param.getBizLink())
                .setFilterPayload(param.getFilterPayload() == null ? null : JSON.toJSONString(param.getFilterPayload()))
                .setReasonCode(param.getReasonCode())
                .setInternalDetail(param.getInternalDetail())
                .setOccurrenceCount(occurrence)
                .setFirstAt(now)
                .setLastAt(now)
                .setCreateTime(now)
                .setUpdateTime(now)
                .setDeleted(0);
    }

    private void mergeNotice(NoticeCenterDO notice, NoticeReportParam param, List<String> bizIds, LocalDateTime now) {
        Set<String> merged = new LinkedHashSet<>(parseStringList(notice.getBizIds()));
        if (StringUtils.startsWith(notice.getAggregationKey(), "N1:device:")
                && "device".equals(notice.getBizType()) && "account".equals(param.getBizType())) {
            merged.clear(); // 旧设备卡的对象是设备 ID，新卡的对象统一为账号 ID。
            notice.setBizType("account");
        }
        merged.addAll(bizIds);
        notice.setBizIds(JSON.toJSONString(new ArrayList<>(merged)));
        notice.setOccurrenceCount((notice.getOccurrenceCount() == null ? 0 : notice.getOccurrenceCount()) + 1);
        notice.setLastAt(now);
        notice.setUpdateTime(now);
        if (StringUtils.isNotBlank(param.getLevel()) && levelWeight(param.getLevel()) < levelWeight(notice.getLevel())) {
            notice.setLevel(param.getLevel());
        }
        if (isBatchKey(notice.getAggregationKey())) {
            String batchTitle = batchTitle(param, merged.size());
            if (StringUtils.isNotBlank(batchTitle)) {
                notice.setTitle(batchTitle);
            }
            notice.setImpactText(batchImpactText(param, merged.size(), false,
                    notice.getOccurrenceCount() == null ? 1 : notice.getOccurrenceCount()));
        } else {
            if (StringUtils.isNotBlank(param.getTitle())) notice.setTitle(param.getTitle());
            if (StringUtils.isNotBlank(param.getImpactText())) notice.setImpactText(param.getImpactText());
        }
        if (StringUtils.isNotBlank(param.getActionText())) notice.setActionText(param.getActionText());
        noticeCenterMapper.updateById(notice);
    }

    private void upsertTargets(Long noticeId, NoticeReportParam param, List<String> bizIds, LocalDateTime now) {
        int badge = resolveBadge(param);
        for (String userId : recipientResolver.resolve(param)) {
            upsertRecipient(noticeId, userId, badge, bizIds, now);
        }
    }

    private void resolveFromBatch(NoticeReportParam param, Long batchId) {
        NoticeCenterDO batch = noticeCenterMapper.selectOne(new LambdaQueryWrapper<NoticeCenterDO>()
                .eq(NoticeCenterDO::getId, batchId)
                .last("FOR UPDATE"));
        if (batch == null || !STATUS_ACTIVE.equalsIgnoreCase(batch.getStatus())) return;
        if (StringUtils.isBlank(param.getBizId())) {
            resolveNotice(batch, param);
            return;
        }
        List<String> remaining = parseStringList(batch.getBizIds());
        if (!remaining.remove(param.getBizId())) return;
        if (remaining.isEmpty()) {
            batch.setBizIds("[]");
            resolveNotice(batch, param);
        } else {
            batch.setBizIds(JSON.toJSONString(remaining));
            batch.setImpactText(batchImpactText(param, remaining.size(), true));
            batch.setUpdateTime(LocalDateTime.now());
            noticeCenterMapper.updateById(batch);
            pushNotice(batch, param);
        }
    }

    private void resolveNotice(NoticeCenterDO notice, NoticeReportParam param) {
        LocalDateTime now = LocalDateTime.now();
        notice.setStatus(STATUS_RESOLVED);
        notice.setActiveFlag(null);
        notice.setResolvedAt(now);
        notice.setUpdateTime(now);
        // active_flag 必须显式 set null：updateById 默认 NOT_NULL 策略会跳过 null，
        // 导致 RESOLVED 行继续占用 uk_notice_active_flag，同 key 再次 open 必失败。
        noticeCenterMapper.update(null, new LambdaUpdateWrapper<NoticeCenterDO>()
                .eq(NoticeCenterDO::getId, notice.getId())
                .set(NoticeCenterDO::getStatus, STATUS_RESOLVED)
                .set(NoticeCenterDO::getActiveFlag, null)
                .set(NoticeCenterDO::getBizIds, notice.getBizIds())
                .set(NoticeCenterDO::getResolvedAt, now)
                .set(NoticeCenterDO::getUpdateTime, now));
        noticeRecipientMapper.update(null, new LambdaUpdateWrapper<NoticeRecipientDO>()
                .eq(NoticeRecipientDO::getNoticeId, notice.getId())
                .set(NoticeRecipientDO::getBadgeFlag, 0)
                .set(NoticeRecipientDO::getUpdateTime, now));
        pushNotice(notice, param);
    }

    private boolean isBatchKey(String key) {
        return StringUtils.startsWith(key, "BATCH:");
    }

    private String batchImpactText(NoticeReportParam param, int count, boolean remaining) {
        return batchImpactText(param, count, remaining, null);
    }

    private String batchImpactText(NoticeReportParam param, int count, boolean remaining,
                                   Integer occurrences) {
        String prefix = remaining ? "还有 " : "";
        String type = StringUtils.defaultString(param.getNoticeType()).toUpperCase();
        return switch (type) {
            case "N1" -> prefix + count + " 个账号退登";
            case "N2" -> prefix + count + " 个代理欠费，绑定账号可能断网";
            case "N3" -> prefix + count + " 个任务执行失败"
                    + (occurrences == null ? "" : "，累计 " + occurrences + " 次");
            case "N5" -> n5BatchText(param, count, prefix);
            case "N6" -> prefix + count + " 个批量操作待处理";
            case "N7" -> prefix + count + " 个资产归属变更";
            case "N8" -> prefix + count + " 条评论待处理";
            case "N9" -> prefix + count + " 个计划配置待完善";
            default -> prefix + count + " 个对象命中同一规则";
        };
    }

    private String batchTitle(NoticeReportParam param, int count) {
        if ("N5".equalsIgnoreCase(param.getNoticeType())) {
            return n5BatchText(param, count, "");
        }
        // 批次卡标题必须汇总，不能沿用最后一条单卡标题
        return batchImpactText(param, count, false);
    }

    private String n5BatchText(NoticeReportParam param, int count, String prefix) {
        String reason = StringUtils.defaultString(param.getReasonCode()).toUpperCase();
        if (reason.startsWith("DEVICE_POOL")) {
            return prefix + count + " 个设备已达上限";
        }
        if (reason.startsWith("LICENSE_EXPIRED")) {
            return prefix + count + " 个许可证已到期";
        }
        if (reason.startsWith("LICENSE_EXPIRING")) {
            return prefix + count + " 个许可证即将到期";
        }
        if (reason.startsWith("PROXY_EXPIRED")) {
            return prefix + count + " 个代理已到期";
        }
        if (reason.startsWith("PROXY_EXPIRING")) {
            return prefix + count + " 个代理即将到期";
        }
        return prefix + count + " 个代理/许可证待处理";
    }

    private String batchKey(NoticeReportParam param, LocalDateTime now) {
        String reason = StringUtils.defaultIfBlank(param.getReasonCode(), "GENERAL");
        // N3 按 24h 窗口聚合，其余按小时
        String suffix = "N3".equalsIgnoreCase(param.getNoticeType())
                ? now.format(DateTimeFormatter.ofPattern("yyyyMMdd"))
                : now.format(DateTimeFormatter.ofPattern("yyyyMMddHH"));
        return "BATCH:" + param.getNoticeType() + ":" + reason + ":" + suffix;
    }

    private void upsertRecipient(Long noticeId, String userId, int badge, List<String> bizIds, LocalDateTime now) {
        NoticeRecipientDO recipient = noticeRecipientMapper.selectOne(new LambdaQueryWrapper<NoticeRecipientDO>()
                .eq(NoticeRecipientDO::getNoticeId, noticeId)
                .eq(NoticeRecipientDO::getUserId, userId)
                .last("LIMIT 1"));
        if (recipient == null) {
            recipient = new NoticeRecipientDO()
                    .setNoticeId(noticeId)
                    .setUserId(userId)
                    .setReadFlag(0)
                    .setDeliveredFlag(0)
                    .setIgnoredFlag(0)
                    .setBadgeFlag(badge)
                    .setVisibleBizIds(JSON.toJSONString(bizIds))
                    .setCreateTime(now)
                    .setUpdateTime(now);
            noticeRecipientMapper.insert(recipient);
            return;
        }
        if (Integer.valueOf(1).equals(recipient.getIgnoredFlag())) return;
        recipient.setBadgeFlag(Integer.valueOf(1).equals(recipient.getBadgeFlag()) ? 1 : badge);
        recipient.setUpdateTime(now);
        if (!bizIds.isEmpty()) {
            Set<String> visible = new LinkedHashSet<>(parseStringList(recipient.getVisibleBizIds()));
            visible.addAll(bizIds);
            recipient.setVisibleBizIds(JSON.toJSONString(new ArrayList<>(visible)));
        }
        noticeRecipientMapper.updateById(recipient);
    }

    @Override
    public NoticePageVO page(String userId, NoticePageParam param) {
        int current = Math.max(1, param == null || param.getCurrent() == null ? 1 : param.getCurrent());
        int size = Math.min(50, Math.max(1, param == null || param.getSize() == null ? 20 : param.getSize()));
        String section = param == null ? null : param.getSection();
        List<NoticeItemVO> items = visibleNotices(userId, param == null ? null : param.getStatus()).stream()
                .filter(item -> StringUtils.isBlank(section) || section.equalsIgnoreCase(item.getSection()))
                .sorted(Comparator.comparingInt((NoticeItemVO item) -> levelWeight(item.getLevel()))
                        .thenComparing(NoticeItemVO::getOccurrenceCount, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(NoticeItemVO::getFirstAt, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(NoticeItemVO::getLastAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
        int from = (int) Math.min((current - 1L) * size, items.size());
        NoticePageVO page = new NoticePageVO();
        page.setRecords(new ArrayList<>(items.subList(from, Math.min(from + size, items.size()))));
        page.setTotal((long) items.size());
        page.setCurrent((long) current);
        page.setSize((long) size);
        return page;
    }

    private List<NoticeItemVO> visibleNotices(String userId, String status) {
        List<NoticeRecipientDO> recipients = noticeRecipientMapper.selectList(
                new LambdaQueryWrapper<NoticeRecipientDO>()
                        .eq(NoticeRecipientDO::getUserId, userId)
                        .eq(NoticeRecipientDO::getIgnoredFlag, 0)
                        .orderByDesc(NoticeRecipientDO::getUpdateTime)
                        .last("LIMIT 1000"));
        if (recipients.isEmpty()) return List.of();
        Map<Long, NoticeRecipientDO> recipientByNotice = recipients.stream()
                .collect(Collectors.toMap(NoticeRecipientDO::getNoticeId, r -> r, (a, b) -> a));
        List<NoticeCenterDO> notices = noticeCenterMapper.selectList(new LambdaQueryWrapper<NoticeCenterDO>()
                .in(NoticeCenterDO::getId, recipientByNotice.keySet())
                .isNull(NoticeCenterDO::getMergedIntoId)
                .eq(NoticeCenterDO::getDeleted, 0)
                .eq(StringUtils.isNotBlank(status), NoticeCenterDO::getStatus, status));
        Map<String, Set<String>> scope = currentAssetScope(userId, notices);
        return notices.stream()
                .map(notice -> toVO(notice, recipientByNotice.get(notice.getId()), scope))
                .filter(Objects::nonNull)
                .toList();
    }

    private Map<String, Set<String>> currentAssetScope(String userId, List<NoticeCenterDO> notices) {
        Map<String, Set<String>> candidates = new HashMap<>();
        for (NoticeCenterDO notice : notices) {
            String type = StringUtils.defaultString(notice.getBizType());
            if (NoticeRecipientResolver.ASSIGNED_ASSET_TYPES.contains(type)) {
                candidates.computeIfAbsent(type, ignored -> new LinkedHashSet<>()).addAll(parseStringList(notice.getBizIds()));
            }
        }
        return recipientResolver.currentAssets(userId, candidates);
    }

    @Override
    public Map<String, Long> tabCounts(String userId) {
        List<NoticeItemVO> notices = visibleNotices(userId, null);
        long read = notices.stream().filter(item -> Integer.valueOf(1).equals(item.getReadFlag())).count();
        long badge = notices.stream().filter(item -> SECTION_PENDING.equals(item.getSection())).count();
        return Map.of("all", (long) notices.size(), "read", read, "unread", notices.size() - read, "badge", badge);
    }

    @Override
    public long count(String userId) {
        return tabCounts(userId).get("badge");
    }

    @Override
    public NoticeItemVO detail(String userId, Long noticeId) {
        NoticeRecipientDO recipient = findRecipient(userId, noticeId);
        if (recipient == null) return null;
        NoticeCenterDO notice = noticeCenterMapper.selectById(noticeId);
        if (notice == null || notice.getMergedIntoId() != null
                || Integer.valueOf(1).equals(notice.getDeleted())) return null;
        return toVO(notice, recipient);
    }

    @Override
    public boolean markRead(String userId, Long noticeId) {
        NoticeCenterDO notice = noticeCenterMapper.selectById(noticeId);
        if (notice == null || notice.getMergedIntoId() != null || Integer.valueOf(1).equals(notice.getDeleted())
                || toVO(notice, findRecipient(userId, noticeId)) == null) {
            return false;
        }
        LambdaUpdateWrapper<NoticeRecipientDO> update = new LambdaUpdateWrapper<NoticeRecipientDO>()
                .eq(NoticeRecipientDO::getUserId, userId)
                .eq(NoticeRecipientDO::getNoticeId, noticeId)
                .eq(NoticeRecipientDO::getIgnoredFlag, 0)
                .set(NoticeRecipientDO::getReadFlag, 1)
                .set(NoticeRecipientDO::getUpdateTime, LocalDateTime.now());
        if (ONE_TIME_TYPES.contains(notice.getNoticeType())) {
            update.set(NoticeRecipientDO::getIgnoredFlag, 1).set(NoticeRecipientDO::getBadgeFlag, 0);
        }
        return noticeRecipientMapper.update(null, update) > 0;
    }

    @Override
    public void markAllRead(String userId) {
        noticeRecipientMapper.update(null, new LambdaUpdateWrapper<NoticeRecipientDO>()
                .eq(NoticeRecipientDO::getUserId, userId)
                .eq(NoticeRecipientDO::getIgnoredFlag, 0)
                .inSql(NoticeRecipientDO::getNoticeId,
                        "SELECT id FROM mobile_notice WHERE notice_type IN ('N6','N7','N8') AND deleted = 0")
                .set(NoticeRecipientDO::getReadFlag, 1)
                .set(NoticeRecipientDO::getIgnoredFlag, 1)
                .set(NoticeRecipientDO::getBadgeFlag, 0)
                .set(NoticeRecipientDO::getUpdateTime, LocalDateTime.now()));
        noticeRecipientMapper.update(null, new LambdaUpdateWrapper<NoticeRecipientDO>()
                .eq(NoticeRecipientDO::getUserId, userId)
                .eq(NoticeRecipientDO::getIgnoredFlag, 0)
                .eq(NoticeRecipientDO::getReadFlag, 0)
                .set(NoticeRecipientDO::getReadFlag, 1)
                .set(NoticeRecipientDO::getUpdateTime, LocalDateTime.now()));
    }

    @Override
    public boolean ignore(String userId, Long noticeId) {
        if (detail(userId, noticeId) == null) return false;
        return noticeRecipientMapper.update(null, new LambdaUpdateWrapper<NoticeRecipientDO>()
                .eq(NoticeRecipientDO::getUserId, userId)
                .eq(NoticeRecipientDO::getNoticeId, noticeId)
                .set(NoticeRecipientDO::getIgnoredFlag, 1)
                .set(NoticeRecipientDO::getBadgeFlag, 0)
                .set(NoticeRecipientDO::getUpdateTime, LocalDateTime.now())) > 0;
    }

    private NoticeRecipientDO findRecipient(String userId, Long noticeId) {
        return noticeRecipientMapper.selectOne(new LambdaQueryWrapper<NoticeRecipientDO>()
                .eq(NoticeRecipientDO::getUserId, userId)
                .eq(NoticeRecipientDO::getNoticeId, noticeId)
                .eq(NoticeRecipientDO::getIgnoredFlag, 0)
                .last("LIMIT 1"));
    }

    private NoticeItemVO toVO(NoticeCenterDO notice, NoticeRecipientDO recipient) {
        if (notice == null || recipient == null) return null;
        return toVO(notice, recipient, currentAssetScope(recipient.getUserId(), List.of(notice)));
    }

    private NoticeItemVO toVO(NoticeCenterDO notice, NoticeRecipientDO recipient, Map<String, Set<String>> scope) {
        if (notice == null || recipient == null) return null;
        NoticeItemVO vo = new NoticeItemVO();
        vo.setId(notice.getId().toString());
        vo.setNoticeType(notice.getNoticeType());
        vo.setStage(notice.getStage());
        vo.setLevel(notice.getLevel());
        vo.setStatus(notice.getStatus());
        vo.setAggregationKey(notice.getAggregationKey());
        vo.setTitle(notice.getTitle());
        vo.setImpactText(notice.getImpactText());
        vo.setActionText(notice.getActionText());
        vo.setBizType(notice.getBizType());
        List<String> bizIds = parseStringList(notice.getBizIds());
        int totalObjects = bizIds.size();
        Set<String> visibleIds = new LinkedHashSet<>(parseStringList(recipient.getVisibleBizIds()));
        boolean batch = isBatchKey(notice.getAggregationKey())
                || (StringUtils.startsWith(notice.getAggregationKey(), "N1:device:") && "account".equals(notice.getBizType()));
        if (isBatchKey(notice.getAggregationKey()) && !visibleIds.containsAll(bizIds)) {
            // 补回旧批次创建时漏写的单卡对象，只读取这个收件人曾收到的单卡。
            for (String historicalIds : noticeRecipientMapper.selectMergedVisibleBizIds(notice.getId(), recipient.getUserId())) {
                visibleIds.addAll(parseStringList(historicalIds));
            }
        }
        if (batch || !visibleIds.isEmpty()) {
            bizIds.retainAll(visibleIds);
        }
        Set<String> currentIds = scope.get(StringUtils.defaultString(notice.getBizType()));
        if (currentIds != null) {
            bizIds.retainAll(currentIds);
            if (bizIds.isEmpty()) return null;
        }
        boolean restrictedBatch = bizIds.size() < totalObjects && (batch || currentIds != null);
        if (restrictedBatch) {
            if (bizIds.isEmpty()) return null;
            NoticeReportParam summary = new NoticeReportParam();
            summary.setNoticeType(notice.getNoticeType());
            summary.setReasonCode(notice.getReasonCode());
            vo.setTitle(batchTitle(summary, bizIds.size()));
            vo.setImpactText(batchImpactText(summary, bizIds.size(), false));
        }
        vo.setBizIds(bizIds);
        vo.setBizLink(notice.getBizLink());
        vo.setFilterPayload(restrictedBatch ? null : parseObject(notice.getFilterPayload()));
        vo.setReasonCode(notice.getReasonCode());
        vo.setOccurrenceCount(restrictedBatch ? Integer.valueOf(bizIds.size()) : notice.getOccurrenceCount());
        vo.setFirstAt(notice.getFirstAt());
        vo.setLastAt(notice.getLastAt());
        vo.setResolvedAt(notice.getResolvedAt());
        String section = resolveSection(notice, recipient);
        vo.setSection(section);
        vo.setReadFlag(SECTION_AUTO.equals(section) ? Integer.valueOf(1) : recipient.getReadFlag());
        return vo;
    }

    private String resolveSection(NoticeCenterDO notice, NoticeRecipientDO recipient) {
        if (STATUS_RESOLVED.equalsIgnoreCase(notice.getStatus())
                || STATUS_IGNORED.equalsIgnoreCase(notice.getStatus())) {
            return SECTION_AUTO;
        }
        return Integer.valueOf(1).equals(recipient.getBadgeFlag()) ? SECTION_PENDING : SECTION_WATCH;
    }

    private int levelWeight(String level) {
        if ("RED".equalsIgnoreCase(level)) return 0;
        if ("AMBER".equalsIgnoreCase(level)) return 1;
        return 2;
    }

    private int resolveBadge(NoticeReportParam param) {
        if (param.getBadge() != null) return param.getBadge() ? 1 : 0;
        return switch (StringUtils.defaultString(param.getNoticeType())) {
            case "N1", "N2", "N3", "N4", "N5" -> 1;
            default -> 0;
        };
    }

    private String resolveAggregationKey(NoticeReportParam param) {
        if (StringUtils.isNotBlank(param.getAggregationKey())) return param.getAggregationKey();
        if (StringUtils.isNotBlank(param.getBizType()) && StringUtils.isNotBlank(param.getBizId())) {
            return param.getNoticeType() + ":" + param.getBizType() + ":" + param.getBizId();
        }
        throw new IllegalArgumentException("aggregationKey 不能为空");
    }

    private List<String> normalizeUsers(List<String> targetUserIds) {
        if (targetUserIds == null || targetUserIds.isEmpty()) {
            throw new IllegalArgumentException("targetUserIds 不能为空");
        }
        return new ArrayList<>(new LinkedHashSet<>(targetUserIds.stream()
                .filter(StringUtils::isNotBlank).toList()));
    }

    private LocalDateTime toTime(Long millis) {
        if (millis == null) return LocalDateTime.now();
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault());
    }

    private List<String> parseStringList(String json) {
        if (StringUtils.isBlank(json)) return new ArrayList<>();
        try {
            return JSON.parseArray(json, String.class);
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    private Object parseObject(String json) {
        if (StringUtils.isBlank(json)) return null;
        try {
            return JSON.parse(json);
        } catch (Exception e) {
            return null;
        }
    }
}

package cn.callfans.social.api.config.server.service.clue;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.entities.Account;
import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.entities.SocialClueRecord;
import cn.callfans.social.api.config.api.enums.ProjectStatusEnum;
import cn.callfans.social.api.config.api.repository.DispatchProjectRepository;
import cn.callfans.social.api.config.api.repository.SocialClueRecordRepository;
import cn.callfans.social.api.config.api.service.IAccountService;
import cn.callfans.social.api.config.api.utils.RedisKeyUtils;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.connection.DataType;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 线索转化持久化服务 —— 读穿透 + 周期落库。
 * <p>
 * 背景：项目维度线索数据原本只存在 Redis（{@code dispatch:clue:convert:online_user:{projectId}}
 * List + {@code dispatch:clue:convert:live_comment:{projectId}} Set），
 * Redis 一旦因过期/重启/手工清空等场景丢失即不可恢复。
 * <p>
 * 双策略：
 * <ul>
 *     <li>读穿透（{@link #loadOnlineUserClues} / {@link #loadLiveCommentClues}）：
 *     先查 Redis；miss 时按 (project_id, channel) 查 {@code social_clue_record}，
 *     再按 channel 写回 Redis（List 用 RPUSH 整批灌回；Set 用 SADD 整批灌回），
 *     返回解析后的内存对象。读路径对调用方透明。</li>
 *     <li>周期落库（{@link #snapshotAll}）：{@code @Scheduled fixedDelay=60s}，
 *     遍历所有活跃（CONFIGURING / EXECUTING / PAUSED）项目，把 Redis 当前全部元素
 *     upsert 到 {@code social_clue_record}，依赖唯一键
 *     {@code uk_project_channel_uid_ts(project_id,channel,unique_id,timestamp_ms)}
 *     去重。</li>
 * </ul>
 * <p>
 * 写侧（另一个服务往 Redis 推数据）不受影响；本服务只负责把 Redis 已有数据
 * 持久化 + 在 Redis miss 时给前端兜底数据来源。
 *
 * @author lay
 */
@Slf4j
@Service
@DS(DB.CS)
public class CluePersistenceService {

    @Resource
    private RedisTemplate<String, Object> redisTemplate;

    @Resource
    private ObjectMapper objectMapper;

    @Resource
    private DispatchProjectRepository dispatchProjectRepository;

    @Resource
    private SocialClueRecordRepository socialClueRecordRepository;

    @Resource
    private IAccountService accountService;

    /** 上次快照运行耗时（ms），仅用于观测。 */
    private final AtomicLong lastSnapshotElapsedMs = new AtomicLong(0);

    /** 上次快照处理的项目数。 */
    private final AtomicLong lastSnapshotProjectCount = new AtomicLong(0);

    /** 上次快照成功 upsert 行数（包含命中唯一键跳过的重试）。 */
    private final AtomicLong lastSnapshotUpsertCount = new AtomicLong(0);

    /**
     * 批量查询 social_account 时单批 IN 的 uniqueId 数量上限。
     * <p>
     * MySQL IN 的甜蜜点：避免一次 IN 参数过多触发 {@code max_allowed_packet}
     * 或优化器退化为全表扫描；500 是兼顾网络往返与单批 SQL 解析开销的稳妥值。
     */
    private static final int SOCIAL_ACCOUNT_IN_BATCH = 500;

    /**
     * 读穿透：拿线上观众线索（List 元素 → {@link UserCounter} 按 unique_id 聚合）。
     * <p>
     * 顺序：Redis List → miss 时查 DB → 把 DB 行回写 Redis List → 返回聚合结果。
     *
     * @param projectId 项目 ID
     * @return unique_id → {@link UserCounter}（displayName + count）
     */
    public UserCounterMap loadOnlineUserClues(Long projectId) {
        UserCounterMap map = new UserCounterMap();
        if (projectId == null) {
            return map;
        }
        String redisKey = RedisKeyUtils.CLUE_CONVERT_ONLINE_USER + projectId;
        List<Object> rawMembers;
        try {
            rawMembers = redisTemplate.opsForList().range(redisKey, 0, -1);
        } catch (Exception e) {
            log.warn("读 Redis online_user 线索 List 异常, projectId={}", projectId, e);
            rawMembers = null;
        }
        if (CollUtil.isNotEmpty(rawMembers)) {
            return parseOnlineUserList(rawMembers);
        }
        // Redis miss → 走 DB
        List<SocialClueRecord> dbRows = socialClueRecordRepository.getService().list(
                new LambdaQueryWrapper<SocialClueRecord>()
                        .eq(SocialClueRecord::getProjectId, projectId)
                        .eq(SocialClueRecord::getChannel, ClueChannel.ONLINE_USER.code));
        if (CollUtil.isEmpty(dbRows)) {
            return map;
        }
        // 回写 Redis（RPUSH 整批；REDIS 允许重复，由后续 List 读路径聚合去重）
        List<String> payloads = new ArrayList<>(dbRows.size());
        for (SocialClueRecord row : dbRows) {
            payloads.add(toOnlineUserJson(row));
        }
        try {
            redisTemplate.opsForList().rightPushAll(redisKey, payloads.toArray());
        } catch (Exception e) {
            log.warn("回写 Redis online_user 线索 List 异常, projectId={}", projectId, e);
        }
        // 转 List<Object> 后复用解析
        return parseOnlineUserList(new ArrayList<>(payloads));
    }

    /**
     * 读穿透：拿互动观众线索（Set 元素 → {@link LiveCommentEntry} 列表）。
     * <p>
     * 顺序：Redis Set → miss 时查 DB → 把 DB 行回写 Redis Set → 返回元素列表。
     */
    public List<LiveCommentEntry> loadLiveCommentClues(Long projectId) {
        if (projectId == null) {
            return Collections.emptyList();
        }
        String redisKey = RedisKeyUtils.CLUE_CONVERT_LIVE_COMMENT + projectId;
        Set<Object> rawMembers;
        try {
            rawMembers = redisTemplate.opsForSet().members(redisKey);
        } catch (Exception e) {
            log.warn("读 Redis live_comment 线索 Set 异常, projectId={}", projectId, e);
            rawMembers = null;
        }
        if (CollUtil.isNotEmpty(rawMembers)) {
            return parseLiveCommentSet(rawMembers);
        }
        // Redis miss → DB
        List<SocialClueRecord> dbRows = socialClueRecordRepository.getService().list(
                new LambdaQueryWrapper<SocialClueRecord>()
                        .eq(SocialClueRecord::getProjectId, projectId)
                        .eq(SocialClueRecord::getChannel, ClueChannel.LIVE_COMMENT.code));
        if (CollUtil.isEmpty(dbRows)) {
            return Collections.emptyList();
        }
        // 回写 Redis Set
        List<String> payloads = new ArrayList<>(dbRows.size());
        for (SocialClueRecord row : dbRows) {
            payloads.add(toLiveCommentJson(row));
        }
        try {
            redisTemplate.opsForSet().add(redisKey, payloads.toArray());
        } catch (Exception e) {
            log.warn("回写 Redis live_comment 线索 Set 异常, projectId={}", projectId, e);
        }
        return parseLiveCommentSet(new java.util.LinkedHashSet<>(payloads));
    }

    /**
     * 口碑维护：读取小红书文章互动明细
     * （{@code dispatch:clue:convert:xhs_article:{projectId}}）。
     * <p>
     * 该 key 由外部写入，元素 JSON 形如：
     * {@code {"account_id":"...","device_ip":"172.25.7.3","action":"like",
     * "article_title":"...","author_user_id":"...","comment":"...",
     * "like_count":0,"collect_count":0,"comment_count":0,"timestamp":1796019909029}}。
     * <p>
     * 容器类型按 Redis 实际类型读取（List / Set / ZSet 均兼容），单个元素解析失败直接跳过，
     * 不阻断导出；无数据返回空列表。
     * <p>
     * 注意：该渠道尚未纳入 {@code social_clue_record} 周期落库，因此<strong>不做 DB 兜底</strong> ——
     * Redis 丢失即无数据（与口碑维护业务"仅线上实时数据"的定位一致）。
     */
    public List<XhsArticleEntry> loadXhsArticleEntries(Long projectId) {
        if (projectId == null) {
            return Collections.emptyList();
        }
        String redisKey = RedisKeyUtils.CLUE_CONVERT_XHS_ARTICLE + projectId;
        Collection<Object> rawMembers;
        try {
            DataType type = redisTemplate.type(redisKey);
            if (DataType.LIST.equals(type)) {
                rawMembers = redisTemplate.opsForList().range(redisKey, 0, -1);
            } else if (DataType.SET.equals(type)) {
                rawMembers = redisTemplate.opsForSet().members(redisKey);
            } else if (DataType.ZSET.equals(type)) {
                rawMembers = redisTemplate.opsForZSet().range(redisKey, 0, -1);
            } else {
                // key 不存在（DataType.NONE）或其它类型：视为无数据
                return Collections.emptyList();
            }
        } catch (Exception e) {
            log.warn("读 Redis xhs_article 线索异常, projectId={}", projectId, e);
            return Collections.emptyList();
        }
        if (CollUtil.isEmpty(rawMembers)) {
            return Collections.emptyList();
        }
        List<XhsArticleEntry> entries = new ArrayList<>(rawMembers.size());
        for (Object o : rawMembers) {
            XhsArticleEntry entry = parseXhsArticleElement(o);
            if (entry != null) {
                entries.add(entry);
            }
        }
        return entries;
    }

    /**
     * 解析单条 xhs_article 元素；账号、IP、时间全空视为脏数据返回 null。
     */
    private XhsArticleEntry parseXhsArticleElement(Object o) {
        if (o == null) {
            return null;
        }
        try {
            JsonNode node = objectMapper.readTree(String.valueOf(o));
            String accountId = node.path("account_id").asText("");
            String deviceIp = node.path("device_ip").asText("");
            long tsMs = node.path("timestamp").asLong(0L);
            if (StrUtil.isBlank(accountId) && StrUtil.isBlank(deviceIp) && tsMs <= 0) {
                return null;
            }
            XhsArticleEntry entry = new XhsArticleEntry();
            entry.accountId = accountId;
            entry.deviceIp = deviceIp;
            entry.action = node.path("action").asText("");
            entry.articleTitle = node.path("article_title").asText("");
            entry.authorUserId = node.path("author_user_id").asText("");
            entry.comment = node.path("comment").asText("");
            entry.likeCount = node.path("like_count").asLong(0L);
            entry.collectCount = node.path("collect_count").asLong(0L);
            entry.commentCount = node.path("comment_count").asLong(0L);
            entry.timestampMs = tsMs;
            entry.timestamp = tsMs > 0
                    ? LocalDateTime.ofInstant(Instant.ofEpochMilli(tsMs), ZoneId.systemDefault())
                    : null;
            return entry;
        } catch (Exception e) {
            log.warn("解析 xhs_article 线索元素失败, raw={}", o, e);
            return null;
        }
    }

    /**
     * 周期落库（每 60s 一次）。
     * <p>
     * 遍历活跃项目（CONFIGURING / EXECUTING / PAUSED），把 Redis 当前两个 key
     * 的全部元素 upsert 到 {@code social_clue_record}。
     * <p>
     * 命中唯一键 {@code uk_project_channel_uid_ts} 时静默跳过 —— 利用
     * {@code INSERT IGNORE} 语义由 MyBatis-Plus 的 {@code saveBatch} +
     * {@code DuplicateKeyException} 捕获实现。
     * <p>
     * 失败容错：单项目异常不影响后续项目，最终整体耗时写入内存供观测。
     */
    @Scheduled(fixedDelay = 60_000L, initialDelay = 30_000L)
    public void snapshotAll() {
        long start = System.currentTimeMillis();
        long projectsTouched = 0;
        long rowsUpserted = 0;
        try {
            List<DispatchProject> activeProjects = dispatchProjectRepository.getService().list(
                    new LambdaQueryWrapper<DispatchProject>()
                            .in(DispatchProject::getProjectStatus,
                                    ProjectStatusEnum.CONFIGURING,
                                    ProjectStatusEnum.EXECUTING,
                                    ProjectStatusEnum.PAUSED));
            if (CollUtil.isEmpty(activeProjects)) {
                long elapsed = System.currentTimeMillis() - start;
                lastSnapshotElapsedMs.set(elapsed);
                lastSnapshotProjectCount.set(0);
                lastSnapshotUpsertCount.set(0);
                return;
            }
            for (DispatchProject project : activeProjects) {
                try {
                    rowsUpserted += snapshotOne(project.getId());
                    projectsTouched++;
                } catch (Exception e) {
                    // 单项目失败不阻断整轮
                    log.warn("项目线索快照失败, projectId={}", project.getId(), e);
                }
            }
        } catch (Exception e) {
            log.error("周期落库线索主流程异常", e);
        } finally {
            long elapsed = System.currentTimeMillis() - start;
            lastSnapshotElapsedMs.set(elapsed);
            lastSnapshotProjectCount.set(projectsTouched);
            lastSnapshotUpsertCount.set(rowsUpserted);
            if (elapsed > 5_000) {
                log.warn("周期落库线索耗时偏长, elapsedMs={}, projects={}, rows={}",
                        elapsed, projectsTouched, rowsUpserted);
            }
        }
    }

    /**
     * 快照单个项目：遍历两个 Redis key → 解析 JSON → 过滤脏数据 → 写库。
     *
     * @return 写入行数（含命中唯一键跳过的"尝试"次数）
     */
    private long snapshotOne(Long projectId) {
        long touched = 0;
        // online_user List
        List<Object> onlineRaw = null;
        try {
            onlineRaw = redisTemplate.opsForList().range(
                    RedisKeyUtils.CLUE_CONVERT_ONLINE_USER + projectId, 0, -1);
        } catch (Exception e) {
            log.warn("快照读 Redis online_user 异常, projectId={}", projectId, e);
        }
        if (CollUtil.isNotEmpty(onlineRaw)) {
            List<SocialClueRecord> rows = new ArrayList<>(onlineRaw.size());
            for (Object o : onlineRaw) {
                SocialClueRecord row = parseToRecord(projectId, ClueChannel.ONLINE_USER, o);
                if (row != null) {
                    rows.add(row);
                }
            }
            touched += saveBatchIgnore(rows);
        }
        // live_comment Set
        Set<Object> commentRaw = null;
        try {
            commentRaw = redisTemplate.opsForSet().members(
                    RedisKeyUtils.CLUE_CONVERT_LIVE_COMMENT + projectId);
        } catch (Exception e) {
            log.warn("快照读 Redis live_comment 异常, projectId={}", projectId, e);
        }
        if (CollUtil.isNotEmpty(commentRaw)) {
            List<SocialClueRecord> rows = new ArrayList<>(commentRaw.size());
            for (Object o : commentRaw) {
                SocialClueRecord row = parseToRecord(projectId, ClueChannel.LIVE_COMMENT, o);
                if (row != null) {
                    rows.add(row);
                }
            }
            touched += saveBatchIgnore(rows);
        }
        return touched;
    }

    /**
     * 把 List/Set 元素 JSON 解析为 {@link SocialClueRecord}；解析失败返回 null。
     * <p>
     * 注意：channel 字段在 Redis JSON 里可能存在也可能被略去；以调用方传入的
     * {@code forcedChannel} 为准（List 元素就该是 online_user；Set 元素就该是 live_comment），
     * 但若元素里明确标注了不匹配的 channel 则跳过（防御性过滤）。
     */
    private SocialClueRecord parseToRecord(Long projectId, ClueChannel forcedChannel, Object o) {
        if (o == null) {
            return null;
        }
        try {
            JsonNode node = objectMapper.readTree(String.valueOf(o));
            String elementChannel = node.path("channel").asText("");
            if (StrUtil.isNotBlank(elementChannel) && !forcedChannel.code.equals(elementChannel)) {
                return null;
            }
            String uniqueId = node.path("unique_id").asText("");
            if (StrUtil.isBlank(uniqueId)) {
                return null;
            }
            String displayName = node.path("display_name").asText(uniqueId);
            String comment = node.path("comment").asText(null);
            long tsMs = node.path("timestamp").asLong(0L);
            if (tsMs <= 0) {
                tsMs = System.currentTimeMillis();
            }
            SocialClueRecord row = new SocialClueRecord();
            row.setProjectId(projectId);
            row.setChannel(forcedChannel.code);
            row.setUniqueId(uniqueId);
            row.setDisplayName(displayName);
            row.setComment(comment);
            row.setTimestampMs(tsMs);
            return row;
        } catch (Exception e) {
            log.warn("解析线索元素失败, projectId={}, channel={}, raw={}",
                    projectId, forcedChannel.code, o, e);
            return null;
        }
    }

    /**
     * 批量插入；命中唯一键的整批跳过（{@code saveBatch} 在 MyBatis-Plus 默认按
     * 主键判重，唯一键冲突抛 {@link DuplicateKeyException}，本方法按行回退重试，
     * 保证其余行入库）。
     *
     * @return 实际尝试的行数（含命中跳过的）
     */
    private long saveBatchIgnore(List<SocialClueRecord> rows) {
        if (CollUtil.isEmpty(rows)) {
            return 0;
        }
        long touched = 0;
        for (SocialClueRecord row : rows) {
            try {
                socialClueRecordRepository.getService().save(row);
                touched++;
            } catch (DuplicateKeyException ignore) {
                // 命中 uk_project_channel_uid_ts 唯一键 → 已存在，跳过
                touched++;
            } catch (Exception e) {
                // 其他异常吞掉，避免周期任务被个别坏数据阻塞
                log.warn("落库单条线索失败, projectId={}, uniqueId={}, channel={}",
                        row.getProjectId(), row.getUniqueId(), row.getChannel(), e);
            }
        }
        return touched;
    }

    // ============================================================
    // 解析辅助
    // ============================================================

    /**
     * 把 online_user List 元素解析为 {@link UserCounterMap}，并过滤掉我方账号（social_account 中存在的 app_account）。
     * <p>
     * 实现：分三阶段，避免在循环里逐条查 DB，也避免一次 IN 过大。
     * <ol>
     *     <li>预解析 + 按 unique_id 分组去重（复用 JsonNode，后续不再 readTree）</li>
     *     <li>按 {@link #SOCIAL_ACCOUNT_IN_BATCH} 分批 {@code app_account IN (...)} 查 social_account，
     *     命中集合收进 {@code myAccountUniqueIds}；单批异常不阻断，该批 unique_id 视为非我方</li>
     *     <li>遍历分组结果聚合 count，命中我方账号的 uniqueId 整组跳过</li>
     * </ol>
     */
    private UserCounterMap parseOnlineUserList(List<Object> rawMembers) {
        UserCounterMap map = new UserCounterMap();
        if (CollUtil.isEmpty(rawMembers)) {
            return map;
        }

        // ========== 阶段 1：预解析 + 按 unique_id 分组（保持插入顺序） ==========
        // 用 LinkedHashMap 保持聚合顺序稳定；List<JsonNode> 复用阶段 1 的解析结果，阶段 3 不再 readTree。
        LinkedHashMap<String, List<JsonNode>> grouped = new LinkedHashMap<>();
        for (Object o : rawMembers) {
            try {
                JsonNode node = objectMapper.readTree(String.valueOf(o));
                String channel = node.path("channel").asText("");
                if (StrUtil.isNotBlank(channel) && !"online_user".equals(channel)) {
                    continue;
                }
                String uniqueId = node.path("unique_id").asText("");
                if (StrUtil.isBlank(uniqueId)) {
                    continue;
                }
                grouped.computeIfAbsent(uniqueId, k -> new ArrayList<>()).add(node);
            } catch (Exception e) {
                log.warn("解析 online_user 线索元素异常, raw={}", o, e);
            }
        }
        if (grouped.isEmpty()) {
            return map;
        }

        // ========== 阶段 2：分批 IN 查询 social_account ==========
        Set<String> myAccountUniqueIds = new HashSet<>();
        List<String> allIds = new ArrayList<>(grouped.keySet());
        int totalBatches = (allIds.size() + SOCIAL_ACCOUNT_IN_BATCH - 1) / SOCIAL_ACCOUNT_IN_BATCH;
        for (int i = 0; i < allIds.size(); i += SOCIAL_ACCOUNT_IN_BATCH) {
            int to = Math.min(i + SOCIAL_ACCOUNT_IN_BATCH, allIds.size());
            List<String> batch = allIds.subList(i, to);
            try {
                List<Account> rows = accountService.list(
                        new LambdaQueryWrapper<Account>()
                                .select(Account::getAppAccount)
                                .in(Account::getAppAccount, batch));
                for (Account a : rows) {
                    String appAccount = a.getAppAccount();
                    if (StrUtil.isNotBlank(appAccount)) {
                        myAccountUniqueIds.add(appAccount);
                    }
                }
            } catch (Exception e) {
                // 单批失败不阻断：该批 unique_id 视为非我方账号，读穿透路径继续
                log.warn("批量查询我方账号失败, batchSize={}, batchIndex={}/{}",
                        batch.size(), i / SOCIAL_ACCOUNT_IN_BATCH + 1, totalBatches, e);
            }
        }
        if (!myAccountUniqueIds.isEmpty()) {
            log.info("parseOnlineUserList 过滤掉我方账号, filteredUniqueIdCount={}",
                    myAccountUniqueIds.size());
        }

        // ========== 阶段 3：聚合（命中我方账号的 uniqueId 整组跳过） ==========
        for (Map.Entry<String, List<JsonNode>> entry : grouped.entrySet()) {
            String uniqueId = entry.getKey();
            if (myAccountUniqueIds.contains(uniqueId)) {
                // 过滤我方账号
                continue;
            }
            List<JsonNode> nodes = entry.getValue();
            // 取首条节点的 display_name 作为展示名（同一 unique_id 通常展示名稳定）
            String displayName = nodes.get(0).path("display_name").asText(uniqueId);
            UserCounter counter = new UserCounter(displayName, uniqueId);
            counter.count = nodes.size();
            map.put(uniqueId, counter);
        }
        return map;
    }

    /**
     * 把 live_comment Set 元素解析为 {@link LiveCommentEntry} 列表，并过滤掉我方账号（social_account 中存在的 app_account）。
     * <p>
     * 与 {@link #parseOnlineUserList} 同样的三阶段思路，但语义不同：这里每条评论是独立 entry，
     * 所以阶段 3 是按 uniqueId 跳过单条，而不是整组跳过。
     * <ol>
     *     <li>预解析，按 unique_id 去重收集给 IN 用；同时暂存全部节点，阶段 3 复用避免重复 readTree</li>
     *     <li>按 {@link #SOCIAL_ACCOUNT_IN_BATCH} 分批 {@code app_account IN (...)} 查 social_account，
     *     命中集合收进 {@code myAccountUniqueIds}；单批异常不阻断</li>
     *     <li>遍历节点转 entry，命中我方账号的跳过</li>
     * </ol>
     */
    private List<LiveCommentEntry> parseLiveCommentSet(Set<Object> rawMembers) {
        List<LiveCommentEntry> list = new ArrayList<>();
        if (CollUtil.isEmpty(rawMembers)) {
            return list;
        }

        // ========== 阶段 1：预解析 + 按 unique_id 去重给 IN 用 + 暂存全部节点给阶段 3 复用 ==========
        LinkedHashMap<String, JsonNode> uniqToNode = new LinkedHashMap<>();
        List<JsonNode> parsedNodes = new ArrayList<>(rawMembers.size());
        for (Object o : rawMembers) {
            try {
                JsonNode node = objectMapper.readTree(String.valueOf(o));
                String uniqueId = node.path("unique_id").asText("");
                parsedNodes.add(node);
                if (StrUtil.isNotBlank(uniqueId)) {
                    // uniqueId 为空的 entry 阶段 3 仍保留（原行为），不计入 IN 列表
                    uniqToNode.putIfAbsent(uniqueId, node);
                }
            } catch (Exception e) {
                log.warn("解析 live_comment 线索元素异常, raw={}", o, e);
            }
        }

        // ========== 阶段 2：分批 IN 查询 social_account ==========
        Set<String> myAccountUniqueIds = Collections.emptySet();
        if (!uniqToNode.isEmpty()) {
            myAccountUniqueIds = new HashSet<>();
            List<String> allIds = new ArrayList<>(uniqToNode.keySet());
            int totalBatches = (allIds.size() + SOCIAL_ACCOUNT_IN_BATCH - 1) / SOCIAL_ACCOUNT_IN_BATCH;
            for (int i = 0; i < allIds.size(); i += SOCIAL_ACCOUNT_IN_BATCH) {
                int to = Math.min(i + SOCIAL_ACCOUNT_IN_BATCH, allIds.size());
                List<String> batch = allIds.subList(i, to);
                try {
                    List<Account> rows = accountService.list(
                            new LambdaQueryWrapper<Account>()
                                    .select(Account::getAppAccount)
                                    .in(Account::getAppAccount, batch));
                    for (Account a : rows) {
                        String appAccount = a.getAppAccount();
                        if (StrUtil.isNotBlank(appAccount)) {
                            myAccountUniqueIds.add(appAccount);
                        }
                    }
                } catch (Exception e) {
                    // 单批失败不阻断：该批 unique_id 视为非我方账号，读穿透路径继续
                    log.warn("批量查询我方账号失败, batchSize={}, batchIndex={}/{}",
                            batch.size(), i / SOCIAL_ACCOUNT_IN_BATCH + 1, totalBatches, e);
                }
            }
            if (!myAccountUniqueIds.isEmpty()) {
                log.info("parseLiveCommentSet 过滤掉我方账号, filteredUniqueIdCount={}",
                        myAccountUniqueIds.size());
            }
        }

        // ========== 阶段 3：转 entry；命中我方账号的跳过（uniqueId 为空的 entry 按原行为保留） ==========
        for (JsonNode node : parsedNodes) {
            String uniqueId = node.path("unique_id").asText("");
            if (myAccountUniqueIds.contains(uniqueId)) {
                continue;
            }
            LiveCommentEntry entry = new LiveCommentEntry();
            entry.uniqueId = uniqueId;
            entry.displayName = node.path("display_name").asText(uniqueId);
            entry.comment = node.path("comment").asText("");
            long tsMs = node.path("timestamp").asLong(0L);
            entry.timestamp = tsMs > 0
                    ? LocalDateTime.ofInstant(Instant.ofEpochMilli(tsMs), ZoneId.systemDefault())
                    : null;
            list.add(entry);
        }
        return list;
    }

    /**
     * 把 DB 行序列化成 Redis List 元素 JSON 字符串。字段顺序与写侧约定保持一致。
     */
    private String toOnlineUserJson(SocialClueRecord row) {
        try {
            return objectMapper.writeValueAsString(new ClueJsonView(
                    ClueChannel.ONLINE_USER.code,
                    row.getUniqueId(),
                    row.getDisplayName(),
                    null,
                    row.getTimestampMs()));
        } catch (Exception e) {
            log.warn("序列化 online_user 线索 DB 行失败, id={}", row.getId(), e);
            return "{}";
        }
    }

    private String toLiveCommentJson(SocialClueRecord row) {
        try {
            return objectMapper.writeValueAsString(new ClueJsonView(
                    ClueChannel.LIVE_COMMENT.code,
                    row.getUniqueId(),
                    row.getDisplayName(),
                    row.getComment(),
                    row.getTimestampMs()));
        } catch (Exception e) {
            log.warn("序列化 live_comment 线索 DB 行失败, id={}", row.getId(), e);
            return "{}";
        }
    }

    // ============================================================
    // 公开 DTO —— 给 ProjectBriefingExportService / WaterLevelWebSocketHandler 复用
    // ============================================================

    /**
     * unique_id → UserCounter 包装（Map 子类，限定键类型 + 自带 displayName 字段）。
     */
    public static class UserCounterMap extends java.util.LinkedHashMap<String, UserCounter> {
        private static final long serialVersionUID = 1L;
    }

    public static class UserCounter {
        public final String displayName;
        public final String uniqueId;
        public long count = 0;

        public UserCounter(String displayName, String uniqueId) {
            this.displayName = displayName;
            this.uniqueId = uniqueId;
        }
    }

    public static class LiveCommentEntry {
        public String uniqueId;
        public String displayName;
        public String comment;
        public LocalDateTime timestamp;

        public LocalDateTime getTimestamp() {
            return timestamp;
        }
    }

    /**
     * 口碑维护：小红书文章互动明细元素（对应 Redis xhs_article 的一条 JSON）。
     */
    public static class XhsArticleEntry {
        /** 平台账号 ID（Redis JSON: account_id） */
        public String accountId;
        /** 设备 IP（Redis JSON: device_ip） */
        public String deviceIp;
        /** 动作类型（Redis JSON: action，如 like / comment / collect） */
        public String action;
        /** 文章标题（Redis JSON: article_title） */
        public String articleTitle;
        /** 文章作者用户 ID（Redis JSON: author_user_id） */
        public String authorUserId;
        /** 评论内容（Redis JSON: comment） */
        public String comment;
        /** 点赞数（Redis JSON: like_count） */
        public long likeCount;
        /** 收藏数（Redis JSON: collect_count） */
        public long collectCount;
        /** 评论数（Redis JSON: comment_count） */
        public long commentCount;
        /** 原始毫秒时间戳（Redis JSON: timestamp） */
        public long timestampMs;
        /** 互动时间（timestamp 为 0 时为 null） */
        public LocalDateTime timestamp;
    }

    /**
     * 渠道枚举，封装 Redis JSON channel 字段值。
     */
    public enum ClueChannel {
        ONLINE_USER("online_user"),
        LIVE_COMMENT("live_comment");

        public final String code;

        ClueChannel(String code) {
            this.code = code;
        }
    }

    /**
     * Redis JSON 元素视图（用 record 表达构造便捷）。
     */
    private record ClueJsonView(String channel, String unique_id, String display_name,
                                String comment, Long timestamp) {
    }

    // ============================================================
    // 观测指标 getter
    // ============================================================

    public long getLastSnapshotElapsedMs() {
        return lastSnapshotElapsedMs.get();
    }

    public long getLastSnapshotProjectCount() {
        return lastSnapshotProjectCount.get();
    }

    public long getLastSnapshotUpsertCount() {
        return lastSnapshotUpsertCount.get();
    }

    /**
     * 单元测试 / 调试用：主动触发一次快照（不影响周期调度）。
     */
    public void snapshotNow() {
        snapshotAll();
    }
}

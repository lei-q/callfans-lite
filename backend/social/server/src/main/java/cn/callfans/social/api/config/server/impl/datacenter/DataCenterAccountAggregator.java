package cn.callfans.social.api.config.server.impl.datacenter;

import cn.callfans.social.api.config.api.entities.*;
import cn.callfans.social.api.config.api.repository.*;
import cn.callfans.social.api.config.api.vo.datacenter.GroupCountVO;
import cn.callfans.social.api.config.api.vo.datacenter.MeasurePointAggregateVO;
import cn.callfans.social.api.config.api.vo.datacenter.PostMetricAggVO;
import cn.callfans.social.api.config.api.vo.datacenter.UserInfoSnapshotVO;
import cn.callfans.social.api.config.api.vo.datacenter.TrafficAggregateVO;
import cn.callfans.social.api.config.api.vo.datacenter.UserInfoAggregateVO;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.http.HttpRequest;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 数据中心账号聚合器。
 * <p>
 * 替代原 selectAccountDataPage 的 5-JOIN + 3-派生表 单体 SQL,改为多查询 + Java 端聚合:
 * </p>
 * <pre>
 *   1) social_account 过滤+分页        → AccountRepository.page()             (LambdaQueryWrapper)
 *   2) 流量分析 + 测点 per account_id  → social_post_metrics 一次 SQL GROUP BY(SUM/COUNT/AVG),Java 只做格式化
 *   3) 用户信息聚合 per account_id     → Lite: SQLite social_s_xhs_user_info_ocr(每账号走 (account_id,collection_time) 索引取最新/基线)
 *                                        非 Lite(callfans.tdengine.url 非空): sma_metrics.user_metrics (TDengine, HTTP)
 *   4) 设备信息 per device_ip          → IMobileDeviceService.list()           (LambdaQueryWrapper,分块 IN)
 *   5) 套件信息 per account_id         → AccountSuiteOrgRepository + MobileSuiteRepository(分块 IN)
 *   6) 社群数 per account_id           → social_internet_public_opinion_analysis 一次 SQL GROUP BY COUNT(DISTINCT)
 * </pre>
 *
 * @author lay
 */
@Slf4j
@Component
public class DataCenterAccountAggregator {

    @Resource
    private DataOverviewTrafficAnalysisRepository dataOverviewTrafficAnalysisRepository;

    @Resource
    private AnalysisDataRepository analysisDataRepository;

    @Resource
    private AccountSuiteOrgRepository accountSuiteOrgRepository;

    @Resource
    private MobileSuiteRepository mobileSuiteRepository;

    @Resource
    private IMobileDeviceService mobileDeviceService;

    // ============================================================
    // TDengine 配置(sma_metrics 用户指标超级表)
    // ============================================================
    @Value("${callfans.tdengine.url:http://172.25.0.30:6041}")
    private String tdengineUrl;

    @Value("${callfans.tdengine.database:sma_metrics}")
    private String tdengineDatabase;

    @Value("${callfans.tdengine.username:root}")
    private String tdengineUsername;

    @Value("${callfans.tdengine.password:taosdata}")
    private String tdenginePassword;

    @Value("${callfans.tdengine.timeout:10000}")
    private int tdengineTimeout;

    /**
     * 账号用户指标(粉丝/关注/互动)数据源开关:
     * <ul>
     *   <li>auto(默认):callfans.tdengine.url 为空 → sqlite(Lite);非空 → tdengine</li>
     *   <li>sqlite:强制读本机 SQLite 表 social_s_xhs_user_info_ocr</li>
     *   <li>tdengine:强制走 TDengine HTTP(原逻辑)</li>
     * </ul>
     */
    @Value("${callfans.datacenter.user-metrics-source:auto}")
    private String userMetricsSource;

    /** IN 列表分块大小(避开 SQLite/MySQL 单语句变量上限,UNION ALL 驱动行也不超过复合查询上限)。 */
    private static final int IN_CHUNK = 400;

    /**
     * TDengine ts 时间格式(毫秒精度)。
     */
    private static final DateTimeFormatter TS_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    public AccountSuiteOrgRepository getAccountSuiteOrgRepository() {
        return accountSuiteOrgRepository;
    }

    public IMobileDeviceService getMobileDeviceService() {
        return mobileDeviceService;
    }

    /**
     * 是否从本机 SQLite 读取账号用户指标(Lite);否则走 TDengine。
     */
    public boolean useSqliteUserMetrics() {
        String mode = userMetricsSource == null ? "auto" : userMetricsSource.trim().toLowerCase(Locale.ROOT);
        switch (mode) {
            case "sqlite":
                return true;
            case "tdengine":
                return false;
            default:
                return StrUtil.isBlank(tdengineUrl);
        }
    }

    /**
     * 账号列表行集:时间范围内「social_post_metrics 有数据」∪「账号快照(user_info_ocr)有数据」的账号 ID。
     * 平台过滤只作用于作品表(source_type=appId);快照表按账号 ID 关联 social_account.app_id 过滤(由调用方完成)。
     */
    public Set<String> queryCandidateAccountIds(String appId, LocalDateTime startTime, LocalDateTime endTime) {
        Set<String> ids = new LinkedHashSet<>();
        List<String> fromMetrics = dataOverviewTrafficAnalysisRepository.selectPostMetricAccountIds(appId, startTime, endTime);
        if (CollUtil.isNotEmpty(fromMetrics)) {
            fromMetrics.stream().filter(StrUtil::isNotBlank).forEach(ids::add);
        }
        if (useSqliteUserMetrics()) {
            List<String> fromSnapshots = dataOverviewTrafficAnalysisRepository.selectUserInfoAccountIds(startTime, endTime);
            if (CollUtil.isNotEmpty(fromSnapshots)) {
                fromSnapshots.stream().filter(StrUtil::isNotBlank).forEach(ids::add);
            }
        }
        return ids;
    }

    /**
     * 作品指标按账号一次 SQL 聚合(SUM/COUNT/AVG),分块 IN。
     * 流量分析(aggregateTraffic)与测点(aggregateMeasurePoints)都由它派生,账号页只需调用一次。
     * <p>
     * 数据源:采集脚本落库 social_post_metrics (只存最新态, upsert),唯一键 (source_type, url_hash),无需额外去重。
     * </p>
     */
    public Map<String, PostMetricAggVO> queryPostMetricAgg(List<String> accountIds,
                                                           String sourceType,
                                                           LocalDateTime startTime,
                                                           LocalDateTime endTime) {
        if (CollUtil.isEmpty(accountIds)) {
            return Collections.emptyMap();
        }
        Map<String, PostMetricAggVO> result = new HashMap<>(accountIds.size() * 2);
        for (List<String> chunk : CollUtil.split(accountIds, IN_CHUNK)) {
            List<PostMetricAggVO> rows = dataOverviewTrafficAnalysisRepository.aggregatePostMetricsByAccount(
                    chunk, sourceType, startTime, endTime);
            if (rows != null) {
                for (PostMetricAggVO row : rows) {
                    if (StrUtil.isNotBlank(row.getAccountId())) {
                        result.put(row.getAccountId(), row);
                    }
                }
            }
        }
        return result;
    }

    /**
     * 流量分析聚合 per account_id。
     * interactions = 点赞+收藏+评论+分享;clickRate/avgWatchDuration/completeRate = 各帖子对应值的平均;
     * interactionRate = interactions / totalViews * 100。
     */
    public Map<String, TrafficAggregateVO> aggregateTraffic(List<String> accountIds,
                                                             String sourceType,
                                                             LocalDateTime startTime,
                                                             LocalDateTime endTime) {
        return toTraffic(queryPostMetricAgg(accountIds, sourceType, startTime, endTime));
    }

    /** 由作品聚合行派生流量分析。 */
    public Map<String, TrafficAggregateVO> toTraffic(Map<String, PostMetricAggVO> aggMap) {
        if (aggMap.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, TrafficAggregateVO> result = new HashMap<>(aggMap.size() * 2);
        for (Map.Entry<String, PostMetricAggVO> entry : aggMap.entrySet()) {
            PostMetricAggVO a = entry.getValue();
            long interactions = nz(a.getInteractions());
            long totalViews = nz(a.getTotalViews());
            TrafficAggregateVO vo = new TrafficAggregateVO();
            vo.setAccountId(entry.getKey());
            vo.setInteractions(interactions);
            vo.setTotalViews(totalViews);
            vo.setTotalPosts((int) nz(a.getTotalPosts()));
            vo.setTotalComments(nz(a.getTotalComments()));
            vo.setTotalLikes(nz(a.getTotalLikes()));
            vo.setTotalCollects(nz(a.getTotalCollects()));
            vo.setClickRate(formatDecimal(nz(a.getAvgClickRate())));
            vo.setAvgWatchDuration(formatDecimal(nz(a.getAvgWatchDuration())));
            vo.setCompleteRate(formatDecimal(nz(a.getAvgCompletionRate())));
            // 互动率:对应原 SQL ROUND((interactions / NULLIF(total_views, 0)) * 100, 2)
            vo.setInteractionRate(totalViews > 0
                    ? formatDecimal((double) interactions / totalViews * 100.0)
                    : "0.00");
            vo.setMaxCollectionTime(a.getMaxCollectionTime());
            result.put(entry.getKey(), vo);
        }
        return result;
    }

    /**
     * 用户信息聚合 per account_id。
     * <p>
     * 数据源:Lite 读 SQLite social_s_xhs_user_info_ocr;非 Lite 读 TDengine sma_metrics.user_metrics。
     * 业务:取 ≤ 结束日(含当天)的最新一条 + &lt; 起始日的最近一条,粉丝增量 = max(0, latest.fans - baseline.fans),
     * 没有 baseline 则为 0。若 latest 早于区间起点,两次查询会返回同一行,差值自然为 0。
     * </p>
     */
    public Map<String, UserInfoAggregateVO> aggregateUserInfo(List<String> accountIds,
                                                              LocalDateTime startTime,
                                                              LocalDateTime endTime) {
        if (CollUtil.isEmpty(accountIds)) {
            return Collections.emptyMap();
        }
        Map<String, UserMetricSnapshot> latestMap;
        Map<String, UserMetricSnapshot> baselineMap;
        if (useSqliteUserMetrics()) {
            // latest: collection_time < 结束日次日 00:00:00(含当天);baseline: collection_time < 起始日 00:00:00
            latestMap = querySqliteSnapshots(accountIds, null, endTime);
            if (latestMap.isEmpty()) {
                return Collections.emptyMap();
            }
            baselineMap = startTime != null
                    ? querySqliteSnapshots(new ArrayList<>(latestMap.keySet()), startTime, null)
                    : Collections.emptyMap();
        } else {
            // 1. latest: ts <= endTime(含当天)
            LocalDateTime endTimeInclusive = endTime != null ? endTime.plusDays(1).minusSeconds(1) : null;
            latestMap = queryUserMetricsSnapshot(accountIds, null, endTimeInclusive);
            if (latestMap.isEmpty()) {
                return Collections.emptyMap();
            }
            // 2. baseline: ts < startTime
            baselineMap = startTime != null
                    ? queryUserMetricsSnapshot(accountIds, startTime, null)
                    : Collections.emptyMap();
        }

        Map<String, UserInfoAggregateVO> result = new HashMap<>(latestMap.size());
        for (Map.Entry<String, UserMetricSnapshot> entry : latestMap.entrySet()) {
            String accountId = entry.getKey();
            UserMetricSnapshot latest = entry.getValue();
            UserMetricSnapshot baseline = baselineMap.get(accountId);

            long followerLatest = latest.followerCount;
            long followerPre = baseline != null ? baseline.followerCount : followerLatest;
            long fansIncrement = Math.max(0L, followerLatest - followerPre);

            UserInfoAggregateVO vo = new UserInfoAggregateVO();
            vo.setAccountId(accountId);
            vo.setNickname(latest.nickname);
            vo.setLatestFans((int) followerLatest);
            vo.setLatestFollows((int) latest.followingCount);
            vo.setLatestInteraction((int) latest.likeCount);
            vo.setFansIncrement((int) fansIncrement);
            result.put(accountId, vo);
        }
        return result;
    }

    /**
     * 查询账号最新用户指标快照(不限时间区间),供热帖/其他数据页补昵称、关注数。
     */
    public Map<String, UserInfoAggregateVO> queryLatestUserInfo(List<String> accountIds) {
        if (CollUtil.isEmpty(accountIds)) {
            return Collections.emptyMap();
        }
        Map<String, UserMetricSnapshot> snapshots = useSqliteUserMetrics()
                ? querySqliteSnapshots(accountIds, null, null)
                : queryUserMetricsSnapshot(accountIds, null, null);
        if (snapshots.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, UserInfoAggregateVO> result = new HashMap<>(snapshots.size());
        snapshots.forEach((accountId, snap) -> {
            UserInfoAggregateVO vo = new UserInfoAggregateVO();
            vo.setAccountId(accountId);
            vo.setNickname(snap.nickname);
            vo.setLatestFans((int) snap.followerCount);
            vo.setLatestFollows((int) snap.followingCount);
            vo.setLatestInteraction((int) snap.likeCount);
            vo.setFansIncrement(0);
            result.put(accountId, vo);
        });
        return result;
    }

    /**
     * SQLite 账号快照:每个账号取最新一行(collection_time DESC, rowid DESC)。
     * 字段对应:followerCount←fans,followingCount←follows,likeCount←interaction。
     *
     * @param beforeDay 取该日 00:00:00 之前(不含)的最新一行;null 不限
     * @param untilDay  取该日(含当天)之前的最新一行;null 不限
     */
    private Map<String, UserMetricSnapshot> querySqliteSnapshots(List<String> accountIds,
                                                                  LocalDateTime beforeDay,
                                                                  LocalDateTime untilDay) {
        if (CollUtil.isEmpty(accountIds)) {
            return Collections.emptyMap();
        }
        Map<String, UserMetricSnapshot> result = new HashMap<>(accountIds.size() * 2);
        for (List<String> chunk : CollUtil.split(accountIds, IN_CHUNK)) {
            List<UserInfoSnapshotVO> rows;
            try {
                rows = dataOverviewTrafficAnalysisRepository.selectUserInfoSnapshots(chunk, beforeDay, untilDay);
            } catch (Exception e) {
                log.warn("[DataCenter] user_info_ocr 快照查询失败, accountIds={}, err={}", chunk.size(), e.getMessage());
                continue;
            }
            if (rows == null) {
                continue;
            }
            for (UserInfoSnapshotVO row : rows) {
                if (StrUtil.isBlank(row.getAccountId())) {
                    continue;
                }
                UserMetricSnapshot snap = new UserMetricSnapshot();
                snap.nickname = row.getNickname();
                snap.followerCount = nz(row.getFans());
                snap.followingCount = nz(row.getFollows());
                snap.likeCount = nz(row.getInteraction());
                result.put(row.getAccountId(), snap);
            }
        }
        return result;
    }

    /**
     * 查询 TDengine user_metrics 快照,每个 account_id 只保留最新一行。
     *
     * @param accountIds 账号 ID 列表
     * @param before     上界(不含),即 ts &lt; before;可为 null
     * @param until      上界(含),即 ts &lt;= until;可为 null
     */
    private Map<String, UserMetricSnapshot> queryUserMetricsSnapshot(List<String> accountIds,
                                                                      LocalDateTime before,
                                                                      LocalDateTime until) {
        if (CollUtil.isEmpty(accountIds) || StrUtil.isBlank(tdengineUrl)) {
            return Collections.emptyMap();
        }
        // 1. 拼 SQL: account_id 为 TDengine 标签(字符串),使用 IN (...) 过滤
        StringBuilder sb = new StringBuilder(256);
        sb.append("SELECT ts, account_id, nickname, follower_count, following_count, like_count FROM ")
                .append(tdengineDatabase).append(".user_metrics WHERE account_id IN (");
        for (int i = 0; i < accountIds.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append('\'').append(escapeSql(accountIds.get(i))).append('\'');
        }
        sb.append(')');
        if (before != null) {
            sb.append(" AND ts < '").append(before.format(TS_FORMAT)).append('\'');
        }
        if (until != null) {
            sb.append(" AND ts <= '").append(until.format(TS_FORMAT)).append('\'');
        }
        // ts 降序,首行即最新
        sb.append(" ORDER BY ts DESC LIMIT ").append(Math.max(2000, accountIds.size() * 200));

        // 2. POST <url>/rest/sql/<db>,Basic Auth
        String sql = sb.toString();
        String auth = Base64.getEncoder().encodeToString(
                (tdengineUsername + ":" + tdenginePassword).getBytes(StandardCharsets.UTF_8));
        String response;
        try {
            response = HttpRequest.post(StrUtil.removeSuffix(tdengineUrl, "/") + "/rest/sql/" + tdengineDatabase)
                    .header("Authorization", "Basic " + auth)
                    .contentType("text/plain")
                    .charset(StandardCharsets.UTF_8)
                    .timeout(tdengineTimeout)
                    .body(sql)
                    .execute()
                    .body();
        } catch (Exception e) {
            log.warn("[TDengine] user_metrics 查询失败, accountIds={}, err={}", accountIds.size(), e.getMessage());
            return Collections.emptyMap();
        }

        // 3. 解析 {"code":0,"column_meta":[...],"data":[[...]],"rows":n}
        Map<String, UserMetricSnapshot> result = new HashMap<>(accountIds.size() * 2);
        try {
            JSONObject json = JSONUtil.parseObj(response);
            if (json.getInt("code", -1) != 0) {
                log.warn("[TDengine] user_metrics 返回非 0 code: {}", json.getStr("desc"));
                return Collections.emptyMap();
            }
            JSONArray data = json.getJSONArray("data");
            if (data == null || data.isEmpty()) {
                return Collections.emptyMap();
            }
            for (int i = 0; i < data.size(); i++) {
                JSONArray row = data.getJSONArray(i);
                if (row == null || row.size() < 6) {
                    continue;
                }
                String accountId = row.getStr(1);
                if (StrUtil.isBlank(accountId) || result.containsKey(accountId)) {
                    // ts DESC,同账号首行即最新
                    continue;
                }
                UserMetricSnapshot snap = new UserMetricSnapshot();
                snap.nickname = row.getStr(2);
                snap.followerCount = row.getLong(3, 0L);
                snap.followingCount = row.getLong(4, 0L);
                snap.likeCount = row.getLong(5, 0L);
                result.put(accountId, snap);
            }
        } catch (Exception e) {
            log.warn("[TDengine] user_metrics 响应解析失败: {}", e.getMessage());
            return Collections.emptyMap();
        }
        return result;
    }

    private static String escapeSql(String s) {
        return s == null ? "" : s.replace("'", "''");
    }

    /**
     * TDengine user_metrics 单账号最新快照。
     */
    private static class UserMetricSnapshot {
        private String nickname;
        private long followerCount;
        private long followingCount;
        private long likeCount;
    }

    /**
     * 测点聚合 per account_id。
     * <p>
     * 数据源:采集脚本落库 social_post_metrics(旧 measure_point_data 已废弃)。
     * 业务派生:
     * posts = 作品行数;comments = SUM(评论);flowing = SUM(涨粉);
     * actives 无对应数据源,固定 0。
     * </p>
     */
    public Map<String, MeasurePointAggregateVO> aggregateMeasurePoints(List<String> accountIds,
                                                                       String appId,
                                                                       LocalDateTime startTime,
                                                                       LocalDateTime endTime) {
        return toMeasurePoints(queryPostMetricAgg(accountIds, appId, startTime, endTime));
    }

    /** 由作品聚合行派生测点。 */
    public Map<String, MeasurePointAggregateVO> toMeasurePoints(Map<String, PostMetricAggVO> aggMap) {
        if (aggMap.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, MeasurePointAggregateVO> result = new HashMap<>(aggMap.size() * 2);
        for (Map.Entry<String, PostMetricAggVO> entry : aggMap.entrySet()) {
            PostMetricAggVO a = entry.getValue();
            MeasurePointAggregateVO vo = new MeasurePointAggregateVO();
            vo.setAccountId(entry.getKey());
            vo.setActives(0L);
            vo.setPosts((int) nz(a.getTotalPosts()));
            vo.setComments((int) nz(a.getTotalComments()));
            vo.setFlowing((int) nz(a.getFollowersGained()));
            result.put(entry.getKey(), vo);
        }
        return result;
    }

    /**
     * 社群数聚合 per account_id:一次 SQL GROUP BY COUNT(DISTINCT group_name),不再把行拉进 Java。
     * startTime / endTime 均为 null 时统计账号全部历史(账号页展示口径)。
     */
    public Map<String, Integer> aggregateGroupCounts(List<String> accountIds,
                                                      LocalDateTime startTime,
                                                      LocalDateTime endTime) {
        if (CollUtil.isEmpty(accountIds)) {
            return Collections.emptyMap();
        }
        Map<String, Integer> result = new HashMap<>(accountIds.size() * 2);
        for (List<String> chunk : CollUtil.split(accountIds, IN_CHUNK)) {
            List<GroupCountVO> rows = dataOverviewTrafficAnalysisRepository.selectGroupCounts(chunk, startTime, endTime);
            if (rows != null) {
                for (GroupCountVO row : rows) {
                    if (row.getAccountId() != null && row.getGroupNum() != null) {
                        result.put(row.getAccountId(), row.getGroupNum());
                    }
                }
            }
        }
        return result;
    }

    /**
     * 设备信息 per device_ip。
     */
    public Map<String, MobileDevice> fetchDevicesByIps(List<String> deviceIps) {
        if (CollUtil.isEmpty(deviceIps)) {
            return Collections.emptyMap();
        }
        Map<String, MobileDevice> result = new HashMap<>(deviceIps.size() * 2);
        for (List<String> chunk : CollUtil.split(deviceIps, IN_CHUNK)) {
            mobileDeviceService.list(new LambdaQueryWrapper<MobileDevice>().in(MobileDevice::getDeviceIp, chunk))
                    .forEach(d -> result.putIfAbsent(d.getDeviceIp(), d));
        }
        return result;
    }

    /**
     * 套件信息(account_id → suite_name)。
     */
    public Map<String, String> fetchSuiteNamesByAccountIds(List<String> accountIds) {
        if (CollUtil.isEmpty(accountIds)) {
            return Collections.emptyMap();
        }
        // 1. account_id → suite_id
        List<AccountSuiteOrg> orgs = new ArrayList<>();
        for (List<Long> chunk : CollUtil.split(toLongList(accountIds), IN_CHUNK)) {
            orgs.addAll(accountSuiteOrgRepository.getService().list(
                    new LambdaQueryWrapper<AccountSuiteOrg>().in(AccountSuiteOrg::getAccountId, chunk)));
        }
        if (CollUtil.isEmpty(orgs)) {
            return Collections.emptyMap();
        }
        Map<String, Long> suiteIdByAccountId = orgs.stream()
                .collect(Collectors.toMap(
                        o -> String.valueOf(o.getAccountId()),
                        AccountSuiteOrg::getSuiteId,
                        (a, b) -> a));

        // 2. suite_id → suite_name
        List<Long> suiteIds = suiteIdByAccountId.values().stream().distinct().collect(Collectors.toList());
        Map<Long, String> suiteNameById = mobileSuiteRepository.getService().list(
                        new LambdaQueryWrapper<MobileSuite>().in(MobileSuite::getId, suiteIds))
                .stream()
                .collect(Collectors.toMap(MobileSuite::getId, MobileSuite::getSuiteName, (a, b) -> a));

        // 3. account_id → suite_name
        Map<String, String> result = new HashMap<>(suiteIdByAccountId.size());
        for (Map.Entry<String, Long> e : suiteIdByAccountId.entrySet()) {
            String name = suiteNameById.get(e.getValue());
            if (name != null) {
                result.put(e.getKey(), name);
            }
        }
        return result;
    }

    // ============================================================
    // 辅助方法
    // ============================================================

    private static long nz(Long v) {
        return v == null ? 0L : v;
    }

    private static double nz(Double v) {
        return v == null ? 0.0 : v;
    }

    private static String formatDecimal(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) {
            return "0.00";
        }
        return String.format(Locale.ROOT, "%.2f", v);
    }

    /**
     * List&lt;String&gt; → List&lt;Long&gt; 转换。用于 accountId 字段为 Long 类型的实体(MeasurePointData / AccountSuiteOrg / InternetPublicOpinionAnalysis)。
     */
    private static List<Long> toLongList(List<String> strIds) {
        if (CollUtil.isEmpty(strIds)) {
            return Collections.emptyList();
        }
        List<Long> out = new ArrayList<>(strIds.size());
        for (String s : strIds) {
            try {
                out.add(Long.parseLong(s));
            } catch (NumberFormatException ignore) {
                // 跳过非法 id
            }
        }
        return out;
    }
}

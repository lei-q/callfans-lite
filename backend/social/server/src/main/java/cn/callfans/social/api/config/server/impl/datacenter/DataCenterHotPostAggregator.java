package cn.callfans.social.api.config.server.impl.datacenter;

import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.social.api.config.api.dto.datacenter.AccountsDataFindDTO;
import cn.callfans.social.api.config.api.dto.datacenter.AccountsOtherDataFindDTO;
import cn.callfans.social.api.config.api.entities.Account;
import cn.callfans.social.api.config.api.entities.AccountSuiteOrg;
import cn.callfans.social.api.config.api.entities.DataCenterOverviewHotPostAll;
import cn.callfans.social.api.config.api.entities.DataOverviewTrafficAnalysis;
import cn.callfans.social.api.config.api.entities.SystemTask;
import cn.callfans.social.api.config.api.entities.SystemTaskLog;
import cn.callfans.social.api.config.api.enums.MobileTaskCategory;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import cn.callfans.social.api.config.api.repository.AccountSuiteOrgRepository;
import cn.callfans.social.api.config.api.repository.DataOverviewTrafficAnalysisRepository;
import cn.callfans.social.api.config.api.repository.SystemTaskLogRepository;
import cn.callfans.social.api.config.api.repository.SystemTaskRepository;
import cn.callfans.social.api.config.api.vo.datacenter.UserInfoAggregateVO;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 数据中心热帖 / 其他数据聚合器。
 * <p>
 * 替代原 {@code selectAccountHotPostDataPage} / {@code selectOtherPostDataPage} 的多 JOIN + 嵌套
 * ROW_NUMBER 单体 SQL,改为多查询 + Java 端聚合:
 * </p>
 * <pre>
 *   Query A:social_post_metrics                    (LambdaQueryWrapper,只存最新态)
 *   Query B:账号最新快照 per account_id             (Lite: SQLite user_info_ocr 每账号索引取最新;否则 TDengine)
 *   Query C:social_system_task_log + system_task    (FT only,按 post_link = ocr.url)
 *   Query D:social_account                          (hotpost only)
 *   Query E:mobile_device(suiteName 仅过滤,不展示,只查 account_suite_org) (hotpost only)
 *   Java 端:dedupByUrl → merge → dedupByWorkUrl → sort
 * </pre>
 * <p>
 * 与 {@link DataCenterAccountAggregator} 的区别:粒度是按作品(ocr.id),不是按账号;
 * 因此 merge 时把 5 张表的字段拼成一行 {@link DataCenterOverviewHotPostAll}。
 * </p>
 *
 * @author lay
 */
@Slf4j
@Component
public class DataCenterHotPostAggregator {

    /** IN 列表分块大小(避开单语句变量上限)。 */
    private static final int IN_CHUNK = 500;

    @Resource
    private DataOverviewTrafficAnalysisRepository dataOverviewTrafficAnalysisRepository;

    @Resource
    private DataCenterAccountAggregator dataCenterAccountAggregator;

    @Resource
    private AccountRepository accountRepository;

    @Resource
    private AccountSuiteOrgRepository accountSuiteOrgRepository;

    @Resource
    private SystemTaskLogRepository systemTaskLogRepository;

    @Resource
    private SystemTaskRepository systemTaskRepository;

    @Resource
    private IMobileDeviceService mobileDeviceService;

    // ============================================================
    // Public 入口
    // ============================================================

    /**
     * findAccountHotPostDataPage 入口:返回排序+去重后的全量 List + 过滤前 total。
     * 切片由 service 层处理(沿用旧的"钉到最后一页/补足/找有效页"逻辑)。
     */
    public AggregationResult aggregateHotPost(AccountsDataFindDTO dto,
                                              List<String> lockIds,
                                              List<String> userAccountIds) {
        // 跨表预解析 suiteName / deviceNum → accountId 集合,跟 userAccountIds 取交集
        Set<String> resolvedAccountIds = resolveHotPostAccountIds(dto, userAccountIds);
        if (resolvedAccountIds != null && resolvedAccountIds.isEmpty()) {
            return AggregationResult.empty();
        }

        // Query A: 主 ocr 行
        List<DataOverviewTrafficAnalysis> ocrRows = queryOcrRows(
                dto.getAppId(),
                userAccountIds,
                resolvedAccountIds,
                dto.getStartTime(),
                dto.getEndTime(),
                dto.getAccountId(),
                /*hotpostLike=*/ true);
        if (ocrRows.isEmpty()) {
            return AggregationResult.empty();
        }

        // 内层 dedup by url
        Map<String, DataOverviewTrafficAnalysis> dedupedByUrl = dedupByUrl(ocrRows);
        List<DataOverviewTrafficAnalysis> dedupedList = new ArrayList<>(dedupedByUrl.values());

        // 收集 account_id 和 url 集合,准备 Query B / C
        List<String> accIds = dedupedList.stream()
                .map(DataOverviewTrafficAnalysis::getAccountId)
                .filter(StrUtil::isNotBlank).distinct().collect(Collectors.toList());

        // Query B: 用户指标快照(TDengine sma_metrics.user_metrics) per account_id
        Map<String, UserInfoAggregateVO> uiByAccount = dataCenterAccountAggregator.queryLatestUserInfo(accIds);

        // Query C: system_task_log + system_task
        Map<String, StlJoinVO> stlByUrl = querySystemTaskJoin(dedupedList);

        // Query D: social_account
        Map<String, Account> accountById = queryAccounts(accIds);

        // Query E: mobile_device(suiteName 仅为过滤,不展示,跳过 suite 名称查询)
        Map<String, MobileDevice> deviceByIp = accountById.isEmpty()
                ? Collections.emptyMap()
                : queryMobileDevices(accountById.values());

        // url-based deleteIds 排除(原 SQL:url NOT IN (SELECT url WHERE id IN deleteIds))
        Set<String> excludedUrls = excludedUrlsByDeleteIds(ocrRows, dto);

        // 合并 → DataCenterOverviewHotPostAll
        List<DataCenterOverviewHotPostAll> merged = new ArrayList<>();
        for (DataOverviewTrafficAnalysis ocr : dedupedList) {
            // INNER JOIN social_account:account 不存在则跳过
            Account account = accountById.get(ocr.getAccountId());
            if (account == null) {
                continue;
            }
            // url 被 deleteIds 间接排除 → 跳过
            if (excludedUrls.contains(ocr.getUrl())) {
                continue;
            }

            DataCenterOverviewHotPostAll row = new DataCenterOverviewHotPostAll();
            row.setId(ocr.getId());
            row.setAccountId(ocr.getAccountId());
            row.setTitle(ocr.getTitle());
            row.setWorkUrl(ocr.getUrl());
            row.setWorkType(ocr.getType());
            row.setExposures(ocr.getExposureCount());
            row.setUpdateTime(ocr.getCollectionTime());
            row.setViews(ocr.getViewCount());
            row.setLikes(ocr.getLikes());
            row.setComments(ocr.getComments());
            row.setCollects(ocr.getCollects());
            row.setShares(ocr.getShares());
            row.setFansIncrements(ocr.getFollowersGained());
            row.setSourceHomepage(ocr.getSourceHomepage());
            row.setAvgWatchDuration(roundDecimal(ocr.getAvgWatchDuration()));
            row.setClickRate(roundDecimal(ocr.getClickRate()));
            row.setCompleteRate(ocr.getCompletionRate() == null || ocr.getCompletionRate().isBlank()
                    ? "0.00" : roundDecimal(ocr.getCompletionRate()));

            // ui merge (TDengine 最新快照)
            UserInfoAggregateVO ui = uiByAccount.get(ocr.getAccountId());
            if (ui != null) {
                row.setNickName(ui.getNickname());
            }
            int follows = ui != null && ui.getLatestFollows() != null ? ui.getLatestFollows() : 0;

            // stl + st merge
            StlJoinVO stl = stlByUrl.get(ocr.getUrl());
            if (stl != null) {
                row.setPublishTime(stl.getCreateTime());
                row.setWorkTag(stl.getTaskTag());
            }

            // account + device merge(设备档案缺失时用 social_post_metrics.device_ip 兜底)
            row.setDeviceIp(ocr.getDeviceIp());
            MobileDevice device = StrUtil.isNotBlank(account.getDeviceIp())
                    ? deviceByIp.get(account.getDeviceIp()) : null;
            if (device != null) {
                row.setDeviceIp(device.getDeviceIp());
                row.setDeviceStatus(device.getDeviceStatus());
                row.setDeviceId(device.getId() != null ? String.valueOf(device.getId()) : null);
                row.setDeviceIdx(device.getDeviceIdx());
                row.setDeviceNum(device.getDeviceNo());
                row.setDeviceAliases(device.getDeviceAliases());
                row.setConnIp(device.getConnIp());
                row.setConnPort(device.getConnPort());
            }

            // 计算:interactions / interactionRate / weightScore
            long likes = safeParseLong(ocr.getLikes());
            long collects = safeParseLong(ocr.getCollects());
            long comments = safeParseLong(ocr.getComments());
            long shares = safeParseLong(ocr.getShares());
            long views = safeParseLong(ocr.getViewCount());
            long interactions = likes + collects + comments + shares;
            row.setInteractions(String.valueOf(interactions));
            row.setInteractionRate(views > 0
                    ? formatDecimal((double) interactions / views * 100.0)
                    : "0.00");
            long weightScore = likes * 1L + collects * 1L + comments * 4L + shares * 4L + follows * 8L;
            row.setWeightScore(String.valueOf(weightScore));

            merged.add(row);
        }

        // 外层 dedup by workUrl(updateTime DESC, id DESC)
        List<DataCenterOverviewHotPostAll> finalRows = dedupByWorkUrl(merged);

        // 应用 deviceIds 过滤(lockIds 透出:锁定 ID 绕过)
        if (CollUtil.isNotEmpty(dto.getDeviceIds())) {
            Set<String> devIds = new HashSet<>(dto.getDeviceIds());
            finalRows = finalRows.stream()
                    .filter(r -> devIds.contains(r.getDeviceId()) || (CollUtil.isNotEmpty(lockIds) && lockIds.contains(r.getId())))
                    .collect(Collectors.toList());
        }

        // 排序:lockIds 优先 + 用户 sortFields + 默认 publishTime DESC, id ASC
        applySort(finalRows, dto.getSortFields(), lockIds);

        long total = finalRows.size();
        return new AggregationResult(total, finalRows);
    }

    /**
     * findAccountOtherDataPage 入口:social_account / mobile_device / suite 都是 LEFT JOIN,
     * account+device 预查询仅用于补设备展示字段,缺失不剔除行。accountId 用精确匹配。
     */
    public AggregationResult aggregateOtherPost(AccountsOtherDataFindDTO dto,
                                                List<String> lockIds,
                                                List<String> userAccountIds) {
        // Query A (精确匹配 accountId)
        List<DataOverviewTrafficAnalysis> ocrRows = queryOcrRows(
                dto.getAppId(),
                userAccountIds,
                /*resolvedAccountIds=*/ null,
                dto.getStartTime(),
                dto.getEndTime(),
                dto.getAccountId(),
                /*hotpostLike=*/ false);
        if (ocrRows.isEmpty()) {
            return AggregationResult.empty();
        }

        Map<String, DataOverviewTrafficAnalysis> dedupedByUrl = dedupByUrl(ocrRows);
        List<DataOverviewTrafficAnalysis> dedupedList = new ArrayList<>(dedupedByUrl.values());
        List<String> accIds = dedupedList.stream()
                .map(DataOverviewTrafficAnalysis::getAccountId)
                .filter(StrUtil::isNotBlank).distinct().collect(Collectors.toList());

        // Query B: 用户指标快照(TDengine sma_metrics.user_metrics)
        Map<String, UserInfoAggregateVO> uiByAccount = dataCenterAccountAggregator.queryLatestUserInfo(accIds);

        // Query C: stl + st
        Map<String, StlJoinVO> stlByUrl = querySystemTaskJoin(dedupedList);

        // Query D: social_account(仅用于补设备信息,缺失时不剔除行)
        Map<String, Account> accountById = queryAccounts(accIds);

        // Query E: mobile_device
        Map<String, MobileDevice> deviceByIp = accountById.isEmpty()
                ? Collections.emptyMap()
                : queryMobileDevices(accountById.values());

        // 合并
        List<DataCenterOverviewHotPostAll> merged = new ArrayList<>();
        for (DataOverviewTrafficAnalysis ocr : dedupedList) {
            DataCenterOverviewHotPostAll row = new DataCenterOverviewHotPostAll();
            row.setId(ocr.getId());
            row.setAccountId(ocr.getAccountId());
            row.setTitle(ocr.getTitle());
            row.setWorkUrl(ocr.getUrl());
            row.setWorkType(ocr.getType());
            row.setExposures(ocr.getExposureCount());
            row.setUpdateTime(ocr.getCollectionTime());
            row.setViews(ocr.getViewCount());
            row.setLikes(ocr.getLikes());
            row.setComments(ocr.getComments());
            row.setCollects(ocr.getCollects());
            row.setShares(ocr.getShares());
            row.setFansIncrements(ocr.getFollowersGained());
            row.setSourceHomepage(ocr.getSourceHomepage());
            row.setAvgWatchDuration(roundDecimal(ocr.getAvgWatchDuration()));
            row.setClickRate(roundDecimal(ocr.getClickRate()));
            row.setCompleteRate(ocr.getCompletionRate() == null || ocr.getCompletionRate().isBlank()
                    ? "0.00" : roundDecimal(ocr.getCompletionRate()));
            row.setRemark(ocr.getPostRemark());
            // social_post_metrics 自带 device_ip,先兜底再被 mobile_device 覆盖
            row.setDeviceIp(ocr.getDeviceIp());

            Account account = accountById.get(ocr.getAccountId());
            MobileDevice device = account != null && StrUtil.isNotBlank(account.getDeviceIp())
                    ? deviceByIp.get(account.getDeviceIp()) : null;
            if (device != null) {
                row.setDeviceIp(device.getDeviceIp());
                row.setDeviceStatus(device.getDeviceStatus());
                row.setDeviceId(device.getId() != null ? String.valueOf(device.getId()) : null);
                row.setDeviceIdx(device.getDeviceIdx());
                row.setDeviceNum(device.getDeviceNo());
                row.setDeviceAliases(device.getDeviceAliases());
                row.setConnIp(device.getConnIp());
                row.setConnPort(device.getConnPort());
            }

            UserInfoAggregateVO ui = uiByAccount.get(ocr.getAccountId());
            if (ui != null) {
                row.setNickName(ui.getNickname());
            }
            int follows = ui != null && ui.getLatestFollows() != null ? ui.getLatestFollows() : 0;

            StlJoinVO stl = stlByUrl.get(ocr.getUrl());
            if (stl != null) {
                row.setPublishTime(stl.getCreateTime());
                row.setWorkTag(stl.getTaskTag());
            }

            long likes = safeParseLong(ocr.getLikes());
            long collects = safeParseLong(ocr.getCollects());
            long comments = safeParseLong(ocr.getComments());
            long shares = safeParseLong(ocr.getShares());
            long views = safeParseLong(ocr.getViewCount());
            long interactions = likes + collects + comments + shares;
            row.setInteractions(String.valueOf(interactions));
            row.setInteractionRate(views > 0
                    ? formatDecimal((double) interactions / views * 100.0)
                    : "0.00");
            long weightScore = likes * 1L + collects * 1L + comments * 4L + shares * 4L + follows * 8L;
            row.setWeightScore(String.valueOf(weightScore));

            merged.add(row);
        }

        // 外层 dedup by workUrl
        List<DataCenterOverviewHotPostAll> finalRows = dedupByWorkUrl(merged);

        // deviceIds 过滤(LEFT JOIN:可能没 deviceId,锁定 ID 绕过)
        if (CollUtil.isNotEmpty(dto.getDeviceIds())) {
            Set<String> devIds = new HashSet<>(dto.getDeviceIds());
            finalRows = finalRows.stream()
                    .filter(r -> r.getDeviceId() == null
                            || devIds.contains(r.getDeviceId())
                            || (CollUtil.isNotEmpty(lockIds) && lockIds.contains(r.getId())))
                    .collect(Collectors.toList());
        }

        // 排序
        applySort(finalRows, dto.getSortFields(), lockIds);

        long total = finalRows.size();
        return new AggregationResult(total, finalRows);
    }

    // ============================================================
    // Query helpers
    // ============================================================

    /**
     * Query A: 主 ocr 行 → 改为从采集脚本 social_post_metrics 拉最新态。
     */
    private List<DataOverviewTrafficAnalysis> queryOcrRows(String appId,
                                                            List<String> userAccountIds,
                                                            Set<String> resolvedAccountIds,
                                                            LocalDateTime startTime,
                                                            LocalDateTime endTime,
                                                            String accountId,
                                                            boolean hotpostLike) {
        // 合并 accountIds 过滤条件
        List<String> finalAccountIds = new ArrayList<>();
        if (CollUtil.isNotEmpty(userAccountIds)) {
            finalAccountIds.addAll(userAccountIds);
        }
        if (resolvedAccountIds != null) {
            if (resolvedAccountIds.isEmpty()) {
                return Collections.emptyList();
            }
            // 两边都有 → 取交集
            if (!finalAccountIds.isEmpty()) {
                Set<String> userSet = new HashSet<>(finalAccountIds);
                resolvedAccountIds = new HashSet<>(resolvedAccountIds);
                resolvedAccountIds.retainAll(userSet);
                if (resolvedAccountIds.isEmpty()) {
                    return Collections.emptyList();
                }
                finalAccountIds = new ArrayList<>(resolvedAccountIds);
            } else {
                finalAccountIds = new ArrayList<>(resolvedAccountIds);
            }
        }

        String accountIdLike = null;
        if (StrUtil.isNotBlank(accountId)) {
            String trimmed = accountId.trim();
            if (hotpostLike) {
                accountIdLike = trimmed;
            } else {
                // 精确匹配 → 塞进 accountIds
                finalAccountIds.add(trimmed);
            }
        }

        if (finalAccountIds.isEmpty()) {
            return dataOverviewTrafficAnalysisRepository.selectPostMetrics(
                    null, appId, accountIdLike, null, startTime, endTime, null);
        }
        // 账号 IN 列表分块,避免超出单语句变量上限
        List<DataOverviewTrafficAnalysis> rows = new ArrayList<>();
        for (List<String> chunk : CollUtil.split(finalAccountIds, IN_CHUNK)) {
            rows.addAll(dataOverviewTrafficAnalysisRepository.selectPostMetrics(
                    chunk, appId, accountIdLike, null, startTime, endTime, null));
        }
        return rows;
    }

    /**
     * Query C: system_task_log(每个 postLink 取 createTime 最新)→ system_task(program_category=FT)。
     * 返回 Map(post_link → StlJoinVO{createTime, taskTag})。
     */
    private Map<String, StlJoinVO> querySystemTaskJoin(List<DataOverviewTrafficAnalysis> ocrRows) {
        List<String> urls = ocrRows.stream()
                .map(DataOverviewTrafficAnalysis::getUrl)
                .filter(StrUtil::isNotBlank).distinct().collect(Collectors.toList());
        if (urls.isEmpty()) {
            return Collections.emptyMap();
        }
        List<SystemTaskLog> stlRows = new ArrayList<>();
        for (List<String> chunk : CollUtil.split(urls, IN_CHUNK)) {
            stlRows.addAll(systemTaskLogRepository.getService().list(
                    new LambdaQueryWrapper<SystemTaskLog>().in(SystemTaskLog::getPostLink, chunk)));
        }
        if (stlRows.isEmpty()) {
            return Collections.emptyMap();
        }

        Set<String> stIds = stlRows.stream()
                .map(SystemTaskLog::getSystemTaskId)
                .filter(StrUtil::isNotBlank).collect(Collectors.toSet());
        Map<String, String> taskTagById;
        if (!stIds.isEmpty()) {
            taskTagById = new HashMap<>();
            for (List<String> chunk : CollUtil.split(stIds, IN_CHUNK)) {
                systemTaskRepository.getService().list(
                                new LambdaQueryWrapper<SystemTask>()
                                        .in(SystemTask::getId, chunk)
                                        .eq(SystemTask::getProgramCategory, MobileTaskCategory.FT))
                        .stream()
                        .filter(t -> t.getId() != null && t.getTaskTag() != null)
                        .forEach(t -> taskTagById.putIfAbsent(t.getId(), t.getTaskTag()));
            }
        } else {
            taskTagById = Collections.emptyMap();
        }

        // 按 postLink 分组,取 createTime DESC 第一条,只有 system_task_id 在 FT 表里时才返回
        Map<String, SystemTaskLog> bestByLink = new LinkedHashMap<>();
        stlRows.stream()
                .filter(s -> s.getPostLink() != null && s.getCreateTime() != null)
                .sorted(Comparator.comparing(SystemTaskLog::getCreateTime).reversed()
                        .thenComparing((SystemTaskLog s) -> {
                            try {
                                return s.getId() == null ? 0L : Long.parseLong(s.getId());
                            } catch (NumberFormatException ignore) {
                                return 0L;
                            }
                        }, Comparator.reverseOrder()))
                .forEach(s -> bestByLink.putIfAbsent(s.getPostLink(), s));

        Map<String, StlJoinVO> result = new HashMap<>();
        bestByLink.forEach((link, stl) -> {
            if (taskTagById.containsKey(stl.getSystemTaskId())) {
                StlJoinVO vo = new StlJoinVO();
                vo.setCreateTime(stl.getCreateTime());
                vo.setTaskTag(taskTagById.get(stl.getSystemTaskId()));
                result.put(link, vo);
            }
        });
        return result;
    }

    /**
     * Query D: social_account(对应 INNER JOIN deleted=0)。
     */
    private Map<String, Account> queryAccounts(List<String> accIds) {
        if (accIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<Long> longIds = toLongList(accIds);
        if (longIds.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, Account> result = new HashMap<>(longIds.size() * 2);
        for (List<Long> chunk : CollUtil.split(longIds, IN_CHUNK)) {
            accountRepository.getService().list(
                            new LambdaQueryWrapper<Account>()
                                    .in(Account::getId, chunk)
                                    .eq(Account::getDeleted, 0))
                    .forEach(a -> result.putIfAbsent(String.valueOf(a.getId()), a));
        }
        return result;
    }

    /**
     * Query E part 1: mobile_device by device_ip。
     */
    private Map<String, MobileDevice> queryMobileDevices(Iterable<Account> accounts) {
        List<String> ips = new ArrayList<>();
        for (Account a : accounts) {
            if (StrUtil.isNotBlank(a.getDeviceIp())) {
                ips.add(a.getDeviceIp());
            }
        }
        if (ips.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, MobileDevice> result = new HashMap<>(ips.size() * 2);
        for (List<String> chunk : CollUtil.split(ips.stream().distinct().collect(Collectors.toList()), IN_CHUNK)) {
            mobileDeviceService.list(new LambdaQueryWrapper<MobileDevice>().in(MobileDevice::getDeviceIp, chunk))
                    .stream()
                    .filter(d -> StrUtil.isNotBlank(d.getDeviceIp()))
                    .forEach(d -> result.putIfAbsent(d.getDeviceIp(), d));
        }
        return result;
    }

    // ============================================================
    // 跨表预解析(suiteName / deviceNum)
    // ============================================================

    /**
     * 镜像 {@code findAccountDataPage.resolveCrossTableAccountIds}。
     * 返回 null 表示无跨表过滤(不要应用交集);返回空 Set 表示没候选(应当返回空分页)。
     */
    private Set<String> resolveHotPostAccountIds(AccountsDataFindDTO dto, List<String> userAccountIds) {
        boolean needSuite = StrUtil.isNotBlank(dto.getSuiteName());
        boolean needDeviceNum = StrUtil.isNotBlank(dto.getDeviceNum());
        if (!needSuite && !needDeviceNum && CollUtil.isEmpty(userAccountIds)) {
            return null;
        }

        Set<String> result = null;

        // suiteName(逗号分隔的 suiteId)→ account_id 集合
        if (needSuite) {
            List<Long> suiteIds = new ArrayList<>();
            for (String s : dto.getSuiteName().split(",")) {
                String t = s.trim();
                if (t.isEmpty()) continue;
                try {
                    suiteIds.add(Long.parseLong(t));
                } catch (NumberFormatException ignore) {
                    // 跳过非法 id
                }
            }
            Set<String> suiteAccountIds = new HashSet<>();
            if (!suiteIds.isEmpty()) {
                accountSuiteOrgRepository.getService().list(
                                new LambdaQueryWrapper<AccountSuiteOrg>().in(AccountSuiteOrg::getSuiteId, suiteIds))
                        .stream()
                        .map(o -> o.getAccountId() == null ? null : String.valueOf(o.getAccountId()))
                        .filter(Objects::nonNull)
                        .forEach(suiteAccountIds::add);
            }
            result = intersect(result, suiteAccountIds);
            if (result != null && result.isEmpty()) {
                return Collections.emptySet();
            }
        }

        // deviceNum(device_ip / device_no / device_aliases 模糊)→ deviceIps → accountId 集合
        if (needDeviceNum) {
            String trimmed = dto.getDeviceNum().trim();
            List<MobileDevice> matched = mobileDeviceService.list(
                    new LambdaQueryWrapper<MobileDevice>().and(w -> w
                            .like(MobileDevice::getDeviceIp, trimmed)
                            .or().like(MobileDevice::getDeviceNo, trimmed)
                            .or().like(MobileDevice::getDeviceAliases, trimmed)));
            Set<String> ips = matched.stream()
                    .map(MobileDevice::getDeviceIp)
                    .filter(StrUtil::isNotBlank).collect(Collectors.toSet());
            Set<String> deviceNumAccountIds = new HashSet<>();
            if (!ips.isEmpty()) {
                accountRepository.getService().list(
                                new LambdaQueryWrapper<Account>().in(Account::getDeviceIp, ips))
                        .stream()
                        .map(a -> String.valueOf(a.getId()))
                        .forEach(deviceNumAccountIds::add);
            }
            result = intersect(result, deviceNumAccountIds);
            if (result != null && result.isEmpty()) {
                return Collections.emptySet();
            }
        }

        // 权限隔离:跟 userAccountIds 取交集
        if (CollUtil.isNotEmpty(userAccountIds)) {
            result = intersect(result, new HashSet<>(userAccountIds));
            if (result != null && result.isEmpty()) {
                return Collections.emptySet();
            }
        }

        return result;
    }

    private static Set<String> intersect(Set<String> a, Set<String> b) {
        if (a == null) return new HashSet<>(b);
        a.retainAll(b);
        return a;
    }

    // ============================================================
    // Dedup
    // ============================================================

    /**
     * 内层去重:同 url 保留 collectionTime 最新,id 最大。
     */
    private Map<String, DataOverviewTrafficAnalysis> dedupByUrl(List<DataOverviewTrafficAnalysis> rows) {
        Map<String, DataOverviewTrafficAnalysis> map = new LinkedHashMap<>();
        for (DataOverviewTrafficAnalysis row : rows) {
            String url = row.getUrl();
            if (url == null || url.isBlank()) {
                continue;
            }
            DataOverviewTrafficAnalysis existing = map.get(url);
            if (existing == null || isNewer(row, existing)) {
                map.put(url, row);
            }
        }
        return map;
    }

    private boolean isNewer(DataOverviewTrafficAnalysis a, DataOverviewTrafficAnalysis b) {
        int cmp = nullSafeCompareTime(a.getCollectionTime(), b.getCollectionTime());
        if (cmp != 0) return cmp > 0;
        return parseIdDesc(a.getId(), b.getId());
    }

    /**
     * 外层去重:同 workUrl 保留 updateTime 最新,id 最大。
     */
    private List<DataCenterOverviewHotPostAll> dedupByWorkUrl(List<DataCenterOverviewHotPostAll> rows) {
        Map<String, DataCenterOverviewHotPostAll> map = new LinkedHashMap<>();
        for (DataCenterOverviewHotPostAll row : rows) {
            String url = row.getWorkUrl();
            if (url == null || url.isBlank()) {
                continue;
            }
            DataCenterOverviewHotPostAll existing = map.get(url);
            if (existing == null) {
                map.put(url, row);
                continue;
            }
            int cmp = nullSafeCompareTime(row.getUpdateTime(), existing.getUpdateTime());
            if (cmp > 0 || (cmp == 0 && parseIdDesc(row.getId(), existing.getId()))) {
                map.put(url, row);
            }
        }
        return new ArrayList<>(map.values());
    }

    // ============================================================
    // Sort
    // ============================================================

    /**
     * lockIds 优先 + 用户 sortFields + 默认 publishTime DESC, id ASC。
     */
    private void applySort(List<DataCenterOverviewHotPostAll> list,
                            Map<String, String> sortFields,
                            List<String> lockIds) {
        if (CollUtil.isEmpty(list)) {
            return;
        }
        Set<String> lockSet = CollUtil.isNotEmpty(lockIds) ? new HashSet<>(lockIds) : Collections.emptySet();
        list.sort((a, b) -> {
            boolean al = lockSet.contains(a.getId());
            boolean bl = lockSet.contains(b.getId());
            if (al != bl) {
                return al ? -1 : 1;
            }
            if (CollUtil.isNotEmpty(sortFields)) {
                for (Map.Entry<String, String> entry : sortFields.entrySet()) {
                    int cmp = compareField(a, b, entry.getKey());
                    if (cmp != 0) {
                        return "desc".equalsIgnoreCase(entry.getValue()) ? -cmp : cmp;
                    }
                }
            }
            // 默认:publishTime NULL 排后面,DESC,id ASC
            if (a.getPublishTime() == null && b.getPublishTime() != null) return 1;
            if (a.getPublishTime() != null && b.getPublishTime() == null) return -1;
            int cmp = nullSafeCompareTime(a.getPublishTime(), b.getPublishTime());
            if (cmp != 0) return -cmp; // DESC
            return Long.compare(parseId(a.getId()), parseId(b.getId())); // ASC
        });
    }

    private int compareField(DataCenterOverviewHotPostAll a, DataCenterOverviewHotPostAll b, String field) {
        switch (field) {
            case "id":
                return Long.compare(parseId(a.getId()), parseId(b.getId()));
            case "deviceNum":
                return nullSafeCompare(a.getDeviceIp(), b.getDeviceIp());
            case "remark":
                return nullSafeCompare(a.getRemark(), b.getRemark());
            case "publishTime":
                return nullSafeCompareTime(a.getPublishTime(), b.getPublishTime());
            case "workTag":
                return nullSafeCompare(a.getWorkTag(), b.getWorkTag());
            case "title":
                return nullSafeCompare(a.getTitle(), b.getTitle());
            case "workUrl":
                return nullSafeCompare(a.getWorkUrl(), b.getWorkUrl());
            case "exposures":
                return Long.compare(safeParseLong(a.getExposures()), safeParseLong(b.getExposures()));
            case "updateTime":
                return nullSafeCompareTime(a.getUpdateTime(), b.getUpdateTime());
            case "views":
                return Long.compare(safeParseLong(a.getViews()), safeParseLong(b.getViews()));
            case "likes":
                return Long.compare(safeParseLong(a.getLikes()), safeParseLong(b.getLikes()));
            case "comments":
                return Long.compare(safeParseLong(a.getComments()), safeParseLong(b.getComments()));
            case "collects":
                return Long.compare(safeParseLong(a.getCollects()), safeParseLong(b.getCollects()));
            case "shares":
                return Long.compare(safeParseLong(a.getShares()), safeParseLong(b.getShares()));
            case "fansIncrements":
                return Long.compare(safeParseLong(a.getFansIncrements()), safeParseLong(b.getFansIncrements()));
            case "interactions":
                return Long.compare(safeParseLong(a.getInteractions()), safeParseLong(b.getInteractions()));
            case "interactionRate":
                return Double.compare(safeParseDouble(a.getInteractionRate()), safeParseDouble(b.getInteractionRate()));
            case "clickRate":
                return Double.compare(safeParseDouble(a.getClickRate()), safeParseDouble(b.getClickRate()));
            case "avgWatchDuration":
                return Double.compare(safeParseDouble(a.getAvgWatchDuration()), safeParseDouble(b.getAvgWatchDuration()));
            case "completeRate":
                return Double.compare(safeParseDouble(a.getCompleteRate()), safeParseDouble(b.getCompleteRate()));
            case "sourceHomepage":
                return Long.compare(safeParseLong(a.getSourceHomepage()), safeParseLong(b.getSourceHomepage()));
            case "weightScore":
                return Long.compare(safeParseLong(a.getWeightScore()), safeParseLong(b.getWeightScore()));
            default:
                return 0;
        }
    }

    // ============================================================
    // deleteIds 间接排除(原 SQL:url NOT IN (SELECT url WHERE id IN deleteIds))
    // ============================================================

    private Set<String> excludedUrlsByDeleteIds(List<DataOverviewTrafficAnalysis> ocrRows,
                                                  AccountsDataFindDTO dto) {
        if (CollUtil.isEmpty(dto.getDeleteIds())) {
            return Collections.emptySet();
        }
        Set<String> deleteIdSet = new HashSet<>(dto.getDeleteIds());
        Set<String> urls = new HashSet<>();
        for (DataOverviewTrafficAnalysis row : ocrRows) {
            if (deleteIdSet.contains(row.getId()) && StrUtil.isNotBlank(row.getUrl())) {
                urls.add(row.getUrl());
            }
        }
        return urls;
    }

    // ============================================================
    // 通用 helper
    // ============================================================

    private static long safeParseLong(String s) {
        if (s == null || s.isBlank()) return 0L;
        try {
            // social_post_metrics 指标列为 double,XML 以 CAST(... AS CHAR) 输出形如 "1234.0"
            return new BigDecimal(s.trim()).longValue();
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    private static double safeParseDouble(String s) {
        if (s == null || s.isBlank()) return 0.0;
        try {
            return Double.parseDouble(s.trim());
        } catch (NumberFormatException e) {
            return 0.0;
        }
    }

    private static long parseId(String s) {
        if (s == null || s.isBlank()) return 0L;
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    private static boolean parseIdDesc(String a, String b) {
        return parseId(a) > parseId(b);
    }

    private static String formatDecimal(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return "0.00";
        return String.format(Locale.ROOT, "%.2f", v);
    }

    private static String roundDecimal(String s) {
        if (s == null || s.isBlank()) return "0.00";
        try {
            double v = Double.parseDouble(s.trim());
            return formatDecimal(v);
        } catch (NumberFormatException e) {
            return "0.00";
        }
    }

    private static int nullSafeCompare(String a, String b) {
        if (a == null && b == null) return 0;
        if (a == null) return 1;
        if (b == null) return -1;
        return a.compareTo(b);
    }

    private static int nullSafeCompareTime(LocalDateTime a, LocalDateTime b) {
        if (a == null && b == null) return 0;
        if (a == null) return 1;
        if (b == null) return -1;
        return a.compareTo(b);
    }

    private static List<Long> toLongList(List<String> strIds) {
        if (CollUtil.isEmpty(strIds)) return Collections.emptyList();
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

    // ============================================================
    // 内部 VO
    // ============================================================

    /**
     * system_task_log + system_task 合并结果(post_link → publishTime / workTag)。
     */
    @Data
    private static class StlJoinVO {
        LocalDateTime createTime;
        String taskTag;
    }

    /**
     * 聚合结果 holder。
     */
    public static class AggregationResult {
        public final long totalBeforeDelete;
        public final List<DataCenterOverviewHotPostAll> rows;

        public AggregationResult(long totalBeforeDelete, List<DataCenterOverviewHotPostAll> rows) {
            this.totalBeforeDelete = totalBeforeDelete;
            this.rows = rows;
        }

        public static AggregationResult empty() {
            return new AggregationResult(0L, Collections.emptyList());
        }
    }

}

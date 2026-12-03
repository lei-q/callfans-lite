package cn.callfans.social.api.config.server.impl.datacenter;

import cn.callfans.commons.config.DB;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.utils.DateUtils;
import cn.callfans.commons.utils.SecurityUtils;
import cn.callfans.commons.utils.bean.PropertyUtils;
import cn.callfans.framework.cache.RedisUtil;
import cn.callfans.mobile.api.constants.CloudCacheJobKeyUtil;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.device.dto.DeviceNodeArmInfoDTO;
import cn.callfans.social.api.config.api.dto.datacenter.*;
import cn.callfans.social.api.config.api.dto.record.RecordLastFindAppDTO;
import cn.callfans.social.api.config.api.entities.*;
import cn.callfans.social.api.config.api.enums.AnalysisStatus;
import cn.callfans.social.api.config.api.enums.DeviceStateEnum;
import cn.callfans.social.api.config.api.enums.HotPostPointsDataEnum;
import cn.callfans.social.api.config.api.enums.PointsEnum;
import cn.callfans.social.api.config.api.repository.*;
import cn.callfans.social.api.config.api.service.IInternetPublicOpinionAnalysisService;
import cn.callfans.social.api.config.api.service.datacenter.DataCenterCoreService;
import cn.callfans.social.api.config.api.vo.AccountGroupVO;
import cn.callfans.social.api.config.api.vo.Points.*;
import cn.callfans.social.api.config.api.vo.datacenter.*;
import cn.callfans.social.api.config.api.vo.record.RecordLastFindAppVO;
import cn.callfans.social.api.config.server.forest.openai.StreamAnalysisService;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.alibaba.excel.EasyExcel;
import com.alibaba.excel.annotation.ExcelProperty;
import com.alibaba.excel.converters.longconverter.LongStringConverter;
import com.alibaba.excel.write.style.column.LongestMatchColumnWidthStyleStrategy;
import com.alibaba.fastjson.JSONObject;
import com.alibaba.fastjson2.JSON;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.toolkit.ChainWrappers;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.OutputStreamWriter;
import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;


@Service
@DS(DB.CS)

@Slf4j
public class DataCenterCoreServiceImpl implements DataCenterCoreService {


    @Resource
    private ApplicationManagementRepository applicationManagementRepository;

    @Resource
    private AccountRepository accountRepository;

    @Resource
    private DataOverviewTrafficAnalysisRepository dataOverviewTrafficAnalysisRepository;

    @Resource
    private CoolApkHotDataRepository coolApkHotDataRepository;

    @Resource
    private RedisTemplate<String, Object> redisTemplate;

    @Resource
    private MessageSource messageSource;

    @Resource
    private AnalysisDataRepository analysisDataRepository;
    @Resource
    private AnalysisReportRepository analysisReportRepository;
    @Resource
    private AnalysisCharacterSettingRepository settingRepository;
    @Resource
    private StreamAnalysisService analysisService;
    @Resource(name = "social-thread")
    private ThreadPoolTaskExecutor threadPool;
    @Resource
    private RedisUtil redisUtil;

    @Resource
    private UserAccountRepository userAccountRepository;
    @Resource
    private IInternetPublicOpinionAnalysisService internetPublicOpinionAnalysisService;

    @Resource
    private DataCenterAccountAggregator accountAggregator;

    @Resource
    private DataCenterHotPostAggregator hotPostAggregator;

    /**
     * 添加记录上次选择的app
     *
     * @param dto 添加参数
     */
    @Override
    public void addRecordLastSelectApp(RecordLastFindAppDTO dto) {
        ApplicationManagement app = applicationManagementRepository.getService().getById(dto.getAppId());
        if (ObjectUtil.isEmpty(app)) {
            String message = messageSource.getMessage("error.app.invalid", null,
                    "请选择正确的app", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }


        Long userId = SecurityUtils.getUserId();
        if (ObjectUtil.isEmpty(userId)) {
            String message = messageSource.getMessage("error.login.required", null,
                    "请登陆后重试", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        // 新增到redis中
        String key = "apps" + ":" + userId;
        if (Boolean.TRUE.equals(redisTemplate.hasKey(key))) {
            redisTemplate.delete(key);
        }
        RecordLastFindAppVO recordLastFindAppVO = BeanUtil.toBean(dto, RecordLastFindAppVO.class);
        recordLastFindAppVO.setAppName(app.getApplicationName());
        recordLastFindAppVO.setUserId(String.valueOf(userId));
        recordLastFindAppVO.setAppName(app.getApplicationName());
        redisTemplate.opsForList().leftPush(key, recordLastFindAppVO);

    }

    /**
     * 记录上次选择的app
     *
     * @return 结果
     */
    @Override
    public RecordLastFindAppVO recordLastSelectApp() {
        Long userId = SecurityUtils.getUserId();
        if (ObjectUtil.isEmpty(userId)) {
            String message = messageSource.getMessage("error.login.required", null,
                    "请登陆后重试", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        String key = "apps" + ":" + userId;
        Object obj = redisTemplate.opsForList().index(key, -1);

        if (ObjectUtil.isEmpty(obj)) {
            return new RecordLastFindAppVO();
        }

        RecordLastFindAppVO recordLastFindAppVO;
        if (obj instanceof RecordLastFindAppVO) {
            recordLastFindAppVO = (RecordLastFindAppVO) obj;
        } else {
            String jsonStr = JSON.toJSONString(obj);
            recordLastFindAppVO = JSON.parseObject(jsonStr, RecordLastFindAppVO.class);
        }

        return recordLastFindAppVO;
    }

    @Override
    public Page<AnalysisDataVO> findAnalysisDataPage(AnalysisDataPageDTO dto) {
        // 过滤数据，如果是锁定的数据则展示在最前面
        String lockKey = "lock_data:" + PointsEnum.ANALYSIS + ":" + SecurityUtils.getUserId();
        List<String> lockIdsFromRedis = getLockIdsFromRedis(lockKey);
        if (null == dto.getSortFields() || dto.getSortFields().isEmpty()) {
            Map<String, String> objectMap = new HashMap<>();
            objectMap.put("updateTime", "desc");
            dto.setSortFields(objectMap);
        }

        long totalBeforeDelete = analysisDataRepository.findPage(new Page<>(1,1), dto.getSuiteIds(),
                dto.getAppId(), dto.getGroupName(), dto.getTag(), dto.getAccountName(), dto.getDeviceInfo(), dto.getStartTime(), dto.getEndTime(),
                lockIdsFromRedis, dto.getSortFields(), new ArrayList<>()).getTotal();

        // 计算删除后的实际总数
        int deletedCount = dto.getDeleteIds() != null ? dto.getDeleteIds().size() : 0;
        long actualTotal = Math.max(0, totalBeforeDelete - deletedCount);// 重新计算当前页码 - 使用优化后的计算方法
        long newCurrent = calculatePageAfterDelete(
                dto.getCurrent(),
                dto.getSize(),
                totalBeforeDelete, // 使用删除前的总数进行计算
                dto.getDeleteIds()
        );
        Page<AnalysisDataVO> analysisDataPage = new Page<>(newCurrent, dto.getSize());
        Page<AnalysisDataVO> page = analysisDataRepository.findPage(analysisDataPage, dto.getSuiteIds(), dto.getAppId(), dto.getGroupName(), dto.getTag(), dto.getAccountName(), dto.getDeviceInfo(), dto.getStartTime(), dto.getEndTime(),
                lockIdsFromRedis, dto.getSortFields(), new ArrayList<>());

        // 关键修改1：将过滤后的集合转为可变列表，避免后续add操作失败
        List<AnalysisDataVO> filteredRecords = new ArrayList<>(page.getRecords().stream()
                .filter(record -> dto.getDeleteIds() == null ||
                        !dto.getDeleteIds().contains(String.valueOf(record.getId())))
                .toList());

        // 如果当前页没有数据或数据量不足，需要查询更多数据来补充
        if (filteredRecords.size() < dto.getSize() && actualTotal > 0) {
            // 计算还需要多少数据来填满当前页
            int needMoreRecords = (int) dto.getSize() - filteredRecords.size();

            // 关键修改2：调整补充数据的触发条件，不限制“当前页小于总页数”，直接尝试查询后续页
            long totalPages = (actualTotal + dto.getSize() - 1) / dto.getSize();
            long searchPage = newCurrent + 1; // 从当前页的下一页开始查询补充
            while (needMoreRecords > 0 && searchPage <= (totalBeforeDelete + dto.getSize() - 1) / dto.getSize()) {
                Page<AnalysisDataVO> nextPage = new Page<>(searchPage, needMoreRecords);
                Page<AnalysisDataVO> nextPageResult = analysisDataRepository.findPage(nextPage, dto.getSuiteIds(), dto.getAppId(), dto.getGroupName(), dto.getTag(), dto.getAccountName(), dto.getDeviceInfo(), dto.getStartTime(), dto.getEndTime(),
                        lockIdsFromRedis, dto.getSortFields(), new ArrayList<>());
                List<AnalysisDataVO> nextPageFiltered = nextPageResult.getRecords().stream()
                        .filter(record -> dto.getDeleteIds() == null ||
                                !dto.getDeleteIds().contains(String.valueOf(record.getId())))
                        .toList();
                // 将下一页的数据添加到当前页，直到填满或没有更多数据
                for (AnalysisDataVO record : nextPageFiltered) {
                    if (filteredRecords.size() < dto.getSize()) {
                        filteredRecords.add(record);
                        needMoreRecords--;
                    } else {
                        break;
                    }
                }
                searchPage++;
            }
        }
        // 如果当前页没有数据，但总数据量大于0，需要重新计算页码并查找有效数据
        if (filteredRecords.isEmpty() && actualTotal > 0) {
            // 关键修改3：查找起始页从1开始，覆盖所有有效页码（修复遗漏唯一有效页的问题）
            long maxPage = (actualTotal + dto.getSize() - 1) / dto.getSize();
            long searchPage = 1;
            while (searchPage <= maxPage) {
                Page<AnalysisDataVO> searchPageObj = new Page<>(searchPage, dto.getSize());
                Page<AnalysisDataVO> searchPageResult = analysisDataRepository.findPage(
                        searchPageObj, dto.getSuiteIds(),
                        dto.getAppId(), dto.getGroupName(), dto.getTag(), dto.getAccountName(), dto.getDeviceInfo(), dto.getStartTime(), dto.getEndTime(),
                        lockIdsFromRedis, dto.getSortFields(), new ArrayList<>()
                );

                List<AnalysisDataVO> searchFilteredRecords = new ArrayList<>(searchPageResult.getRecords().stream()
                        .filter(record -> dto.getDeleteIds() == null ||
                                !dto.getDeleteIds().contains(String.valueOf(record.getId())))
                        .toList());

                if (!searchFilteredRecords.isEmpty()) {
                    // 找到有数据的页，更新当前页码和记录
                    newCurrent = searchPage;
                    filteredRecords = searchFilteredRecords;
                    break;
                }
                searchPage++;
            }
        }
        // 计算当前页实际应该显示的数据量
        int actualSize = Math.min((int) dto.getSize(), (int) (actualTotal - (newCurrent - 1) * dto.getSize()));
        actualSize = Math.min(actualSize, filteredRecords.size());
    // 截取当前页需要的数据
        List<AnalysisDataVO> currentPageRecords = filteredRecords.stream()
                .limit(actualSize)
                .toList();
    // 创建新的分页对象
        Page<AnalysisDataVO> resultPage = new Page<>();
        resultPage.setCurrent(newCurrent);
        resultPage.setSize(dto.getSize());
        resultPage.setTotal(actualTotal);
        resultPage.setPages(actualTotal == 0 ? 0 : (long) Math.ceil((double) actualTotal / dto.getSize()));
        resultPage.setRecords(currentPageRecords);


        resultPage.getRecords().forEach(record -> {

            record.setLocked(lockIdsFromRedis.contains(record.getId()));
            AnalysisReport one = analysisReportRepository.getService().getOne(
                    Wrappers.lambdaQuery(AnalysisReport.class)
                            .eq(AnalysisReport::getAnalysisId, record.getId())
                            .orderByDesc(AnalysisReport::getCreateTime).last("LIMIT 1"));
            if (!ObjectUtil.isEmpty(one)) {
                record.setAnalysisReport(one.getReportName());
            }
            if (StrUtil.isNotBlank(record.getAgentId())) {
                AnalysisCharacterSetting setting = settingRepository.getById(record.getAgentId());
                if (Objects.nonNull(setting)) {
                    record.setAnalysisAgent(setting.getSettingName());
                }
            }
            if (StrUtil.isNotBlank(record.getDeviceId())) {
                String concat = CloudCacheJobKeyUtil.MOBILE_PANT_ALL_CACHE_PREFIX.concat(record.getDeviceId());
                if (Boolean.TRUE.equals(redisUtil.hasKey(concat))) {
                    DeviceNodeArmInfoDTO bean = PropertyUtils.toBean(redisUtil.get(concat), DeviceNodeArmInfoDTO.class);
                    record.setConnIp(bean.getConnIp());
                    record.setConnPort(bean.getConnPort());
                    record.setDeviceNum(bean.getDeviceNo());
                    record.setDeviceIdx(bean.getDeviceIdx());
                }
            }
        });
        return resultPage;
    }

    /**
     * 查询账号数据分页
     *
     * @param dto 查询参数
     * @return 结果
     */
    @Override
    public Page<AccountDataVO> findAccountDataPage(AccountsDataFindDTO dto) {

        Long userId = SecurityUtils.getUserId();
        if (ObjectUtil.isEmpty(userId)) {
            String message = messageSource.getMessage("error.login.required", null,
                    "请登陆后重试", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        String key = "points:" + PointsEnum.ACCOUNT + ":" + dto.getAppId() + ":" + userId;
        // 获取最后一个元素的值，是最新的配置字段
        PointsVO points = (PointsVO) redisTemplate.opsForList().index(key, -1);

        // 过滤数据，如果是锁定的数据则展示在最前面
        String lockKey = "lock_data:" + PointsEnum.ACCOUNT + ":" + userId;
        List<String> lockIds = new ArrayList<>();

        List<Object> rawLockData = redisTemplate.opsForList().range(lockKey, 0, -1);

        // 将rawLockData的值复制给lockIds
        if (!rawLockData.isEmpty()) {
            for (Object item : rawLockData) {
                if (item == null) {
                    continue;
                }
                // 情况1：已经是 List
                if (item instanceof List<?>) {
                    for (Object elem : (List<?>) item) {
                        if (elem != null) {
                            lockIds.add(elem.toString());
                        }
                    }
                }
                // 情况2：fastjson JSONArray
                else if (item instanceof com.alibaba.fastjson2.JSONArray) {
                    com.alibaba.fastjson2.JSONArray jsonArray = (com.alibaba.fastjson2.JSONArray) item;
                    for (int i = 0; i < jsonArray.size(); i++) {
                        Object val = jsonArray.get(i);
                        if (val != null) {
                            lockIds.add(val.toString());
                        }
                    }
                }
                // 情况3：字符串，优先尝试解析为JSON数组
                else if (item instanceof String) {
                    String str = ((String) item).trim();
                    if (str.startsWith("[") && str.endsWith("]")) {
                        try {
                            // 尝试解析为JSON数组
                            List<String> parsedList = JSON.parseArray(str, String.class);
                            lockIds.addAll(parsedList);
                            continue;
                        } catch (Exception ignored) {
                            // 解析失败，当作普通字符串处理
                        }
                    }
                    // 直接作为单个ID加入
                    lockIds.add(str);
                }
                // 情况4：其他类型，直接转字符串
                else {
                    lockIds.add(item.toString());
                }
            }
        }

        lockIds = lockIds.stream()
                .filter(id -> id != null && !id.isBlank() && !"java.util.ArrayList".equals(id))
                .distinct()
                .toList();

        // 权限隔离：非管理员用户只能查看自己分配的账号数据
        List<String> userAccountIds = new ArrayList<>();
        if (!SecurityUtils.isAdmin(userId)) {
            // 获取用户绑定的账号 ID 列表
            userAccountIds = userAccountRepository.list(new LambdaQueryWrapper<UserAccount>()
                            .eq(UserAccount::getUserId, userId)
                            .eq(UserAccount::getAppId,dto.getAppId()))
                    .stream()
                    .map(UserAccount::getAccountId)
                    .map(String::valueOf)
                    .toList();

            // 如果用户没有绑定任何账号，直接返回空分页
            if (userAccountIds.isEmpty()) {
                Page<AccountDataVO> emptyPage = new Page<>();
                emptyPage.setCurrent(dto.getCurrent());
                emptyPage.setSize(dto.getSize());
                emptyPage.setTotal(0);
                emptyPage.setPages(0);
                emptyPage.setRecords(new ArrayList<>());
                return emptyPage;
            }
        }

        // ============ 行集 + 全局聚合 + 全局排序 + 分页 ============
        // 候选账号 = 时间范围内「social_post_metrics 有数据」∪「账号快照(user_info_ocr)有数据」(按平台)
        Set<String> candidateIds = accountAggregator.queryCandidateAccountIds(
                dto.getAppId(), dto.getStartTime(), dto.getEndTime());

        // Step 1: social_account 过滤(appId/权限/accountId 模糊/跨表条件/deleteIds),与候选集在 Java 取交集
        //         (不把候选集塞进 IN,避免大 IN 列表)。只查展示/排序需要的列。
        List<Account> accounts = new ArrayList<>();
        Set<String> accountIdSet = new HashSet<>();
        for (Account a : accountRepository.getService().list(buildAccountQuery(dto, userAccountIds))) {
            String id = String.valueOf(a.getId());
            if (candidateIds.contains(id) && accountIdSet.add(id)) {
                accounts.add(a);
            }
        }
        // 锁定账号始终透出(旧 SQL: a.id IN (lockIds) OR <正常过滤>),仍受 appId / 权限 / deleteIds 约束
        if (CollUtil.isNotEmpty(lockIds)) {
            List<Long> lockLongIds = toLongList(lockIds);
            if (!lockLongIds.isEmpty()) {
                LambdaQueryWrapper<Account> lockWrapper = new LambdaQueryWrapper<>();
                applyAccountScope(lockWrapper, dto, userAccountIds);
                lockWrapper.in(Account::getId, lockLongIds);
                for (Account la : accountRepository.getService().list(lockWrapper)) {
                    if (accountIdSet.add(String.valueOf(la.getId()))) {
                        accounts.add(la);
                    }
                }
            }
        }
        if (accounts.isEmpty()) {
            return buildEmptyPage(dto);
        }

        // Step 2: 收集 accountId / deviceIp
        List<String> accountIds = accounts.stream().map(a -> String.valueOf(a.getId())).collect(Collectors.toList());
        List<String> deviceIps = accounts.stream().map(Account::getDeviceIp)
                .filter(StrUtil::isNotBlank).distinct().collect(Collectors.toList());

        // Step 3: 对全部候选账号一次聚合(每类指标一条 SQL,不逐账号查询)
        Map<String, PostMetricAggVO> postAgg = accountAggregator.queryPostMetricAgg(
                accountIds, dto.getAppId(), dto.getStartTime(), dto.getEndTime());
        Map<String, TrafficAggregateVO> trafficMap = accountAggregator.toTraffic(postAgg);
        Map<String, MeasurePointAggregateVO> mpdMap = accountAggregator.toMeasurePoints(postAgg);
        Map<String, UserInfoAggregateVO> uiMap = accountAggregator.aggregateUserInfo(accountIds, dto.getStartTime(), dto.getEndTime());
        // 社群数:账号全部历史(与页面展示口径一致),一次 GROUP BY,用于展示也用于排序
        Map<String, Integer> groupCountMap = accountAggregator.aggregateGroupCounts(accountIds, null, null);
        Map<String, MobileDevice> deviceByIp = accountAggregator.fetchDevicesByIps(deviceIps);
        Map<String, String> suiteNameByAccId = accountAggregator.fetchSuiteNamesByAccountIds(accountIds);

        // Step 4: 合并成 AccountData,并记录各指标组是否有数据(空值排最后)
        List<AccountSortRow> allRows = new ArrayList<>(accounts.size());
        for (Account account : accounts) {
            String aid = String.valueOf(account.getId());
            AccountData data = mergeToAccountData(account, trafficMap, uiMap, mpdMap, groupCountMap, deviceByIp, suiteNameByAccId);
            allRows.add(new AccountSortRow(data, trafficMap.containsKey(aid), uiMap.containsKey(aid), mpdMap.containsKey(aid)));
        }

        // Step 5: 全局排序(锁定置顶 → 用户 sortFields / 默认 actives DESC → accountId ASC),再分页
        sortAccountRows(allRows, dto.getSortFields(), lockIds);

        long actualTotal = allRows.size();
        long pageSize = dto.getSize() > 0 ? dto.getSize() : 10;
        long totalPages = (actualTotal + pageSize - 1) / pageSize;
        // 边界:当前页超出总页数,钉到最后一页
        long newCurrent = Math.max(1L, Math.min(dto.getCurrent(), totalPages));
        int from = (int) Math.min((newCurrent - 1) * pageSize, actualTotal);
        int to = (int) Math.min(from + pageSize, actualTotal);
        List<AccountData> currentPageRecords = new ArrayList<>(to - from);
        for (AccountSortRow row : allRows.subList(from, to)) {
            currentPageRecords.add(row.data);
        }

        // 创建分页响应
        Page<AccountDataVO> resultPage = new Page<>();
        resultPage.setCurrent(newCurrent);
        resultPage.setSize(dto.getSize());
        resultPage.setTotal(actualTotal);
        resultPage.setPages(totalPages);
        resultPage.setRecords(new ArrayList<>());

        // 在 findAccountDataPage 方法的数据转换部分添加锁定状态设置
        List<String> finalLockIds = lockIds;
        for (AccountData dataCenterOverview : currentPageRecords) {
            AccountDataVO.AccountDataVOBuilder builder = AccountDataVO.builder();

            // 设置锁定状态
            boolean isLocked = finalLockIds.contains(String.valueOf(dataCenterOverview.getAccountId()));
            builder.locked(isLocked);
            // 社群数已在聚合阶段批量算好(groupNum),不再逐行查询 listAccountGroupById
            // 如果没有配置字段，则返回所有字段
            if (ObjectUtil.isEmpty(points)) {
                builder.accountId(dataCenterOverview.getAccountId())
                        .nickName(dataCenterOverview.getNickName())
                        .suiteName(dataCenterOverview.getSuiteName())
                        .deviceIp(dataCenterOverview.getDeviceIp())
                        .deviceStatus(dataCenterOverview.getDeviceStatus())
                        .remark(dataCenterOverview.getRemark())
                        .totalPosts(dataCenterOverview.getTotalPosts())
                        .followers(dataCenterOverview.getFollowers())
                        .fans(dataCenterOverview.getFans())
                        .followersGained(dataCenterOverview.getFollowersGained())
                        .likeAndCollect(dataCenterOverview.getLikeAndCollect())
                        .interactions(dataCenterOverview.getInteractions())
                        .interactionRate(dataCenterOverview.getInteractionRate())
                        .clickRate(dataCenterOverview.getClickRate())
                        .avgWatchDuration(dataCenterOverview.getAvgWatchDuration())
                        .completeRate(dataCenterOverview.getCompleteRate())
                        .actives(dataCenterOverview.getActives())
                        .posts(dataCenterOverview.getPosts())
                        .comments(dataCenterOverview.getComments())
                        .flowing(dataCenterOverview.getFlowing())
                        .deviceId(dataCenterOverview.getDeviceId())
                        .deviceIdx(dataCenterOverview.getDeviceIdx())
                        .deviceNum(dataCenterOverview.getDeviceNum())
                        .deviceAliases(dataCenterOverview.getDeviceAliases())
                        .connIp(dataCenterOverview.getConnIp())
                        .connPort(dataCenterOverview.getConnPort())
                        .groupNum(parseIntSafe(dataCenterOverview.getGroupNum()));
                resultPage.getRecords().add(builder.build());
            } else {
                // 根据配置的字段筛选数据
                assert points != null;
                setFieldData(builder, points.getAccountPoints(), dataCenterOverview, HotPostPointsDataEnum.ACCOUNTDATA);
                setFieldData(builder, points.getBaseDataPoints(), dataCenterOverview, HotPostPointsDataEnum.BASEDATA);
                setFieldData(builder, points.getInteractionDataPoints(), dataCenterOverview, HotPostPointsDataEnum.INTERACTIVITYDATA);
                setFieldData(builder, points.getRecommendDataPoints(), dataCenterOverview, HotPostPointsDataEnum.RECOMMENDDATA);
                setFieldData(builder, points.getPlatformDataPoints(), dataCenterOverview, HotPostPointsDataEnum.PLATFORMDATA);
                // 设备的基础信息
                builder.accountId(dataCenterOverview.getAccountId());
                builder.deviceId(dataCenterOverview.getDeviceId());
                builder.deviceIdx(dataCenterOverview.getDeviceIdx());
                builder.deviceNum(dataCenterOverview.getDeviceNum());
                builder.deviceAliases(dataCenterOverview.getDeviceAliases());
                builder.connIp(dataCenterOverview.getConnIp());
                builder.connPort(dataCenterOverview.getConnPort());
                builder.groupNum(parseIntSafe(dataCenterOverview.getGroupNum()));
                resultPage.getRecords().add(builder.build());
            }
        }

        return resultPage;
    }


    // ============================================================
    // 重构后的多查询 + Java 聚合:辅助方法
    // ============================================================

    /**
     * social_account 的基础范围约束:未删除 + appId + 权限隔离 + deleteIds 排除,并只取展示/排序需要的列。
     */
    private void applyAccountScope(LambdaQueryWrapper<Account> w, AccountsDataFindDTO dto, List<String> userAccountIds) {
        w.select(Account::getId, Account::getNickName, Account::getDeviceIp, Account::getStatisticsRemark,
                Account::getAppId, Account::getAppAccount);
        w.eq(Account::getDeleted, 0);

        // appId 过滤
        if (StrUtil.isNotBlank(dto.getAppId())) {
            try {
                w.eq(Account::getAppId, Long.parseLong(dto.getAppId()));
            } catch (NumberFormatException ignore) {
                // 兜底:appId 非法时不过滤
            }
        }

        // 权限隔离
        Long userId = SecurityUtils.getUserId();
        if (!SecurityUtils.isAdmin(userId) && CollUtil.isNotEmpty(userAccountIds)) {
            w.in(Account::getId, userAccountIds);
        }

        // deleteIds 排除
        if (CollUtil.isNotEmpty(dto.getDeleteIds())) {
            w.notIn(Account::getId, dto.getDeleteIds());
        }
    }

    /**
     * 构造 social_account 查询包装器(行集的“过滤”部分)。
     * <p>
     * 处理 appId / 用户权限 / accountId 模糊 / cross-table 过滤(预先解析为 accountId 集合) / deleteIds 排除。
     * 「有数据」的候选集交集与 lockIds 透出都在 Java 层完成(详见 findAccountDataPage)。
     * </p>
     */
    private LambdaQueryWrapper<Account> buildAccountQuery(AccountsDataFindDTO dto, List<String> userAccountIds) {
        LambdaQueryWrapper<Account> w = new LambdaQueryWrapper<>();
        applyAccountScope(w, dto, userAccountIds);

        // 跨表过滤预解析为 accountId 集合(suiteName / deviceNum / deviceIds)
        Set<String> crossAccountIds = resolveCrossTableAccountIds(dto);
        if (crossAccountIds != null) {
            // 没解析到任何候选 → 不返回数据
            if (crossAccountIds.isEmpty()) {
                w.apply("1=0");
            } else {
                w.in(Account::getId, crossAccountIds);
            }
        }

        // accountId 模糊:精确 id / appAccount / nickName
        if (StrUtil.isNotBlank(dto.getAccountId())) {
            String aid = dto.getAccountId().trim();
            w.and(q -> {
                try {
                    q.eq(Account::getId, Long.parseLong(aid));
                } catch (NumberFormatException ignore) {
                    // 非数字 id,跳过 eq
                }
                q.or().like(Account::getAppAccount, aid)
                        .or().like(Account::getNickName, aid);
            });
        }

        return w;
    }

    /**
     * 预解析跨表过滤条件(suiteName / deviceNum / deviceIds)为 accountId 集合。
     * <p>
     * 任意一个跨表条件出现,需要先把对应 accountId 查出来,然后用 {@code in(...)} 二次过滤 social_account。
     * 返回 null 表示没有跨表过滤(不要应用交集)。
     * </p>
     */
    private Set<String> resolveCrossTableAccountIds(AccountsDataFindDTO dto) {
        boolean needSuite = StrUtil.isNotBlank(dto.getSuiteName());
        boolean needDeviceNum = StrUtil.isNotBlank(dto.getDeviceNum());
        boolean needDeviceIds = CollUtil.isNotEmpty(dto.getDeviceIds());
        if (!needSuite && !needDeviceNum && !needDeviceIds) {
            return null;
        }
        Set<String> result = new HashSet<>();

        // suiteName:逗号分隔的 suite id → accountId
        if (needSuite) {
            List<Long> suiteIds = Arrays.stream(dto.getSuiteName().split(","))
                    .map(String::trim)
                    .filter(StrUtil::isNotBlank)
                    .map(Long::parseLong)
                    .collect(Collectors.toList());
            if (CollUtil.isNotEmpty(suiteIds)) {
                List<AccountSuiteOrg> orgs = accountAggregator.getAccountSuiteOrgRepository()
                        .getService().list(new LambdaQueryWrapper<AccountSuiteOrg>()
                                .in(AccountSuiteOrg::getSuiteId, suiteIds));
                orgs.stream()
                        .map(o -> String.valueOf(o.getAccountId()))
                        .forEach(result::add);
            }
        }

        // deviceNum:device_ip / device_no / device_aliases 模糊 → deviceIps → accountId
        if (needDeviceNum) {
            String deviceNum = dto.getDeviceNum().trim();
            List<MobileDevice> devices = accountAggregator.getMobileDeviceService().list(
                    new LambdaQueryWrapper<MobileDevice>()
                            .and(q -> q.like(MobileDevice::getDeviceIp, deviceNum)
                                    .or().like(MobileDevice::getDeviceNo, deviceNum)
                                    .or().like(MobileDevice::getDeviceAliases, deviceNum))
                            .eq(MobileDevice::getDeleted, 0));
            Set<String> ips = devices.stream().map(MobileDevice::getDeviceIp)
                    .filter(StrUtil::isNotBlank).collect(Collectors.toSet());
            if (ips.isEmpty()) {
                return Collections.emptySet();
            }
            List<Account> accs = accountRepository.getService().list(
                    new LambdaQueryWrapper<Account>().in(Account::getDeviceIp, ips));
            accs.stream().map(a -> String.valueOf(a.getId())).forEach(result::add);
        }

        // deviceIds:mobile_device.id → deviceIp → accountId
        if (needDeviceIds) {
            List<MobileDevice> devices = accountAggregator.getMobileDeviceService().listByIds(dto.getDeviceIds());
            Set<String> ips = devices.stream().map(MobileDevice::getDeviceIp)
                    .filter(StrUtil::isNotBlank).collect(Collectors.toSet());
            if (ips.isEmpty()) {
                return Collections.emptySet();
            }
            List<Account> accs = accountRepository.getService().list(
                    new LambdaQueryWrapper<Account>().in(Account::getDeviceIp, ips));
            accs.stream().map(a -> String.valueOf(a.getId())).forEach(result::add);
        }

        return result;
    }

    /**
     * 空分页响应。
     */
    private Page<AccountDataVO> buildEmptyPage(AccountsDataFindDTO dto) {
        Page<AccountDataVO> p = new Page<>();
        p.setCurrent(dto.getCurrent());
        p.setSize(dto.getSize());
        p.setTotal(0);
        p.setPages(0);
        p.setRecords(new ArrayList<>());
        return p;
    }

    /**
     * 把 Account + 6 个聚合 Map 合并成 AccountData。
     */
    private AccountData mergeToAccountData(Account account,
                                           Map<String, TrafficAggregateVO> trafficMap,
                                           Map<String, UserInfoAggregateVO> uiMap,
                                           Map<String, MeasurePointAggregateVO> mpdMap,
                                           Map<String, Integer> groupCountMap,
                                           Map<String, MobileDevice> deviceByIp,
                                           Map<String, String> suiteNameByAccId) {
        String accountId = String.valueOf(account.getId());
        AccountData data = new AccountData();
        data.setAccountId(accountId);
        data.setNickName(account.getNickName());
        data.setSuiteName(suiteNameByAccId.get(accountId));
        data.setDeviceIp(account.getDeviceIp());
        data.setRemark(account.getStatisticsRemark());

        TrafficAggregateVO traffic = trafficMap.get(accountId);
        if (traffic != null) {
            data.setTotalPosts(String.valueOf(traffic.getTotalPosts()));
            data.setInteractions(String.valueOf(traffic.getInteractions()));
            data.setInteractionRate(traffic.getInteractionRate());
            data.setClickRate(traffic.getClickRate());
            data.setAvgWatchDuration(traffic.getAvgWatchDuration());
            data.setCompleteRate(traffic.getCompleteRate());
            // 点赞与收藏: 区间内作品点赞 + 收藏之和(与作品页 likes/collects 同源)
            long totalLikes = traffic.getTotalLikes() != null ? traffic.getTotalLikes() : 0L;
            long totalCollects = traffic.getTotalCollects() != null ? traffic.getTotalCollects() : 0L;
            data.setLikeAndCollect(String.valueOf(totalLikes + totalCollects));
        } else {
            data.setTotalPosts("0");
            data.setInteractions("0");
            data.setInteractionRate("0.00");
            data.setClickRate("0.00");
            data.setAvgWatchDuration("0.00");
            data.setCompleteRate("0.00");
            data.setLikeAndCollect("0");
        }

        UserInfoAggregateVO ui = uiMap.get(accountId);
        if (ui != null) {
            data.setNickName(ui.getNickname() != null ? ui.getNickname() : account.getNickName());
            data.setFollowers(String.valueOf(ui.getLatestFollows()));
            data.setFans(String.valueOf(ui.getLatestFans()));
            data.setFollowersGained(String.valueOf(ui.getFansIncrement()));
        } else {
            data.setFollowers("0");
            data.setFans("0");
            data.setFollowersGained("0");
        }

        MeasurePointAggregateVO mpd = mpdMap.get(accountId);
        if (mpd != null) {
            data.setActives(String.valueOf(mpd.getActives()));
            data.setPosts(String.valueOf(mpd.getPosts()));
            data.setComments(String.valueOf(mpd.getComments()));
            data.setFlowing(String.valueOf(mpd.getFlowing()));
        } else {
            data.setActives("0");
            data.setPosts("0");
            data.setComments("0");
            data.setFlowing("0");
        }

        // 设备信息
        if (StrUtil.isNotBlank(account.getDeviceIp())) {
            MobileDevice device = deviceByIp.get(account.getDeviceIp());
            if (device != null) {
                data.setDeviceStatus(device.getDeviceStatus());
                data.setDeviceId(String.valueOf(device.getId()));
                data.setDeviceIdx(device.getDeviceIdx());
                data.setDeviceNum(device.getDeviceNo());
                data.setDeviceAliases(device.getDeviceAliases());
                data.setConnIp(device.getConnIp());
                data.setConnPort(String.valueOf(device.getConnPort()));
            }
        }

        // 社群数
        data.setGroupNum(String.valueOf(groupCountMap.getOrDefault(accountId, 0)));

        return data;
    }

    /**
     * 账号行 + 各指标组是否有数据(无数据的行在对应指标列上按“空值”处理,排最后)。
     */
    private static final class AccountSortRow {
        final AccountData data;
        final boolean hasTraffic;
        final boolean hasUi;
        final boolean hasMpd;

        AccountSortRow(AccountData data, boolean hasTraffic, boolean hasUi, boolean hasMpd) {
            this.data = data;
            this.hasTraffic = hasTraffic;
            this.hasUi = hasUi;
            this.hasMpd = hasMpd;
        }
    }

    /**
     * 全局排序:lockIds 置顶 → 用户 sortFields(无则默认 actives DESC) → accountId ASC 兜底。
     * <p>
     * 在全部候选账号上排序后再分页,所以任意表头排序都是全局有效。数值列按数值比较,空值(无该类数据/无值)
     * 无论升降序都排最后。
     * </p>
     */
    private void sortAccountRows(List<AccountSortRow> rows, Map<String, String> sortFields, List<String> lockIds) {
        if (CollUtil.isEmpty(rows)) {
            return;
        }
        Set<String> lockSet = CollUtil.isNotEmpty(lockIds) ? new HashSet<>(lockIds) : Collections.emptySet();
        Map<String, String> effective = CollUtil.isNotEmpty(sortFields)
                ? sortFields
                : Collections.singletonMap("actives", "desc");
        rows.sort((a, b) -> {
            boolean al = lockSet.contains(a.data.getAccountId());
            boolean bl = lockSet.contains(b.data.getAccountId());
            if (al != bl) {
                return al ? -1 : 1;
            }
            for (Map.Entry<String, String> entry : effective.entrySet()) {
                int cmp = compareSortKey(sortKey(a, entry.getKey()), sortKey(b, entry.getKey()),
                        "desc".equalsIgnoreCase(entry.getValue()));
                if (cmp != 0) {
                    return cmp;
                }
            }
            return safeAccountIdCompare(a.data, b.data);
        });
    }

    /** 空值排最后(与方向无关);非空按自然顺序,desc 取反。 */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static int compareSortKey(Comparable ka, Comparable kb, boolean desc) {
        if (ka == null && kb == null) return 0;
        if (ka == null) return 1;
        if (kb == null) return -1;
        int c = ka.compareTo(kb);
        return desc ? -c : c;
    }

    /**
     * 取排序键:数值列返回 Double(数值比较),文本列返回 String;无数据/空/未知列返回 null。
     */
    private Comparable<?> sortKey(AccountSortRow row, String field) {
        AccountData d = row.data;
        switch (field) {
            case "accountId":
                try {
                    return (double) Long.parseLong(d.getAccountId());
                } catch (NumberFormatException e) {
                    return StrUtil.emptyToNull(d.getAccountId());
                }
            case "nickname":
            case "nickName":
                return StrUtil.emptyToNull(d.getNickName());
            case "suiteName":
                return StrUtil.emptyToNull(d.getSuiteName());
            case "deviceIp":
                return StrUtil.emptyToNull(d.getDeviceIp());
            case "deviceStatus":
                return StrUtil.emptyToNull(d.getDeviceStatus());
            case "remark":
                return StrUtil.emptyToNull(d.getRemark());
            case "totalPosts":
                return row.hasTraffic ? numKey(d.getTotalPosts()) : null;
            case "interactions":
                return row.hasTraffic ? numKey(d.getInteractions()) : null;
            case "interactionRate":
                return row.hasTraffic ? numKey(d.getInteractionRate()) : null;
            case "clickRate":
                return row.hasTraffic ? numKey(d.getClickRate()) : null;
            case "avgWatchDuration":
                return row.hasTraffic ? numKey(d.getAvgWatchDuration()) : null;
            case "completeRate":
                return row.hasTraffic ? numKey(d.getCompleteRate()) : null;
            case "followers":
                return row.hasUi ? numKey(d.getFollowers()) : null;
            case "fans":
                return row.hasUi ? numKey(d.getFans()) : null;
            case "followersGained":
                return row.hasUi ? numKey(d.getFollowersGained()) : null;
            case "likeAndCollect":
                return row.hasUi ? numKey(d.getLikeAndCollect()) : null;
            case "actives":
                return row.hasMpd ? numKey(d.getActives()) : null;
            case "posts":
                return row.hasMpd ? numKey(d.getPosts()) : null;
            case "comments":
                return row.hasMpd ? numKey(d.getComments()) : null;
            case "flowing":
                return row.hasMpd ? numKey(d.getFlowing()) : null;
            case "groupNum":
                return numKey(d.getGroupNum());
            default:
                return null;
        }
    }

    private static Double numKey(String s) {
        if (s == null || s.isBlank()) return null;
        try {
            return Double.parseDouble(s.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static int parseIntSafe(String s) {
        if (s == null || s.isBlank()) return 0;
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private int safeAccountIdCompare(AccountData a, AccountData b) {
        try {
            return Long.compare(Long.parseLong(a.getAccountId()), Long.parseLong(b.getAccountId()));
        } catch (NumberFormatException e) {
            return nullSafeCompare(a.getAccountId(), b.getAccountId());
        }
    }

    private int nullSafeCompare(String a, String b) {
        if (a == null && b == null) return 0;
        if (a == null) return 1;
        if (b == null) return -1;
        return a.compareTo(b);
    }

    private long parseLong(String s) {
        if (s == null || s.isBlank()) return 0L;
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    private double parseDouble(String s) {
        if (s == null || s.isBlank()) return 0.0;
        try {
            return Double.parseDouble(s.trim());
        } catch (NumberFormatException e) {
            return 0.0;
        }
    }


    /**
     * 根据字段配置设置数据
     *
     * @param builder     VO构建器
     * @param baseDataVO  字段配置
     * @param accountData 数据源
     * @param fieldType   字段类型
     */
    private void setFieldData(AccountDataVO.AccountDataVOBuilder builder, BaseDataVO baseDataVO,
                              AccountData accountData, HotPostPointsDataEnum fieldType) {
        if (ObjectUtil.isEmpty(baseDataVO) || ObjectUtil.isEmpty(baseDataVO.getFieldData())) {
            return;
        }

        // 遍历配置的字段
        for (Map<String, String> fieldMap : baseDataVO.getFieldData()) {
            String point = fieldMap.get("point");
            if (ObjectUtil.isEmpty(point)) {
                continue;
            }

            // 根据字段类型和point值设置对应的数据
            switch (fieldType) {
                case ACCOUNTDATA:
                    setAccountPointData(builder, point, accountData);
                    break;
                case BASEDATA:
                    setBaseDataPointData(builder, point, accountData);
                    break;
                case INTERACTIVITYDATA:
                    setInteractionDataPointData(builder, point, accountData);
                    break;
                case RECOMMENDDATA:
                    setRecommendDataPointData(builder, point, accountData);
                    break;
                case PLATFORMDATA:
                    setPlatformDataPointData(builder, point, accountData);
                    break;
            }
        }
    }


    /**
     * 设置账号信息字段数据
     */
    private void setAccountPointData(AccountDataVO.AccountDataVOBuilder builder, String point,
                                     AccountData accountData) {
        switch (point) {
            case "accountId":
                builder.accountId(accountData.getAccountId());
                break;
            case "nickName":
                builder.nickName(accountData.getNickName());
                break;
            case "suiteName":
                builder.suiteName(accountData.getSuiteName());
                break;
            case "deviceIp":
                builder.deviceIp(accountData.getDeviceIp());
                break;
            case "deviceStatus":
                builder.deviceStatus(accountData.getDeviceStatus());
                break;
            case "remark":
                builder.remark(accountData.getRemark());
                break;
        }
    }

    /**
     * 设置基础数据字段数据
     */
    private void setBaseDataPointData(AccountDataVO.AccountDataVOBuilder builder, String point,
                                      AccountData accountData) {
        switch (point) {
            case "totalPosts":
                builder.totalPosts(accountData.getTotalPosts());
                break;
            case "followers":
                builder.followers(accountData.getFollowers());
                break;
            case "fans":
                builder.fans(accountData.getFans());
                break;
            case "followersGained":
                builder.followersGained(accountData.getFollowersGained());
                break;
            case "likeAndCollect":
                builder.likeAndCollect(accountData.getLikeAndCollect());
                break;
        }
    }

    /**
     * 设置互动数据字段数据
     */
    private void setInteractionDataPointData(AccountDataVO.AccountDataVOBuilder builder, String point,
                                             AccountData accountData) {
        switch (point) {
            case "interactions":
                builder.interactions(accountData.getInteractions());
                break;
            case "interactionRate":
                builder.interactionRate(accountData.getInteractionRate());
                break;
            case "clickRate":
                builder.clickRate(accountData.getClickRate());
                break;
            case "avgWatchDuration":
                builder.avgWatchDuration(accountData.getAvgWatchDuration());
                break;
            case "completeRate":
                builder.completeRate(accountData.getCompleteRate());
        }
    }

    /**
     * 设置推荐数据字段数据
     */
    private void setRecommendDataPointData(AccountDataVO.AccountDataVOBuilder builder, String point,
                                           AccountData accountData) {
        // 推荐数据字段根据实际需求设置
        switch (point) {
            case "clickRate":
                builder.clickRate(accountData.getClickRate());
                break;
            case "avgWatchDuration":
                builder.avgWatchDuration(accountData.getAvgWatchDuration());
                break;
            case "completeRate":
                builder.completeRate(accountData.getCompleteRate());
                break;
        }
    }

    /**
     * 设置平台数据字段数据
     */
    private void setPlatformDataPointData(AccountDataVO.AccountDataVOBuilder builder, String point,
                                          AccountData accountData) {
        // 平台数据字段根据实际需求设置
        switch (point) {
            case "actives":
                builder.actives(accountData.getActives());
                break;
            case "posts":
                builder.posts(accountData.getPosts());
                break;
            case "comments":
                builder.comments(accountData.getComments());
                break;
            case "flowing":
                builder.flowing(accountData.getFlowing());
                break;
        }
    }

    /**
     * 查询账号热帖数据
     *
     * @param dto 查询参数
     * @return 结果
     */
    /**
     * 查询账号热帖数据
     *
     * @param dto 查询参数
     * @return 结果
     */
    @Override
    public Page<AccountHotPostDataVO> findAccountHotPostDataPage(AccountsDataFindDTO dto) {

        Long userId = SecurityUtils.getUserId();
        if (ObjectUtil.isEmpty(userId)) {
            String message = messageSource.getMessage("error.login.required", null,
                    "请先登录", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        String key = "points:" + PointsEnum.HOTPOST + ":" + dto.getAppId() + ":" + userId;
        // 获取最后一个元素的值，是最新的配置字段
        PointsVO points = (PointsVO) redisTemplate.opsForList().index(key, -1);

        // 过滤数据，如果是锁定的数据则展示在最前面
        String lockKey = "lock_data:" + PointsEnum.HOTPOST + ":" + userId;
        List<String> lockIds = new ArrayList<>();

        List<Object> rawLockData = redisTemplate.opsForList().range(lockKey, 0, -1);

        // 将rawLockData的值复制给lockIds
        if (rawLockData != null && !rawLockData.isEmpty()) {
            for (Object item : rawLockData) {
                if (item == null) {
                    continue;
                }

                // 1. 如果已经是 List 类型
                if (item instanceof List<?>) {
                    for (Object elem : (List<?>) item) {
                        if (elem != null) {
                            String value = elem.toString().trim();
                            if (!value.isBlank() && !value.equals("java.util.ArrayList")) {
                                lockIds.add(value);
                            }
                        }
                    }
                }
                // 2. 如果是 fastjson JSONArray
                else if (item instanceof com.alibaba.fastjson2.JSONArray) {
                    com.alibaba.fastjson2.JSONArray jsonArray = (com.alibaba.fastjson2.JSONArray) item;
                    for (int i = 0; i < jsonArray.size(); i++) {
                        Object val = jsonArray.get(i);
                        if (val != null) {
                            String value = val.toString().trim();
                            if (!value.isBlank() && !value.equals("java.util.ArrayList")) {
                                lockIds.add(value);
                            }
                        }
                    }
                }
                // 3. 如果是字符串
                else if (item instanceof String) {
                    String str = ((String) item).trim();
                    if (str.isBlank() || str.equals("java.util.ArrayList")) {
                        continue;
                    }

                    // 判断是不是JSON数组格式，比如 "[\"4711\"]" 或 "[4711]"
                    if (str.startsWith("[") && str.endsWith("]")) {
                        try {
                            // 尝试解析为 JSON 数组
                            Object parsed = JSON.parse(str);
                            if (parsed instanceof List) {
                                List<?> list = (List<?>) parsed;
                                for (Object elem : list) {
                                    if (elem != null) {
                                        String value = elem.toString().trim();
                                        if (!value.isBlank()) {
                                            lockIds.add(value);
                                        }
                                    }
                                }
                                continue;
                            }
                        } catch (Exception e) {
                            // 解析失败，继续按普通字符串处理
                        }
                    }

                    // 清除可能的引号和方括号
                    str = str.replaceAll("[\"\\[\\]]", "").trim();
                    if (!str.isBlank()) {
                        lockIds.add(str);
                    }
                }
                // 4. 其他类型直接转字符串
                else {
                    String str = item.toString().trim();
                    if (!str.isBlank() && !"java.util.ArrayList".equals(str)) {
                        lockIds.add(str);
                    }
                }
            }
        }

        // 去重并确保是纯净的 ID 列表
        lockIds = lockIds.stream()
                .filter(id -> id != null && !id.isBlank())
                .map(id -> id.replaceAll("[\"\\[\\]]", "").trim())
                .filter(id -> !id.isBlank() && !id.equals("java.util.ArrayList"))
                .distinct()
                .collect(Collectors.toCollection(ArrayList::new));
        // 权限隔离：非管理员用户只能查看自己分配的账号数据
        List<String> userAccountIds = new ArrayList<>();
        if (!SecurityUtils.isAdmin(userId)) {
            // 获取用户绑定的账号 ID 列表
            userAccountIds = userAccountRepository.list(new LambdaQueryWrapper<UserAccount>()
                            .eq(UserAccount::getUserId, userId)
                            .eq(UserAccount::getAppId,dto.getAppId()))
                    .stream()
                    .map(UserAccount::getAccountId)
                    .map(String::valueOf)
                    .toList();

            // 如果用户没有绑定任何账号，直接返回空分页
            if (userAccountIds.isEmpty()) {
                Page<AccountHotPostDataVO> emptyPage = new Page<>();
                emptyPage.setCurrent(dto.getCurrent());
                emptyPage.setSize(dto.getSize());
                emptyPage.setTotal(0);
                emptyPage.setPages(0);
                emptyPage.setRecords(new ArrayList<>());
                return emptyPage;
            }
        }

        // ============ 重构后:多查询 + Java 聚合 (DataCenterHotPostAggregator) ============
        // 调 aggregator 拿到排序+去重后的全量 List + 过滤前 total
        DataCenterHotPostAggregator.AggregationResult aggResult =
                hotPostAggregator.aggregateHotPost(dto, lockIds, userAccountIds);

        // 1. 应用 deleteIds 排除(aggregator 内部已做了 url-间接排除,这里只做直接的 id 排除)
        List<DataCenterOverviewHotPostAll> filteredRecords = new ArrayList<>(aggResult.rows);
        if (CollUtil.isNotEmpty(dto.getDeleteIds())) {
            Set<String> delSet = new HashSet<>(dto.getDeleteIds());
            filteredRecords = filteredRecords.stream()
                    .filter(r -> !delSet.contains(r.getId()))
                    .collect(Collectors.toList());
        }

        long totalBeforeDelete = aggResult.totalBeforeDelete;
        int deletedCount = dto.getDeleteIds() != null ? dto.getDeleteIds().size() : 0;
        long actualTotal = Math.max(0, totalBeforeDelete - deletedCount);

        // 2. 计算 newCurrent:钉到最后一页(沿用旧逻辑)
        long newCurrent = dto.getCurrent();
        long totalOriginalPages = totalBeforeDelete > 0 ? (totalBeforeDelete + dto.getSize() - 1) / dto.getSize() : 0;
        if (totalOriginalPages > 0 && newCurrent > totalOriginalPages) {
            newCurrent = totalOriginalPages;
        }

        // 3. 切片:当前页区间 [from, to)
        int from = (int) ((newCurrent - 1) * dto.getSize());
        int to = (int) Math.min((long) from + dto.getSize(), filteredRecords.size());
        List<DataCenterOverviewHotPostAll> currentPageRecords = from >= filteredRecords.size()
                ? Collections.emptyList()
                : filteredRecords.subList(from, to);

        // 4. 创建 resultPage
        Page<AccountHotPostDataVO> resultPage = new Page<>();
        resultPage.setCurrent(newCurrent);
        resultPage.setSize(dto.getSize());
        resultPage.setTotal(actualTotal);
        resultPage.setPages(actualTotal == 0 ? 0 : (long) Math.ceil((double) actualTotal / dto.getSize()));
        resultPage.setRecords(new ArrayList<>());

        List<String> finalLockIds = lockIds;
        for (DataCenterOverviewHotPostAll dataCenterOverview : currentPageRecords) {
            AccountHotPostDataVO.AccountHotPostDataVOBuilder builder = AccountHotPostDataVO.builder();

            // 设置锁定状态
            boolean isLocked = finalLockIds.contains(String.valueOf(dataCenterOverview.getId()));
            builder.locked(isLocked);

            // 如果没有配置字段或者是管理员，则返回所有字段
            if (ObjectUtil.isEmpty(points)) {
                resultPage.getRecords().add(builder
                        .id(dataCenterOverview.getId())
                        .deviceIp(dataCenterOverview.getDeviceIp())
                        .deviceStatus(dataCenterOverview.getDeviceStatus())
                        .nickName(dataCenterOverview.getNickName())
                        .publishTime(dataCenterOverview.getPublishTime())
                        .title(dataCenterOverview.getTitle())
                        .workTag(dataCenterOverview.getWorkTag())
                        .workUrl(dataCenterOverview.getWorkUrl())
                        .workType(dataCenterOverview.getWorkType())
                        .updateTime(dataCenterOverview.getUpdateTime())
                        .exposures(dataCenterOverview.getExposures())
                        .views(dataCenterOverview.getViews())
                        .likes(dataCenterOverview.getLikes())
                        .comments(dataCenterOverview.getComments())
                        .collects(dataCenterOverview.getCollects())
                        .shares(dataCenterOverview.getShares())
                        .fansIncrements(dataCenterOverview.getFansIncrements())
                        .interactions(dataCenterOverview.getInteractions())
                        .interactionRate(dataCenterOverview.getInteractionRate())
                        .clickRate(dataCenterOverview.getClickRate())
                        .avgWatchDuration(dataCenterOverview.getAvgWatchDuration())
                        .completeRate(dataCenterOverview.getCompleteRate())
                        .sourceHomepage(dataCenterOverview.getSourceHomepage())
                        .weightScore(dataCenterOverview.getWeightScore())
                        .deviceId(dataCenterOverview.getDeviceId())
                        .deviceIdx(dataCenterOverview.getDeviceIdx())
                        .deviceAliases(dataCenterOverview.getDeviceAliases())
                        .deviceNum(dataCenterOverview.getDeviceNum())
                        .connIp(dataCenterOverview.getConnIp())
                        .connPort(dataCenterOverview.getConnPort())
                        .build());
            } else {
                // 根据配置的字段筛选数据
                assert points != null;
                setHotPostFieldData(builder, points.getAccountPoints(), dataCenterOverview, HotPostPointsDataEnum.ACCOUNTDATA);
                setHotPostFieldData(builder, points.getBaseDataPoints(), dataCenterOverview, HotPostPointsDataEnum.BASEDATA);
                setHotPostFieldData(builder, points.getInteractionDataPoints(), dataCenterOverview, HotPostPointsDataEnum.INTERACTIVITYDATA);
                setHotPostFieldData(builder, points.getRecommendDataPoints(), dataCenterOverview, HotPostPointsDataEnum.RECOMMENDDATA);
                setHotPostFieldData(builder, points.getPlatformDataPoints(), dataCenterOverview, HotPostPointsDataEnum.PLATFORMDATA);
                setHotPostFieldData(builder, points.getWorkDataPoints(), dataCenterOverview, HotPostPointsDataEnum.WORKDATA);

                // 设备的基础信息
                builder.id(dataCenterOverview.getId());
                builder.deviceId(dataCenterOverview.getDeviceId());
                builder.deviceStatus(dataCenterOverview.getDeviceStatus());
                builder.deviceIdx(dataCenterOverview.getDeviceIdx());
                builder.deviceNum(dataCenterOverview.getDeviceNum());
                builder.deviceAliases(dataCenterOverview.getDeviceAliases());
                builder.connIp(dataCenterOverview.getConnIp());
                builder.connPort(dataCenterOverview.getConnPort());

                resultPage.getRecords().add(builder.build());
            }
        }

        return resultPage;
    }


    /**
     * 根据字段配置设置热帖数据
     *
     * @param builder            VO构建器
     * @param baseDataVO         字段配置
     * @param dataCenterOverview 数据源
     * @param fieldType          字段类型
     */
    private void setHotPostFieldData(AccountHotPostDataVO.AccountHotPostDataVOBuilder builder, BaseDataVO baseDataVO,
                                     DataCenterOverviewHotPostAll dataCenterOverview, HotPostPointsDataEnum fieldType) {
        if (ObjectUtil.isEmpty(baseDataVO) || ObjectUtil.isEmpty(baseDataVO.getFieldData())) {
            return;
        }

        // 遍历配置的字段
        for (Map<String, String> fieldMap : baseDataVO.getFieldData()) {
            String point = fieldMap.get("point");
            if (ObjectUtil.isEmpty(point)) {
                continue;
            }

            // 根据字段类型和point值设置对应的数据
            switch (fieldType) {
                case ACCOUNTDATA:
                    setHotPostAccountPointData(builder, point, dataCenterOverview);
                    break;
                case WORKDATA:
                    setHotPostWorkDataPointData(builder, point, dataCenterOverview);
                    break;
                case BASEDATA:
                    setHotPostBaseDataPointData(builder, point, dataCenterOverview);
                    break;
                case INTERACTIVITYDATA:
                    setHotPostInteractionDataPointData(builder, point, dataCenterOverview);
                    break;
                case RECOMMENDDATA:
                    setHotPostRecommendDataPointData(builder, point, dataCenterOverview);
                    break;

            }
        }
    }

    /**
     * 设置热帖账号信息字段数据
     */
    private void setHotPostAccountPointData(AccountHotPostDataVO.AccountHotPostDataVOBuilder builder, String point,
                                            DataCenterOverviewHotPostAll dataCenterOverview) {
        switch (point) {
            case "deviceIp":
                builder.deviceIp(dataCenterOverview.getDeviceIp());
                break;
            case "nickName":
                builder.nickName(dataCenterOverview.getNickName());
                break;
            case "remark":
                builder.remark(dataCenterOverview.getRemark());
                break;
        }
    }

    /**
     * 设置热帖基础数据字段数据
     */
    private void setHotPostBaseDataPointData(AccountHotPostDataVO.AccountHotPostDataVOBuilder builder, String point,
                                             DataCenterOverviewHotPostAll dataCenterOverview) {
        switch (point) {
            case "exposures":
                builder.exposures(dataCenterOverview.getExposures());
                break;
            case "views":
                builder.views(dataCenterOverview.getViews());
                break;
            case "likes":
                builder.likes(dataCenterOverview.getLikes());
                break;
            case "comments":
                builder.comments(dataCenterOverview.getComments());
                break;
            case "collects":
                builder.collects(dataCenterOverview.getCollects());
                break;
            case "shares":
                builder.shares(dataCenterOverview.getShares());
                break;
            case "fansIncrements":
                builder.fansIncrements(dataCenterOverview.getFansIncrements());
                break;
        }
    }

    /**
     * 设置热帖互动数据字段数据
     */
    private void setHotPostInteractionDataPointData(AccountHotPostDataVO.AccountHotPostDataVOBuilder builder, String point,
                                                    DataCenterOverviewHotPostAll dataCenterOverview) {
        switch (point) {
            case "interactions":
                builder.interactions(dataCenterOverview.getInteractions());
                break;
            case "interactionRate":
                builder.interactionRate(dataCenterOverview.getInteractionRate());
                break;
        }
    }

    /**
     * 设置热帖推荐数据字段数据
     */
    private void setHotPostRecommendDataPointData(AccountHotPostDataVO.AccountHotPostDataVOBuilder builder, String point,
                                                  DataCenterOverviewHotPostAll dataCenterOverview) {
        switch (point) {
            case "clickRate":
                builder.clickRate(dataCenterOverview.getClickRate());
                break;
            case "avgWatchDuration":
                builder.avgWatchDuration(dataCenterOverview.getAvgWatchDuration());
                break;
            case "completeRate":
                builder.completeRate(dataCenterOverview.getCompleteRate());
                break;
            case "sourceHomepage":
                builder.sourceHomepage(dataCenterOverview.getSourceHomepage());
                break;
            case "weightScore":
                builder.weightScore(dataCenterOverview.getWeightScore());
                break;
        }
    }

    /**
     * 设置热帖作品数据字段数据
     */
    private void setHotPostWorkDataPointData(AccountHotPostDataVO.AccountHotPostDataVOBuilder builder, String point,
                                             DataCenterOverviewHotPostAll dataCenterOverview) {
        switch (point) {
            case "publishTime":
                builder.publishTime(dataCenterOverview.getPublishTime());
                break;
            case "title":
                builder.title(dataCenterOverview.getTitle());
                break;
            case "workTag":
                builder.workTag(dataCenterOverview.getWorkTag());
                break;
            case "workUrl":
                builder.workUrl(dataCenterOverview.getWorkUrl());
                break;
            case "workType":
                builder.workType(dataCenterOverview.getWorkType());
                break;
            case "updateTime":
                builder.updateTime(dataCenterOverview.getUpdateTime());
                break;
        }
    }

    /**
     * 查询账号其他数据
     *
     * @param dto 查询参数
     * @return 结果
     */
    @Override
    public Page<AccountHotPostDataVO> findAccountOtherDataPage(AccountsOtherDataFindDTO dto) {
        // 获取要展示的字段
        Long userId = SecurityUtils.getUserId();
        if (ObjectUtil.isEmpty(userId)) {
            String message = messageSource.getMessage("error.login.required", null,
                    "请先登录", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        String key = "points:" + PointsEnum.OTHER + ":" + dto.getAppId() + ":" + userId;
        // 获取最后一个元素的值，是最新的配置字段
        PointsVO points = (PointsVO) redisTemplate.opsForList().index(key, -1);

        // 过滤数据，如果是锁定的数据则展示在最前面
        String lockKey = "lock_data:" + PointsEnum.OTHER + ":" + dto.getAccountId() + ":" + userId;
        List<String> lockIds = new ArrayList<>();

        List<Object> rawLockData = redisTemplate.opsForList().range(lockKey, 0, -1);
        // 将rawLockData的值复制给lockIds
        if (!rawLockData.isEmpty()) {
            for (Object item : rawLockData) {
                if (item == null) {
                    continue;
                }
                // 情况1：已经是 List
                if (item instanceof List<?>) {
                    for (Object elem : (List<?>) item) {
                        if (elem != null) {
                            lockIds.add(elem.toString());
                        }
                    }
                }
                // 情况2：fastjson JSONArray
                else if (item instanceof com.alibaba.fastjson2.JSONArray) {
                    com.alibaba.fastjson2.JSONArray jsonArray = (com.alibaba.fastjson2.JSONArray) item;
                    for (int i = 0; i < jsonArray.size(); i++) {
                        Object val = jsonArray.get(i);
                        if (val != null) {
                            lockIds.add(val.toString());
                        }
                    }
                }
                // 情况3：字符串，优先尝试解析为JSON数组
                else if (item instanceof String) {
                    String str = ((String) item).trim();
                    if (str.startsWith("[") && str.endsWith("]")) {
                        try {
                            // 尝试解析为JSON数组
                            List<String> parsedList = JSON.parseArray(str, String.class);
                            lockIds.addAll(parsedList);
                            continue;
                        } catch (Exception ignored) {
                            // 解析失败，当作普通字符串处理
                        }
                    }
                    // 直接作为单个ID加入
                    lockIds.add(str);
                }
                // 情况4：其他类型，直接转字符串
                else {
                    lockIds.add(item.toString());
                }
            }
        }

        lockIds = lockIds.stream()
                .filter(id -> id != null && !id.isBlank() && !"java.util.ArrayList".equals(id))
                .distinct()
                .toList();

        // 权限隔离：非管理员用户只能查看自己分配的账号数据
        List<String> userAccountIds = new ArrayList<>();
        if (!SecurityUtils.isAdmin(userId)) {
            // 获取用户绑定的账号 ID 列表
            userAccountIds = userAccountRepository.list(new LambdaQueryWrapper<UserAccount>()
                            .eq(UserAccount::getUserId, userId)
                            .eq(UserAccount::getAppId,dto.getAppId()))
                    .stream()
                    .map(UserAccount::getAccountId)
                    .map(String::valueOf)
                    .toList();

            // 如果用户没有绑定任何账号，直接返回空分页
            if (userAccountIds.isEmpty()) {
                Page<AccountHotPostDataVO> emptyPage = new Page<>();
                emptyPage.setCurrent(dto.getCurrent());
                emptyPage.setSize(dto.getSize());
                emptyPage.setTotal(0);
                emptyPage.setPages(0);
                emptyPage.setRecords(new ArrayList<>());
                return emptyPage;
            }
        }

        // ============ 重构后:多查询 + Java 聚合 (DataCenterHotPostAggregator) ============
        // 调 aggregator 拿到排序+去重后的全量 List + 过滤前 total
        DataCenterHotPostAggregator.AggregationResult aggResult =
                hotPostAggregator.aggregateOtherPost(dto, lockIds, userAccountIds);

        // 1. 应用 deleteIds 排除(aggregator 内部已做了 url-间接排除,这里只做直接的 id 排除)
        List<DataCenterOverviewHotPostAll> filteredRecords = new ArrayList<>(aggResult.rows);
        if (CollUtil.isNotEmpty(dto.getDeleteIds())) {
            Set<String> delSet = new HashSet<>(dto.getDeleteIds());
            filteredRecords = filteredRecords.stream()
                    .filter(r -> !delSet.contains(r.getId()))
                    .collect(Collectors.toList());
        }

        long totalBeforeDelete = aggResult.totalBeforeDelete;
        int deletedCount = dto.getDeleteIds() != null ? dto.getDeleteIds().size() : 0;
        long actualTotal = Math.max(0, totalBeforeDelete - deletedCount);

        // 2. 计算 newCurrent:钉到最后一页(沿用旧逻辑)
        long newCurrent = dto.getCurrent();
        long totalOriginalPages = totalBeforeDelete > 0 ? (totalBeforeDelete + dto.getSize() - 1) / dto.getSize() : 0;
        if (totalOriginalPages > 0 && newCurrent > totalOriginalPages) {
            newCurrent = totalOriginalPages;
        }

        // 3. 切片:当前页区间 [from, to)
        int from = (int) ((newCurrent - 1) * dto.getSize());
        int to = (int) Math.min((long) from + dto.getSize(), filteredRecords.size());
        List<DataCenterOverviewHotPostAll> currentPageRecords = from >= filteredRecords.size()
                ? Collections.emptyList()
                : filteredRecords.subList(from, to);

        // 创建新的分页对象
        Page<AccountHotPostDataVO> resultPage = new Page<>();
        resultPage.setCurrent(newCurrent);
        resultPage.setSize(dto.getSize());
        resultPage.setTotal(actualTotal);
        resultPage.setPages(actualTotal == 0 ? 0 : (long) Math.ceil((double) actualTotal / dto.getSize()));
        resultPage.setRecords(new ArrayList<>());

        List<String> finalLockIds = lockIds;
        for (DataCenterOverviewHotPostAll dataCenterOverview : currentPageRecords) {
            AccountHotPostDataVO.AccountHotPostDataVOBuilder builder = AccountHotPostDataVO.builder();

            // 设置锁定状态
            boolean isLocked = finalLockIds.contains(String.valueOf(dataCenterOverview.getId()));
            builder.locked(isLocked);

            if (ObjectUtil.isEmpty(points)) {
                resultPage.getRecords().add(builder
                        .id(dataCenterOverview.getId())
                        .deviceIp(dataCenterOverview.getDeviceIp())
                        .deviceStatus(dataCenterOverview.getDeviceStatus())
                        .publishTime(dataCenterOverview.getPublishTime())
                        .remark(dataCenterOverview.getRemark())
                        .exposures(dataCenterOverview.getExposures())
                        .fansIncrements(dataCenterOverview.getFansIncrements())
                        .title(dataCenterOverview.getTitle())
                        .workTag(dataCenterOverview.getWorkTag())
                        .workUrl(dataCenterOverview.getWorkUrl())
                        .workType(dataCenterOverview.getWorkType())
                        .updateTime(dataCenterOverview.getUpdateTime())
                        .views(dataCenterOverview.getViews())
                        .likes(dataCenterOverview.getLikes())
                        .comments(dataCenterOverview.getComments())
                        .collects(dataCenterOverview.getCollects())
                        .shares(dataCenterOverview.getShares())
                        .interactions(dataCenterOverview.getInteractions())
                        .interactionRate(dataCenterOverview.getInteractionRate())
                        .clickRate(dataCenterOverview.getClickRate())
                        .avgWatchDuration(dataCenterOverview.getAvgWatchDuration())
                        .completeRate(dataCenterOverview.getCompleteRate())
                        .sourceHomepage(dataCenterOverview.getSourceHomepage())
                        .weightScore(dataCenterOverview.getWeightScore())
                        .deviceId(dataCenterOverview.getDeviceId())
                        .deviceNum(dataCenterOverview.getDeviceNum())
                        .deviceIdx(dataCenterOverview.getDeviceIdx())
                        .deviceAliases(dataCenterOverview.getDeviceAliases())
                        .connIp(dataCenterOverview.getConnIp())
                        .connPort(dataCenterOverview.getConnPort())
                        .accountId(dataCenterOverview.getAccountId())
                        .build());
            } else {
                // 根据配置的字段筛选数据
                assert points != null;
                setHotPostFieldData(builder, points.getAccountPoints(), dataCenterOverview, HotPostPointsDataEnum.ACCOUNTDATA);
                setHotPostFieldData(builder, points.getBaseDataPoints(), dataCenterOverview, HotPostPointsDataEnum.BASEDATA);
                setHotPostFieldData(builder, points.getInteractionDataPoints(), dataCenterOverview, HotPostPointsDataEnum.INTERACTIVITYDATA);
                setHotPostFieldData(builder, points.getRecommendDataPoints(), dataCenterOverview, HotPostPointsDataEnum.RECOMMENDDATA);
                setHotPostFieldData(builder, points.getPlatformDataPoints(), dataCenterOverview, HotPostPointsDataEnum.PLATFORMDATA);
                setHotPostFieldData(builder, points.getWorkDataPoints(), dataCenterOverview, HotPostPointsDataEnum.WORKDATA);

                // 设备的基础信息
                builder.id(dataCenterOverview.getId());
                builder.accountId(dataCenterOverview.getAccountId());
                builder.deviceId(dataCenterOverview.getDeviceId());
                builder.deviceStatus(dataCenterOverview.getDeviceStatus());
                builder.deviceIdx(dataCenterOverview.getDeviceIdx());
                builder.deviceNum(dataCenterOverview.getDeviceNum());
                builder.deviceAliases(dataCenterOverview.getDeviceAliases());
                builder.connIp(dataCenterOverview.getConnIp());
                builder.connPort(dataCenterOverview.getConnPort());

                resultPage.getRecords().add(builder.build());
            }
        }

        return resultPage;
    }


    /**
     * 查询账号数据总数
     *
     * @param dto 查询参数
     * @return 结果
     */
    @Override
    public AccountsTotalDataVO findAccountsTotalData(AccountsTotalDataFindDTO dto) {

        Long userId = SecurityUtils.getUserId();

        AccountsTotalDataVO accountsTotalDataVO = new AccountsTotalDataVO();
        if (dto.getCustom().equals(PointsEnum.ACCOUNT)) {
            // 新数据源: social_post_metrics(MySQL 最新态) + sma_metrics.user_metrics(TDengine)
            List<String> accountIds = dto.getAccountIds();
            if (ObjectUtil.isEmpty(accountIds)) {
                return accountsTotalDataVO;
            }
            // 作品指标一次 SQL 聚合,流量分析与测点共用
            Map<String, PostMetricAggVO> postAgg = accountAggregator.queryPostMetricAgg(
                    accountIds, dto.getAppId(), dto.getStartTime(), dto.getEndTime());
            Map<String, TrafficAggregateVO> trafficMap = accountAggregator.toTraffic(postAgg);
            Map<String, MeasurePointAggregateVO> mpdMap = accountAggregator.toMeasurePoints(postAgg);
            Map<String, UserInfoAggregateVO> uiMap = accountAggregator.aggregateUserInfo(
                    accountIds, dto.getStartTime(), dto.getEndTime());

            // 账号个数
            accountsTotalDataVO.setTotalAccounts(String.valueOf(accountIds.size()));
            // 总发帖数 / 总互动量 / 累计评论(来自作品指标)
            accountsTotalDataVO.setTotalPosts(String.valueOf(trafficMap.values().stream()
                    .mapToInt(TrafficAggregateVO::getTotalPosts).sum()));
            accountsTotalDataVO.setTotalInteractions(String.valueOf(trafficMap.values().stream()
                    .mapToLong(TrafficAggregateVO::getInteractions).sum()));
            accountsTotalDataVO.setTotalCommentsIncrement(String.valueOf(trafficMap.values().stream()
                    .mapToLong(TrafficAggregateVO::getTotalComments).sum()));

            // 总点赞与收藏(与列表同口径: 区间内作品点赞 + 收藏)
            accountsTotalDataVO.setTotalLikesAndCollect(String.valueOf(trafficMap.values().stream()
                    .mapToLong(t -> (t.getTotalLikes() != null ? t.getTotalLikes() : 0L)
                            + (t.getTotalCollects() != null ? t.getTotalCollects() : 0L)).sum()));

            // 用户指标(TDengine user_metrics 最新快照)
            accountsTotalDataVO.setTotalFollowers(String.valueOf(uiMap.values().stream()
                    .mapToInt(UserInfoAggregateVO::getLatestFollows).sum()));
            accountsTotalDataVO.setTotalFans(String.valueOf(uiMap.values().stream()
                    .mapToInt(UserInfoAggregateVO::getLatestFans).sum()));
            accountsTotalDataVO.setTotalFansIncrement(String.valueOf(uiMap.values().stream()
                    .mapToInt(UserInfoAggregateVO::getFansIncrement).sum()));

            // 测点(由 social_post_metrics 派生,actives 无源固定 0)
            accountsTotalDataVO.setTotalActives(String.valueOf(mpdMap.values().stream()
                    .mapToLong(m -> m.getActives() != null ? m.getActives() : 0L).sum()));
            accountsTotalDataVO.setTotalPlatformPosts(String.valueOf(mpdMap.values().stream()
                    .mapToInt(m -> m.getPosts() != null ? m.getPosts() : 0).sum()));
            accountsTotalDataVO.setTotalFollowersIncrement(String.valueOf(mpdMap.values().stream()
                    .mapToInt(m -> m.getFlowing() != null ? m.getFlowing() : 0).sum()));
        } else if (dto.getCustom().equals(PointsEnum.HOTPOST) || dto.getCustom().equals(PointsEnum.OTHER)) {
            // 新数据源: social_post_metrics → SQL 端整体求和(不再拉全部作品行到 Java)
            PostMetricSumVO sum = dataOverviewTrafficAnalysisRepository.sumPostMetrics(
                    dto.getAccountIds(), null, dto.getStartTime(), dto.getEndTime());
            if (sum == null || sum.getPostCount() == null || sum.getPostCount() == 0) {
                return new AccountsTotalDataVO();
            }
            // 总笔记数:账号个数
            if (ObjectUtil.isNotEmpty(dto.getAccountIds())) {
                accountsTotalDataVO.setTotalNotes(String.valueOf(dto.getAccountIds().size()));
            }
            // 总曝光/观看/点赞/评论/收藏/分享/涨粉/互动(格式沿用原 String.valueOf(double),如 "12.0")
            accountsTotalDataVO.setTotalExposures(String.valueOf(dz(sum.getExposures())));
            accountsTotalDataVO.setTotalViews(String.valueOf(dz(sum.getViews())));
            accountsTotalDataVO.setTotalLikes(String.valueOf(dz(sum.getLikes())));
            accountsTotalDataVO.setTotalComments(String.valueOf(dz(sum.getComments())));
            accountsTotalDataVO.setTotalCollects(String.valueOf(dz(sum.getCollects())));
            accountsTotalDataVO.setTotalShares(String.valueOf(dz(sum.getShares())));
            accountsTotalDataVO.setTotalFansIncrement(String.valueOf(dz(sum.getFollowersGained())));
            accountsTotalDataVO.setTotalInteractions(String.valueOf(sum.getInteractions() == null ? 0L : sum.getInteractions()));
        }

        return accountsTotalDataVO;
    }

    /**
     * 导出数据
     *
     * @param response 响应
     * @param dto      查询参数
     */
    @Override
    public void exportData(HttpServletResponse response, AccountsDataExportDTO dto) {
        if (ObjectUtil.isEmpty(dto.getAccountIds())) {
            String message = messageSource.getMessage("error.export.select.account", null,
                    "请先选择账号", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        Long userId = SecurityUtils.getUserId();
        if (ObjectUtil.isEmpty(userId)) {
            String message = messageSource.getMessage("error.login.required", null,
                    "请先登录", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        // 新数据源: 用 accountAggregator 组装 AccountData 列表
        List<Account> accounts = accountRepository.getService().list(
                new LambdaQueryWrapper<Account>().in(Account::getId, toLongList(dto.getAccountIds()))
                        .eq(Account::getDeleted, 0));
        if (ObjectUtil.isEmpty(accounts)) {
            return;
        }
        List<String> accountIds = dto.getAccountIds();
        List<String> deviceIps = accounts.stream().map(Account::getDeviceIp)
                .filter(StrUtil::isNotBlank).distinct().collect(Collectors.toList());
        // 作品指标一次 SQL 聚合(流量分析/测点共用) + 账号快照 + 社群数(一次 GROUP BY)
        Map<String, PostMetricAggVO> postAgg = accountAggregator.queryPostMetricAgg(
                accountIds, dto.getAppId(), null, null);
        Map<String, TrafficAggregateVO> trafficMap = accountAggregator.toTraffic(postAgg);
        Map<String, MeasurePointAggregateVO> mpdMap = accountAggregator.toMeasurePoints(postAgg);
        Map<String, UserInfoAggregateVO> uiMap = accountAggregator.aggregateUserInfo(
                accountIds, null, null);
        // 社群数 = 账号全部历史不同 group_name 数(与账号页一致),已由聚合批量得到,不再逐账号 listAccountGroupById
        Map<String, Integer> groupCountMap = accountAggregator.aggregateGroupCounts(accountIds, null, null);
        Map<String, MobileDevice> deviceByIp = accountAggregator.fetchDevicesByIps(deviceIps);
        Map<String, String> suiteNameByAccId = accountAggregator.fetchSuiteNamesByAccountIds(accountIds);

        List<AccountData> accountData = accounts.stream()
                .map(a -> mergeToAccountData(a, trafficMap, uiMap, mpdMap, groupCountMap, deviceByIp, suiteNameByAccId))
                .collect(Collectors.toList());

        // 转换设备状态(groupNum 已由 mergeToAccountData 按批量结果设置)
        accountData.forEach(item -> item.setDeviceStatus(DeviceStateEnum.convertState(item.getDeviceStatus())));
        List<AccountsDataExport> accountsDataExports = BeanUtil.copyToList(accountData, AccountsDataExport.class);

        // 处理状态
        for (AccountsDataExport export : accountsDataExports) {
            if (export.getDeviceStatus() != null) {
                export.setDeviceStatus(messageSource.getMessage(
                        export.getDeviceStatus(),
                        null,
                        export.getDeviceStatus(),
                        LocaleContextHolder.getLocale()
                ));
            }
        }

        String key = "points:" + PointsEnum.ACCOUNT + ":" + dto.getAppId() + ":" + userId;
        PointsVO points = (PointsVO) redisTemplate.opsForList().index(key, -1);

        // 获取用户设置的字段
        LinkedHashSet<String> fields;
        if (ObjectUtil.isEmpty(points)) {
            // 导出全字段
            fields = new LinkedHashSet<>(Arrays.stream(AccountsDataExport.class.getDeclaredFields())
                    .map(Field::getName)
                    .toList());
        } else {
            // 获取用户设置的字段
            fields = getDisplayFields(points);
        }

        // 调用支持国际化的新方法
        writeExcelToResponseWithI18n(response, accountsDataExports, String.valueOf(LocalDateTime.now()) + "accounts_data", new ArrayList<>(fields), points);
    }

    /**
     * 支持国际化导出的Excel写入方法
     */
    private void writeExcelToResponseWithI18n(HttpServletResponse response,
                                              List<AccountsDataExport> exportList,
                                              String filename,
                                              List<String> includeFields,
                                              PointsVO points) { // 参数改为List<String>
        try {
            // 获取当前请求的语言环境
            Locale locale = LocaleContextHolder.getLocale();

            // 设置响应头
            response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
            response.setCharacterEncoding("utf-8");

            String fileName = URLEncoder.encode(filename + "_" + System.currentTimeMillis() + ".csv", "UTF-8").replaceAll("\\+", "%20");
            response.setHeader("Content-disposition", "attachment;filename*=utf-8''" + fileName);

            // 获取国际化标题
            String sheetName = messageSource.getMessage("excel.sheet.accounts.data", null, "Account Data Export", locale);

            // 获取国际化头部
            List<List<String>> localizedHead = getLocalizedHead(AccountsDataExport.class, locale, messageSource);

            LinkedHashSet<String> disDisplayFields = getDisDisplayFields(points);

            // 使用EasyExcel写出Excel文件
            if (includeFields != null && !includeFields.isEmpty()) {
                // 如果需要特定字段，则过滤列
                EasyExcel.write(response.getOutputStream())
                        .excludeColumnFiledNames(new ArrayList<>(disDisplayFields))
                        .head(getFilteredLocalizedHead(localizedHead, includeFields))
                        .registerWriteHandler(new LongestMatchColumnWidthStyleStrategy())
                        .sheet(sheetName)
                        .doWrite(filterByFields(exportList, includeFields));
            } else {
                EasyExcel.write(response.getOutputStream())
                        .head(localizedHead)
                        .registerWriteHandler(new LongestMatchColumnWidthStyleStrategy())
                        .sheet(sheetName)
                        .doWrite(exportList);
            }
        } catch (IOException e) {
            log.error("导出账号数据失败", e);
            String message = messageSource.getMessage("error.export.failed", null,
                    "导出失败，请联系管理员", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
    }

    /**
     * 根据字段列表过滤数据
     */
    private List<AccountsDataExport> filterByFields(List<AccountsDataExport> originalList, List<String> includeFields) {
        List<AccountsDataExport> filteredList = new ArrayList<>();
        for (AccountsDataExport item : originalList) {
            AccountsDataExport filteredItem = new AccountsDataExport();
            for (String fieldName : includeFields) {
                try {
                    Field field = AccountsDataExport.class.getDeclaredField(fieldName);
                    field.setAccessible(true);
                    Object value = field.get(item);
                    field.set(filteredItem, value);
                } catch (NoSuchFieldException | IllegalAccessException e) {
                    log.warn("字段 {} 不存在或无法访问", fieldName, e);
                }
            }
            filteredList.add(filteredItem);
        }
        return filteredList;
    }

    /**
     * 获取国际化头部
     */
    private List<List<String>> getLocalizedHead(Class<?> headClass, Locale locale, MessageSource messageSource) {
        List<List<String>> headList = new ArrayList<>();

        // 定义字段与国际化键的映射关系
        Map<String, String> fieldKeyMap = new HashMap<>();
        fieldKeyMap.put("accountId", "excel.header.account.id");
        fieldKeyMap.put("nickName", "excel.header.nick.name");
        fieldKeyMap.put("suiteName", "excel.header.suite.name");
        fieldKeyMap.put("deviceIp", "excel.header.device.ip");
        fieldKeyMap.put("deviceStatus", "excel.header.device.status");
        fieldKeyMap.put("remark", "excel.header.remark");
        fieldKeyMap.put("totalPosts", "excel.header.total.posts");
        fieldKeyMap.put("followers", "excel.header.followers");
        fieldKeyMap.put("fans", "excel.header.fans");
        fieldKeyMap.put("followersGained", "excel.header.followers.gained");
        fieldKeyMap.put("likeAndCollect", "excel.header.like.and.collect");
        fieldKeyMap.put("groupNum", "excel.header.groupNum");
        fieldKeyMap.put("interactions", "excel.header.interactions");
        fieldKeyMap.put("interactionRate", "excel.header.interaction.rate");
        fieldKeyMap.put("clickRate", "excel.header.click.rate");
        fieldKeyMap.put("avgWatchDuration", "excel.header.avg.watch.duration");
        fieldKeyMap.put("completeRate", "excel.header.complete.rate");
        fieldKeyMap.put("actives", "excel.header.actives");
        fieldKeyMap.put("posts", "excel.header.posts");

        // 获取所有字段并按顺序处理
        Field[] fields = headClass.getDeclaredFields();
        for (Field field : fields) {
            field.setAccessible(true);
            String fieldName = field.getName();

            if (fieldKeyMap.containsKey(fieldName)) {
                String key = fieldKeyMap.get(fieldName);
                String localizedHeader = messageSource.getMessage(key, null, fieldName, locale);
                headList.add(Collections.singletonList(localizedHeader));
            }
        }

        return headList;
    }

    /**
     * 根据字段列表过滤头部
     */
    private List<List<String>> getFilteredLocalizedHead(List<List<String>> originalHead, List<String> includeFields) {
        // 获取字段名称列表
        Field[] fields = AccountsDataExport.class.getDeclaredFields();
        Map<String, Integer> fieldIndexMap = new HashMap<>();
        for (int i = 0; i < fields.length; i++) {
            fieldIndexMap.put(fields[i].getName(), i);
        }

        // 创建过滤后的头部
        List<List<String>> filteredHead = new ArrayList<>();
        for (String fieldName : includeFields) {
            if (fieldIndexMap.containsKey(fieldName) && fieldIndexMap.get(fieldName) < originalHead.size()) {
                filteredHead.add(originalHead.get(fieldIndexMap.get(fieldName)));
            }
        }

        return filteredHead;
    }

    private List<AccountsOtherDataExport> otherFilterByFields(List<AccountsOtherDataExport> originalList, List<String> includeFields) {
        // 由于EasyExcel会根据表头自动过滤字段，这里不需要特殊处理数据
        // 但如果你需要完全过滤数据属性，可以创建一个新的类或使用反射
        return originalList;
    }




    /**
     * 获取用户设置为显示的字段列表，并按类中字段定义的顺序排序
     *
     * @param points PointsVO对象，包含字段配置信息
     * @param targetClass 目标类，用于确定字段顺序
     * @return List<String> 包含所有设置为显示的字段名的列表，按类中定义的顺序
     */
    private List<String> getDisplayFieldsOrdered(PointsVO points, Class<?> targetClass) {
        // 获取类中所有字段的顺序
        List<String> classFieldOrder = Arrays.stream(targetClass.getDeclaredFields())
                .map(Field::getName)
                .toList();

        // 获取用户设置为显示的所有字段
        Set<String> displayFieldsSet = getDisplayFields(points);

        // 按照类中字段定义的顺序过滤和排序
        return classFieldOrder.stream()
                .filter(displayFieldsSet::contains)  // 只保留用户设置为显示的字段
                .collect(Collectors.toList());
    }

    /**
     * 获取用户设置为显示的字段列表
     *
     * @param points PointsVO对象，包含字段配置信息
     * @return Set<String> 包含所有设置为显示的字段名的集合
     */
    private LinkedHashSet<String> getDisplayFields(PointsVO points) {
        LinkedHashSet<String> fields = new LinkedHashSet<>();

        if (points != null) {
            // 处理 accountPoints
            if (points.getAccountPoints() != null && points.getAccountPoints().getFieldData() != null) {
                List<String> accountFields = points.getAccountPoints().getFieldData().stream()
                        .filter(fieldMap -> "TRUE".equalsIgnoreCase(fieldMap.get("isDisplay")))
                        .map(fieldMap -> fieldMap.get("point"))
                        .filter(Objects::nonNull)
                        .toList();
                fields.addAll(accountFields);
            }

            // 处理 baseDataPoints
            if (points.getBaseDataPoints() != null && points.getBaseDataPoints().getFieldData() != null) {
                List<String> baseFields = points.getBaseDataPoints().getFieldData().stream()
                        .filter(fieldMap -> "TRUE".equalsIgnoreCase(fieldMap.get("isDisplay")))
                        .map(fieldMap -> fieldMap.get("point"))
                        .filter(Objects::nonNull)
                        .toList();
                fields.addAll(baseFields);
            }

            // 处理 interactionDataPoints
            if (points.getInteractionDataPoints() != null && points.getInteractionDataPoints().getFieldData() != null) {
                List<String> interactionFields = points.getInteractionDataPoints().getFieldData().stream()
                        .filter(fieldMap -> "TRUE".equalsIgnoreCase(fieldMap.get("isDisplay")))
                        .map(fieldMap -> fieldMap.get("point"))
                        .filter(Objects::nonNull)
                        .toList();
                fields.addAll(interactionFields);
            }

            // 处理 recommendDataPoints
            if (points.getRecommendDataPoints() != null && points.getRecommendDataPoints().getFieldData() != null) {
                List<String> recommendFields = points.getRecommendDataPoints().getFieldData().stream()
                        .filter(fieldMap -> "TRUE".equalsIgnoreCase(fieldMap.get("isDisplay")))
                        .map(fieldMap -> fieldMap.get("point"))
                        .filter(Objects::nonNull)
                        .toList();
                fields.addAll(recommendFields);
            }

            // 处理 platformDataPoints
            if (points.getPlatformDataPoints() != null && points.getPlatformDataPoints().getFieldData() != null) {
                List<String> platformFields = points.getPlatformDataPoints().getFieldData().stream()
                        .filter(fieldMap -> "TRUE".equalsIgnoreCase(fieldMap.get("isDisplay")))
                        .map(fieldMap -> fieldMap.get("point"))
                        .filter(Objects::nonNull)
                        .toList();
                fields.addAll(platformFields);
            }

            // 处理 workDataPoints
            if (points.getWorkDataPoints() != null && points.getWorkDataPoints().getFieldData() != null) {
                List<String> workFields = points.getWorkDataPoints().getFieldData().stream()
                        .filter(fieldMap -> "TRUE".equalsIgnoreCase(fieldMap.get("isDisplay")))
                        .map(fieldMap -> fieldMap.get("point"))
                        .filter(Objects::nonNull)
                        .toList();
                fields.addAll(workFields);
            }

            // 处理 associationDataPoints
            if (points.getAssociationDataPoints() != null && points.getAssociationDataPoints().getFieldData() != null) {
                List<String> workFields = points.getAssociationDataPoints().getFieldData().stream()
                        .filter(fieldMap -> "TRUE".equalsIgnoreCase(fieldMap.get("isDisplay")))
                        .map(fieldMap -> fieldMap.get("point"))
                        .filter(Objects::nonNull)
                        .toList();
                fields.addAll(workFields);
            }

            // 处理 publicSentimentDataPoints
            if (points.getPublicSentimentDataPoints() != null && points.getPublicSentimentDataPoints().getFieldData() != null) {
                List<String> workFields = points.getPublicSentimentDataPoints().getFieldData().stream()
                        .filter(fieldMap -> "TRUE".equalsIgnoreCase(fieldMap.get("isDisplay")))
                        .map(fieldMap -> fieldMap.get("point"))
                        .filter(Objects::nonNull)
                        .toList();
                fields.addAll(workFields);
            }
        }

        return fields;
    }


    /**
     * 获取用户设置为显示的字段列表
     *
     * @param points PointsVO对象，包含字段配置信息
     * @return Set<String> 包含所有设置为显示的字段名的集合
     */
    private LinkedHashSet<String> getDisDisplayFields(PointsVO points) {
        LinkedHashSet<String> fields = new LinkedHashSet<>();

        if (points != null) {
            // 处理 accountPoints
            if (points.getAccountPoints() != null && points.getAccountPoints().getFieldData() != null) {
                List<String> accountFields = points.getAccountPoints().getFieldData().stream()
                        .filter(fieldMap -> "FALSE".equalsIgnoreCase(fieldMap.get("isDisplay")))
                        .map(fieldMap -> fieldMap.get("point"))
                        .filter(Objects::nonNull)
                        .toList();
                fields.addAll(accountFields);
            }

            // 处理 baseDataPoints
            if (points.getBaseDataPoints() != null && points.getBaseDataPoints().getFieldData() != null) {
                List<String> baseFields = points.getBaseDataPoints().getFieldData().stream()
                        .filter(fieldMap -> "FALSE".equalsIgnoreCase(fieldMap.get("isDisplay")))
                        .map(fieldMap -> fieldMap.get("point"))
                        .filter(Objects::nonNull)
                        .toList();
                fields.addAll(baseFields);
            }

            // 处理 interactionDataPoints
            if (points.getInteractionDataPoints() != null && points.getInteractionDataPoints().getFieldData() != null) {
                List<String> interactionFields = points.getInteractionDataPoints().getFieldData().stream()
                        .filter(fieldMap -> "FALSE".equalsIgnoreCase(fieldMap.get("isDisplay")))
                        .map(fieldMap -> fieldMap.get("point"))
                        .filter(Objects::nonNull)
                        .toList();
                fields.addAll(interactionFields);
            }

            // 处理 recommendDataPoints
            if (points.getRecommendDataPoints() != null && points.getRecommendDataPoints().getFieldData() != null) {
                List<String> recommendFields = points.getRecommendDataPoints().getFieldData().stream()
                        .filter(fieldMap -> "FALSE".equalsIgnoreCase(fieldMap.get("isDisplay")))
                        .map(fieldMap -> fieldMap.get("point"))
                        .filter(Objects::nonNull)
                        .toList();
                fields.addAll(recommendFields);
            }

            // 处理 platformDataPoints
            if (points.getPlatformDataPoints() != null && points.getPlatformDataPoints().getFieldData() != null) {
                List<String> platformFields = points.getPlatformDataPoints().getFieldData().stream()
                        .filter(fieldMap -> "FALSE".equalsIgnoreCase(fieldMap.get("isDisplay")))
                        .map(fieldMap -> fieldMap.get("point"))
                        .filter(Objects::nonNull)
                        .toList();
                fields.addAll(platformFields);
            }

            // 处理 workDataPoints
            if (points.getWorkDataPoints() != null && points.getWorkDataPoints().getFieldData() != null) {
                List<String> workFields = points.getWorkDataPoints().getFieldData().stream()
                        .filter(fieldMap -> "FALSE".equalsIgnoreCase(fieldMap.get("isDisplay")))
                        .map(fieldMap -> fieldMap.get("point"))
                        .filter(Objects::nonNull)
                        .toList();
                fields.addAll(workFields);
            }

            // 处理 publicSentimentDataPoints
            if (points.getPublicSentimentDataPoints() != null && points.getPublicSentimentDataPoints().getFieldData() != null) {
                List<String> workFields = points.getPublicSentimentDataPoints().getFieldData().stream()
                        .filter(fieldMap -> "FALSE".equalsIgnoreCase(fieldMap.get("isDisplay")))
                        .map(fieldMap -> fieldMap.get("point"))
                        .filter(Objects::nonNull)
                        .toList();
                fields.addAll(workFields);
            }

            // 处理 associationDataPoints
            if (points.getAssociationDataPoints() != null && points.getAssociationDataPoints().getFieldData() != null) {
                List<String> workFields = points.getAssociationDataPoints().getFieldData().stream()
                        .filter(fieldMap -> "FALSE".equalsIgnoreCase(fieldMap.get("isDisplay")))
                        .map(fieldMap -> fieldMap.get("point"))
                        .filter(Objects::nonNull)
                        .toList();
                fields.addAll(workFields);
            }
        }

        return fields;
    }
    


    /**
     * 导出热帖数据
     *
     * @param response 响应
     * @param dto      查询参数
     */
    @Override
    public void exportHotPostData(HttpServletResponse response, AccountsHosPostExportDTO dto) {
        if (ObjectUtil.isEmpty(dto.getIds())) {
            String message = messageSource.getMessage("error.export.select.account", null,
                    "请先选择账号", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        Long userId = SecurityUtils.getUserId();
        if (ObjectUtil.isEmpty(userId)) {
            String message = messageSource.getMessage("error.login.required", null,
                    "请先登录", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        // 新数据源: social_post_metrics → 拉原始行, 组装成 DataCenterOverviewHotPostAll
        List<DataOverviewTrafficAnalysis> postRows = dataOverviewTrafficAnalysisRepository.selectPostMetrics(
                null, null, null, dto.getIds(), null, null, null);
        if (ObjectUtil.isEmpty(postRows)) {
            return;
        }
        List<DataCenterOverviewHotPostAll> dataCenterOverviewHotPostAlls = postRows.stream()
                .map(r -> {
                    DataCenterOverviewHotPostAll h = new DataCenterOverviewHotPostAll();
                    BeanUtil.copyProperties(r, h);
                    return h;
                }).collect(Collectors.toList());
        if (ObjectUtil.isEmpty(dataCenterOverviewHotPostAlls)) {
            return;
        }

        List<AccountsHotPostDataExport> accountsHotPostDataExports = BeanUtil.copyToList(dataCenterOverviewHotPostAlls, AccountsHotPostDataExport.class);

        // 获取用户选择的字段配置
        String key = "points:" + PointsEnum.HOTPOST + ":" + dto.getAppId() + ":" + userId;
        PointsVO points = (PointsVO) redisTemplate.opsForList().index(key, -1);

        // 获取用户设置的字段，保持与AccountsHotPostDataExport类字段定义顺序一致
        List<String> fields;
        if (ObjectUtil.isEmpty(points)) {
            // 导出全字段，按类定义顺序
            fields = Arrays.stream(AccountsHotPostDataExport.class.getDeclaredFields())
                    .map(Field::getName)
                    .toList();
        } else {
            // 获取用户设置的字段，但保持与类定义相同的顺序
            fields = getDisplayFieldsOrdered(points, AccountsHotPostDataExport.class);
        }

        // 调用支持国际化的新方法
        writeHotPostExcelToResponseWithI18n(response, accountsHotPostDataExports,
                String.valueOf(LocalDateTime.now()) + "hot_post_data",
                fields, points);
    }


    /**
     * 支持国际化导出的热帖Excel写入方法
     */
    private void writeHotPostExcelToResponseWithI18n(HttpServletResponse response,
                                                     List<AccountsHotPostDataExport> exportList,
                                                     String filename,
                                                     List<String> includeFields,
                                                     PointsVO points) { // 参数改为List<String>
        try {
            // 获取当前请求的语言环境
            Locale locale = LocaleContextHolder.getLocale();

            // 设置响应头
            response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
            response.setCharacterEncoding("utf-8");

            String fileName = URLEncoder.encode(filename + "_" + System.currentTimeMillis() + ".csv", "UTF-8").replaceAll("\\+", "%20");
            response.setHeader("Content-disposition", "attachment;filename*=utf-8''" + fileName);

            // 获取国际化标题
            String sheetName = messageSource.getMessage("excel.sheet.hot.post.data", null, "Hot Post Data Export", locale);

            // 获取国际化头部
            List<List<String>> localizedHead = getLocalizedHotPostHead(AccountsHotPostDataExport.class, locale, messageSource);

            LinkedHashSet<String> disDisplayFields = getDisDisplayFields(points);

            // 使用EasyExcel写出Excel文件
            if (includeFields != null && !includeFields.isEmpty()) {
                // 如果需要特定字段，则过滤列
                EasyExcel.write(response.getOutputStream())
                        .excludeColumnFiledNames(new ArrayList<>(disDisplayFields))
                        .head(getFilteredLocalizedHotPostHead(localizedHead, includeFields))
                        .registerWriteHandler(new LongestMatchColumnWidthStyleStrategy())
                        .sheet(sheetName)
                        .doWrite(filterHotPostByFields(exportList, includeFields));
            } else {
                EasyExcel.write(response.getOutputStream())
                        .head(localizedHead)
                        .registerWriteHandler(new LongestMatchColumnWidthStyleStrategy())
                        .sheet(sheetName)
                        .doWrite(exportList);
            }
        } catch (IOException e) {
            log.error("导出热帖数据失败", e);
            String message = messageSource.getMessage("error.export.failed", null,
                    "导出失败，请联系管理员", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
    }

    /**
     * 获取国际化头部 - 用于热帖数据导出
     */
    private List<List<String>> getLocalizedHotPostHead(Class<?> headClass, Locale locale, MessageSource messageSource) {
        List<List<String>> headList = new ArrayList<>();

        // 定义字段与国际化键的映射关系
        Map<String, String> fieldKeyMap = new HashMap<>();
        fieldKeyMap.put("deviceIp", "excel.header.hotpost.device.ip");
        fieldKeyMap.put("nickName", "excel.header.hotpost.nick.name");
        fieldKeyMap.put("publishTime", "excel.header.hotpost.publish.time");
        fieldKeyMap.put("title", "excel.header.hotpost.title");
        fieldKeyMap.put("workTag", "excel.header.hotpost.work.tag");
        fieldKeyMap.put("workUrl", "excel.header.hotpost.work.url");
        fieldKeyMap.put("workType", "excel.header.hotpost.work.type");
        fieldKeyMap.put("updateTime", "excel.header.hotpost.update.time");
        fieldKeyMap.put("exposures", "excel.header.hotpost.exposures");
        fieldKeyMap.put("views", "excel.header.hotpost.views");
        fieldKeyMap.put("likes", "excel.header.hotpost.likes");
        fieldKeyMap.put("comments", "excel.header.hotpost.comments");
        fieldKeyMap.put("collects", "excel.header.hotpost.collects");
        fieldKeyMap.put("shares", "excel.header.hotpost.shares");
        fieldKeyMap.put("fansIncrements", "excel.header.hotpost.fans.increments");
        fieldKeyMap.put("interactions", "excel.header.hotpost.interactions");
        fieldKeyMap.put("interactionRate", "excel.header.hotpost.interaction.rate");
        fieldKeyMap.put("clickRate", "excel.header.hotpost.click.rate");
        fieldKeyMap.put("avgWatchDuration", "excel.header.hotpost.avg.watch.duration");
        fieldKeyMap.put("completeRate", "excel.header.hotpost.complete.rate");
        fieldKeyMap.put("sourceHomepage", "excel.header.hotpost.source.homepage");
        fieldKeyMap.put("weightScore", "excel.header.hotpost.weight.score");

        // 获取所有字段并按顺序处理
        Field[] fields = headClass.getDeclaredFields();
        for (Field field : fields) {
            field.setAccessible(true);
            String fieldName = field.getName();

            if (fieldKeyMap.containsKey(fieldName)) {
                String key = fieldKeyMap.get(fieldName);
                String localizedHeader = messageSource.getMessage(key, null, fieldName, locale);
                headList.add(Collections.singletonList(localizedHeader));
            }
        }

        return headList;
    }

    /**
     * 根据字段列表过滤热帖头部
     */
    private List<List<String>> getFilteredLocalizedHotPostHead(List<List<String>> originalHead, List<String> includeFields) {
        // 获取字段名称列表
        Field[] fields = AccountsHotPostDataExport.class.getDeclaredFields();
        Map<String, Integer> fieldIndexMap = new HashMap<>();
        for (int i = 0; i < fields.length; i++) {
            fieldIndexMap.put(fields[i].getName(), i);
        }

        // 创建过滤后的头部
        List<List<String>> filteredHead = new ArrayList<>();
        for (String fieldName : includeFields) {
            if (fieldIndexMap.containsKey(fieldName) && fieldIndexMap.get(fieldName) < originalHead.size()) {
                filteredHead.add(originalHead.get(fieldIndexMap.get(fieldName)));
            }
        }

        return filteredHead;
    }

    /**
     * 根据字段列表过滤热帖数据
     */
    private List<AccountsHotPostDataExport> filterHotPostByFields(List<AccountsHotPostDataExport> originalList, List<String> includeFields) {
        // 由于EasyExcel会根据表头自动过滤字段，这里不需要特殊处理数据
        // 但如果你需要完全过滤数据属性，可以创建一个新的类或使用反射
        return originalList;
    }


    /**
     * 导出其他数据
     *
     * @param response 响应
     * @param dto      查询参数
     */
    /**
     * 导出其他数据
     *
     * @param response 响应
     * @param dto      查询参数
     */
    @Override
    public void exportOtherData(HttpServletResponse response, AccountsHosPostExportDTO dto) {
        if (ObjectUtil.isEmpty(dto.getIds())) {
            String message = messageSource.getMessage("error.export.select.account", null,
                    "请先选择账号", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        Long userId = SecurityUtils.getUserId();
        if (ObjectUtil.isEmpty(userId)) {
            String message = messageSource.getMessage("error.login.required", null,
                    "请先登录", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        // 新数据源: social_post_metrics → 拉原始行, 组装成 DataCenterOverviewHotPostAll
        List<DataOverviewTrafficAnalysis> postRows = dataOverviewTrafficAnalysisRepository.selectPostMetrics(
                null, null, null, dto.getIds(), null, null, null);
        if (ObjectUtil.isEmpty(postRows)) {
            return;
        }
        List<DataCenterOverviewHotPostAll> dataCenterOverviewHotPostAlls = postRows.stream()
                .map(r -> {
                    DataCenterOverviewHotPostAll h = new DataCenterOverviewHotPostAll();
                    BeanUtil.copyProperties(r, h);
                    return h;
                }).collect(Collectors.toList());
        if (ObjectUtil.isEmpty(dataCenterOverviewHotPostAlls)) {
            return;
        }

        List<AccountsOtherDataExport> accountsOtherDataExports = BeanUtil.copyToList(dataCenterOverviewHotPostAlls, AccountsOtherDataExport.class);

        // 获取用户选择的字段配置
        String key = "points:" + PointsEnum.OTHER + ":" + dto.getAppId() + ":" + userId;
        PointsVO points = (PointsVO) redisTemplate.opsForList().index(key, -1);

        // 获取用户设置的字段，保持与AccountsOtherDataExport类字段定义顺序一致
        List<String> fields;
        if (ObjectUtil.isEmpty(points)) {
            // 导出全字段，按类定义顺序
            fields = Arrays.stream(AccountsOtherDataExport.class.getDeclaredFields())
                    .map(Field::getName)
                    .toList();
        } else {
            // 获取用户设置的字段，但保持与类定义相同的顺序
            fields = getDisplayFieldsOrdered(points, AccountsOtherDataExport.class);
        }

        // 修改这里：使用类似writeHotPostExcelToResponseWithI18n的方法来保持字段顺序
        writeOtherExcelToResponseWithI18n(response, accountsOtherDataExports,
                String.valueOf(LocalDateTime.now()) + "other_post_data",
                fields,
                points);
    }



    /**
     * 支持国际化导出的其他数据Excel写入方法
     */
    private void writeOtherExcelToResponseWithI18n(HttpServletResponse response,
                                                   List<AccountsOtherDataExport> exportList,
                                                   String filename,
                                                   List<String> includeFields,
                                                   PointsVO  points) { // 参数改为List<String>
        try {
            // 获取当前请求的语言环境
            Locale locale = LocaleContextHolder.getLocale();

            // 设置响应头
            response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
            response.setCharacterEncoding("utf-8");

            String fileName = URLEncoder.encode(filename + "_" + System.currentTimeMillis() + ".csv", "UTF-8").replaceAll("\\+", "%20");
            response.setHeader("Content-disposition", "attachment;filename*=utf-8''" + fileName);

            // 获取国际化标题
            String sheetName = messageSource.getMessage("excel.sheet.other.data", null, "Other Data Export", locale);

            // 获取国际化头部
            List<List<String>> localizedHead = getLocalizedOtherHead(AccountsOtherDataExport.class, locale, messageSource);

            LinkedHashSet<String> disDisplayFields = getDisDisplayFields(points);

            // 使用EasyExcel写出Excel文件
            if (includeFields != null && !includeFields.isEmpty()) {
                // 如果需要特定字段，则过滤列
                EasyExcel.write(response.getOutputStream())
                        .excludeColumnFiledNames(new ArrayList<>(disDisplayFields))
                        .head(getFilteredLocalizedOtherHead(localizedHead, includeFields))
                        .registerWriteHandler(new LongestMatchColumnWidthStyleStrategy())
                        .sheet(sheetName)
                        .doWrite(otherFilterByFields(exportList, includeFields));
            } else {
                EasyExcel.write(response.getOutputStream())
                        .head(localizedHead)
                        .registerWriteHandler(new LongestMatchColumnWidthStyleStrategy())
                        .sheet(sheetName)
                        .doWrite(exportList);
            }
        } catch (IOException e) {
            log.error("导出其他数据失败", e);
            String message = messageSource.getMessage("error.export.failed", null,
                    "导出失败，请联系管理员", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
    }


    // 过滤表头时保持原始顺序
    private List<List<String>> getFilteredLocalizedOtherHead(List<List<String>> originalHead, List<String> includeFields) {
        // 先建立 字段名 -> 表头 的映射
        Map<String, String> fieldHeaderMap = getFieldHeaderMap(AccountsOtherDataExport.class);

        List<List<String>> filteredHead = new ArrayList<>();
        // 按 includeFields 的顺序来过滤，确保输出顺序与用户选择一致
        for (String fieldName : includeFields) {
            String header = fieldHeaderMap.get(fieldName);
            if (header != null) {
                filteredHead.add(Collections.singletonList(header));
            }
        }
        return filteredHead;
    }

    // 建立字段名和 @ExcelProperty 表头的映射
    private Map<String, String> getFieldHeaderMap(Class<?> clazz) {
        Map<String, String> map = new LinkedHashMap<>();
        for (Field field : clazz.getDeclaredFields()) {
            field.setAccessible(true);
            ExcelProperty excelProperty = field.getAnnotation(ExcelProperty.class);
            if (excelProperty != null) {
                String fieldName = field.getName();
                // 根据字段名生成对应的国际化key
                String key = getInternationalizationKey(fieldName);
                String localizedHeader = messageSource.getMessage(key, null, excelProperty.value()[0], LocaleContextHolder.getLocale());
                map.put(field.getName(), localizedHeader);
            }
        }
        return map;
    }

    private String getInternationalizationKey(String fieldName) {
        // 特殊字段映射处理
        switch (fieldName) {
            case "deviceIp":
                return "excel.header.other.device.number";
            case "remark":
                return "excel.header.other.remark";
            case "publishTime":
                return "excel.header.other.publish.time";
            case "title":
                return "excel.header.other.work.title";
            case "workTag":
                return "excel.header.other.work.tag";
            case "workUrl":
                return "excel.header.other.work.url";
            case "workType":
                return "excel.header.other.type";
            case "updateTime":
                return "excel.header.other.update.time";
            case "exposures":
                return "excel.header.other.exposures";
            case "views":
                return "excel.header.other.views";
            case "likes":
                return "excel.header.other.likes";
            case "comments":
                return "excel.header.other.comments";
            case "collects":
                return "excel.header.other.collects";
            case "shares":
                return "excel.header.other.shares";
            case "fansIncrements":
                return "excel.header.other.fans.increments";
            case "interactions":
                return "excel.header.other.interactions";
            case "interactionRate":
                return "excel.header.other.interaction.rate";
            case "clickRate":
                return "excel.header.other.click.rate";
            case "avgWatchDuration":
                return "excel.header.other.avg.watch.duration";
            case "completeRate":
                return "excel.header.other.complete.rate";
            case "sourceHomepage":
                return "excel.header.other.source.homepage";
            case "weightScore":
                return "excel.header.other.weight.score";
            default:
                return "excel.header.other." + fieldName;
        }
    }



    /**
     * 获取其他数据导出的国际化头部
     */
    private List<List<String>> getLocalizedOtherHead(Class<?> headClass, Locale locale, MessageSource messageSource) {
        List<List<String>> headList = new ArrayList<>();

        // 按类中字段定义的顺序获取所有字段
        Field[] fields = headClass.getDeclaredFields();
        for (Field field : fields) {
            field.setAccessible(true);
            ExcelProperty excelProperty = field.getAnnotation(ExcelProperty.class);
            if (excelProperty != null) {
                String fieldName = field.getName();
                // 使用专门的映射方法获取国际化key
                String key = getInternationalizationKey(fieldName);
                String localizedHeader = messageSource.getMessage(key, null, excelProperty.value()[0], locale);
                headList.add(Collections.singletonList(localizedHeader));
            }
        }

        return headList;
    }

    /**
     * 锁定数据
     *
     * @param dto 查询参数
     */
    @Override
    public void lockData(AccountsDataLockOrUnlockDTO dto) {
        Long userId = SecurityUtils.getUserId();
        if (ObjectUtil.isEmpty(userId)) {
            String message = messageSource.getMessage("error.login.required", null,
                    "请先登录", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        // 构建Redis键
        String key = buildLockDataKey(dto, userId);

        // 获取并解析现有的锁定数据
        List<String> allLockIds = getExistingLockIds(key);

        // 合并新的锁定ID（去重）
        allLockIds.addAll(dto.getIds());
        List<String> uniqueLockIds = allLockIds.stream()
                .distinct()
                .collect(Collectors.toList());

        // 更新Redis中的锁定数据
        updateLockData(key, uniqueLockIds);
    }

    /**
     * 构建锁定数据的Redis键
     */
    private String buildLockDataKey(AccountsDataLockOrUnlockDTO dto, Long userId) {
        if (PointsEnum.OTHER.equals(dto.getCustom())) {
            return "lock_data:" + dto.getCustom() + ":" + dto.getAccountId() + ":" + userId;
        } else {
            return "lock_data:" + dto.getCustom() + ":" + userId;
        }
    }

    /**
     * 获取现有的锁定数据
     */
    private List<String> getExistingLockIds(String key) {
        List<Object> existingLockData = redisTemplate.opsForList().range(key, 0, -1);
        List<String> allLockIds = new ArrayList<>();

        if (CollUtil.isEmpty(existingLockData)) {
            return allLockIds;
        }

        for (Object item : existingLockData) {
            try {
                List<String> ids = parseLockDataItem(item);
                allLockIds.addAll(ids);
            } catch (Exception e) {
                log.warn("解析现有锁数据失败: {}", item);
            }
        }

        // 删除所有现有锁定数据
        redisTemplate.delete(key);
        return allLockIds;
    }

    /**
     * 解析单个锁定数据项
     */
    private List<String> parseLockDataItem(Object item) {
        if (item instanceof List<?>) {
            return ((List<?>) item).stream()
                    .map(Object::toString)
                    .collect(Collectors.toList());
        } else if (item instanceof String) {
            return JSONObject.parseArray((String) item, String.class);
        } else {
            String str = item.toString();
            return JSONObject.parseArray(str, String.class);
        }
    }

    /**
     * 更新Redis中的锁定数据
     */
    private void updateLockData(String key, List<String> lockIds) {
        if (CollUtil.isNotEmpty(lockIds)) {
            redisTemplate.opsForList().leftPush(key, lockIds);
        }
    }


    /**
     * 解锁数据
     *
     * @param dto 查询参数
     */
    @Override
    public void unlockData(AccountsDataLockOrUnlockDTO dto) {
        Long userId = SecurityUtils.getUserId();
        if (ObjectUtil.isEmpty(userId)) {
            throw new BusinessException("请先登录");
        }
        if (PointsEnum.OTHER.equals(dto.getCustom())) {
            String key = "lock_data:" + dto.getCustom() + ":" + dto.getAccountId() + ":" + userId;
            List<Object> range = redisTemplate.opsForList().range(key, 0, -1);
            if (CollUtil.isEmpty(range)) {
                return;
            }
            deleteLock(dto, range, key);
        } else {
            String key = "lock_data:" + dto.getCustom() + ":" + userId;
            List<Object> range = redisTemplate.opsForList().range(key, 0, -1);
            if (CollUtil.isEmpty(range)) {
                return;
            }
            deleteLock(dto, range, key);
        }

    }

    private void deleteLock(AccountsDataLockOrUnlockDTO dto, List<Object> range, String key) {
        // 遍历所有元素，找到包含待解锁ID的列表并更新
        for (int i = 0; i < range.size(); i++) {
            Object o = range.get(i);
            try {
                List<String> ids = new ArrayList<>();

                // 处理不同类型的对象
                if (o instanceof String) {
                    // 尝试解析JSON数组
                    ids = JSONObject.parseArray((String) o, String.class);
                } else if (o instanceof List<?>) {
                    // 如果已经是List类型，进行类型转换
                    ids = ((List<?>) o).stream()
                            .map(Object::toString)
                            .collect(Collectors.toList());
                } else {
                    // 其他情况转为字符串处理
                    String str = o.toString();
                    try {
                        ids = JSONObject.parseArray(str, String.class);
                    } catch (Exception ex) {
                        // 如果不是JSON数组，当作单个ID处理
                        ids = Collections.singletonList(str);
                    }
                }

                // 检查是否有需要解锁的ID
                List<String> originalIds = new ArrayList<>(ids);
                ids.removeAll(dto.getIds());

                // 如果列表中有元素被移除
                if (ids.size() != originalIds.size()) {
                    // 如果还有剩余元素，更新列表项
                    if (!ids.isEmpty()) {
                        redisTemplate.opsForList().set(key, i, ids);
                    } else {
                        // 如果列表为空，直接删除该项
                        // 需要重新获取当前索引的值，因为前面的操作可能已经改变了列表结构
                        List<Object> currentRange = redisTemplate.opsForList().range(key, 0, -1);
                        if (i < currentRange.size()) {
                            // 找到对应的对象并删除
                            redisTemplate.opsForList().remove(key, 1, currentRange.get(i));
                        }
                    }
                    return; // 处理成功后退出
                }
            } catch (Exception e) {
                log.warn("解析锁数据失败: {}", o);
                String message = messageSource.getMessage("error.unlock.failed", null,
                        "解锁失败", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }
        }
    }


    /**
     * 添加备注
     *
     * @param dto 添加参数
     */
    @Override
    public void addRemark(AddRemarkDTO dto) {

        if (PointsEnum.ACCOUNT.equals(dto.getCustom())) {
            Account account = accountRepository.getById(dto.getAccountId());
            if (ObjectUtil.isEmpty(account)) {
                String message = messageSource.getMessage("error.account.exists", null,
                        "账号不存在", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }
            BeanUtil.copyProperties(dto, account);
            account.setId(Long.valueOf(dto.getAccountId()));
            if (ObjectUtil.isEmpty(dto.getRemark())){
                account.setStatisticsRemark("");
            }else {
                account.setStatisticsRemark(dto.getRemark());
            }
            accountRepository.updateById(account);
        } else {
            DataOverviewTrafficAnalysis dataOverviewTrafficAnalysis = dataOverviewTrafficAnalysisRepository.getById(dto.getAccountId());
            if (ObjectUtil.isEmpty(dataOverviewTrafficAnalysis)) {
                String message = messageSource.getMessage("error.hot.post.data.exists", null,
                        "热帖数据不存在", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }
            if (ObjectUtil.isEmpty(dto.getRemark())){
                dataOverviewTrafficAnalysis.setPostRemark("");
            }else {
                dataOverviewTrafficAnalysis.setPostRemark(dto.getRemark());
            }
            dataOverviewTrafficAnalysisRepository.getService().updateById(dataOverviewTrafficAnalysis);
        }

    }




    /**
     * 查询酷安数据
     *
     * @param dto 查询参数
     * @return 结果
     */
    @Override
    public Page<CoolApkDataVO> findCoolApkDataPage(CoolApkDataDTO dto) {
        Long userId = SecurityUtils.getUserId();
        if (ObjectUtil.isEmpty(userId)) {
            String message = messageSource.getMessage("error.login.required", null,
                    "请先登录", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        String key = "points:" + PointsEnum.HOTLIST + ":" + dto.getAppId() + ":" + userId;
        Object obj = redisTemplate.opsForList().index(key, -1);

        PointsVO points = null;
        if (obj != null) {
            if (obj instanceof PointsVO) {
                points = (PointsVO) obj;
            } else {
                String jsonStr = JSON.toJSONString(obj);
                points = JSON.parseObject(jsonStr, PointsVO.class);
            }
        }

        String lockKey = "lock_data:" + PointsEnum.HOTLIST + ":" + SecurityUtils.getUserId();
        List<String> lockIds = getLockIdsFromRedis(lockKey);

        List<CoolApkHotData> allValidLockedData = new ArrayList<>();
        if (!lockIds.isEmpty()) {
            LambdaQueryWrapper<CoolApkHotData> lockedQueryWrapper = new LambdaQueryWrapper<>();
            lockedQueryWrapper.in(CoolApkHotData::getId, lockIds);
            if (dto.getDeleteIds() != null && !dto.getDeleteIds().isEmpty()) {
                lockedQueryWrapper.notIn(CoolApkHotData::getId, dto.getDeleteIds());
            }

            // 为锁定数据添加排序条件
            addSortConditions(lockedQueryWrapper, dto.getSortFields(), false);

            allValidLockedData = coolApkHotDataRepository.getService().list(lockedQueryWrapper);
        }
        int totalLockedCount = allValidLockedData.size();
        long pageSize = dto.getSize();

        // 使用 calculatePageAfterDelete 方法重新计算页码
        long userRequestCurrent = calculatePageAfterDelete(
                dto.getCurrent(),
                dto.getSize(),
                getTotalCount(dto), // 获取总数据量
                dto.getDeleteIds()
        );

        // 计算锁定数据占用的总页码（保留原有逻辑）
        long lockedOccupyPages = (totalLockedCount + pageSize - 1) / pageSize;

        List<CoolApkHotData> currentPageLockedData = new ArrayList<>();
        if (totalLockedCount > 0 && userRequestCurrent <= lockedOccupyPages) {
            long startIdx = (userRequestCurrent - 1) * pageSize;
            long endIdx = userRequestCurrent * pageSize;
            for (int i = 0; i < totalLockedCount; i++) {
                if (i >= startIdx && i < endIdx) {
                    currentPageLockedData.add(allValidLockedData.get(i));
                }
                if (i >= endIdx) {
                    break;
                }
            }
        }
        int currentPageLockedCount = currentPageLockedData.size();
        long neededNonLockedData = pageSize - currentPageLockedCount;

        long totalDataBeforeCurrentPage = (userRequestCurrent - 1) * pageSize;
        long nonLockedDataBeforeCurrentPage = Math.max(0, totalDataBeforeCurrentPage - totalLockedCount);

        // 查询非锁定数据
        LambdaQueryWrapper<CoolApkHotData> nonLockedQueryWrapper = new LambdaQueryWrapper<>();
        if (ObjectUtil.isNotEmpty(dto.getCollectionTime())) {
            LocalDate date = dto.getCollectionTime();
            LocalDateTime startOfDay = date.atStartOfDay();
            LocalDateTime endOfDay = date.atTime(23, 59, 59);
            nonLockedQueryWrapper.between(CoolApkHotData::getUpdateTime, startOfDay, endOfDay);
        }
        nonLockedQueryWrapper
                .like(ObjectUtil.isNotEmpty(dto.getAuthor()), CoolApkHotData::getAuthor, dto.getAuthor())
                .like(ObjectUtil.isNotEmpty(dto.getContent()), CoolApkHotData::getContent, dto.getContent())
                .le(ObjectUtil.isNotEmpty(dto.getHotRank()), CoolApkHotData::getHotRank, dto.getHotRank());

        if (!lockIds.isEmpty()) {
            nonLockedQueryWrapper.notIn(CoolApkHotData::getId, lockIds);
        }
        if (dto.getDeleteIds() != null && !dto.getDeleteIds().isEmpty()) {
            nonLockedQueryWrapper.notIn(CoolApkHotData::getId, dto.getDeleteIds());
        }

        // 为非锁定数据添加相同的排序逻辑
        addSortConditions(nonLockedQueryWrapper, dto.getSortFields(), false);

        // ========== 核心修正3：先查询所有有效非锁定数据，再精准截取，避免分页页码错误导致丢失 ==========
        // 替代原有分页查询：先查全量有效非锁定数据，再按偏移截取，彻底解决漏查问题
        List<CoolApkHotData> allNonLockedData = coolApkHotDataRepository.getService().list(nonLockedQueryWrapper);
        long nonLockedTotal = allNonLockedData.size();

        // 精准截取当前页需要的非锁定数据（基于起始偏移和需要的数量）
        List<CoolApkHotData> currentPageNonLockedData = new ArrayList<>();
        if (neededNonLockedData > 0 && !allNonLockedData.isEmpty()) {
            // 截取起始索引：nonLockedDataBeforeCurrentPage
            // 截取结束索引：起始索引 + 需要的非锁定数据量（不超过全量非锁定数据长度）
            long startIdx = nonLockedDataBeforeCurrentPage;
            long endIdx = Math.min(startIdx + neededNonLockedData, allNonLockedData.size());
            // 循环截取，避免索引越界
            for (long i = startIdx; i < endIdx; i++) {
                currentPageNonLockedData.add(allNonLockedData.get((int) i));
            }
        }

        // 转换为VO对象
        List<CoolApkDataVO> result = new ArrayList<>();

        // 添加当前页锁定数据（保留原有逻辑，排序无误）
        for (CoolApkHotData lockedItem : currentPageLockedData) {
            CoolApkDataVO.CoolApkDataVOBuilder builder = CoolApkDataVO.builder();
            builder.locked(true);

            if (ObjectUtil.isEmpty(points)) {
                builder
                        .id(String.valueOf(lockedItem.getId()))
                        .updateTime(lockedItem.getUpdateTime())
                        .hotRank(lockedItem.getHotRank())
                        .author(lockedItem.getAuthor())
                        .content(lockedItem.getContent());
            } else {
                // 根据配置的字段筛选数据
                assert points != null;
                setCoolApkFieldData(builder, points.getAccountPoints(), lockedItem, HotPostPointsDataEnum.ACCOUNTDATA);
                setCoolApkFieldData(builder, points.getBaseDataPoints(), lockedItem, HotPostPointsDataEnum.BASEDATA);

                // 必需字段
                builder.id(String.valueOf(lockedItem.getId()));
            }

            result.add(builder.build());
        }

        // ========== 核心修正4：填充非锁定数据（使用精准截取的数据，避免丢失） ==========
        int remainingSlots = (int) (pageSize - result.size());
        if (remainingSlots > 0 && !currentPageNonLockedData.isEmpty()) {
            // 直接使用截取后的非锁定数据，无需额外过滤，确保不丢失
            List<CoolApkHotData> nonLockedDataToAdd = new ArrayList<>();
            for (CoolApkHotData item : currentPageNonLockedData) {
                nonLockedDataToAdd.add(item);
                if (nonLockedDataToAdd.size() >= remainingSlots) {
                    break;
                }
            }

            for (CoolApkHotData item : nonLockedDataToAdd) {
                CoolApkDataVO.CoolApkDataVOBuilder builder = CoolApkDataVO.builder();

                // 设置锁定状态
                builder.locked(false);

                // 如果没有配置字段，则返回所有字段
                if (ObjectUtil.isEmpty(points)) {
                    builder
                            .id(String.valueOf(item.getId()))
                            .updateTime(item.getUpdateTime())
                            .hotRank(item.getHotRank())
                            .author(item.getAuthor())
                            .content(item.getContent());
                } else {
                    // 根据配置的字段筛选数据
                    assert points != null;
                    setCoolApkFieldData(builder, points.getAccountPoints(), item, HotPostPointsDataEnum.ACCOUNTDATA);
                    setCoolApkFieldData(builder, points.getBaseDataPoints(), item, HotPostPointsDataEnum.BASEDATA);

                    // 必需字段
                    builder.id(String.valueOf(item.getId()));
                }

                result.add(builder.build());
            }
        }

        long actualTotal = totalLockedCount + nonLockedTotal;
        long totalPages = (actualTotal + pageSize - 1) / pageSize;
        Page<CoolApkDataVO> resultPage = new Page<>();
        resultPage.setCurrent(userRequestCurrent);
        resultPage.setSize(dto.getSize());
        resultPage.setTotal(actualTotal);
        resultPage.setPages(totalPages);
        resultPage.setRecords(result);

        return resultPage;
    }

    /**
     * 为查询包装器添加排序条件
     *
     * @param queryWrapper 查询包装器
     * @param sortFields 排序字段配置
     * @param isDefault 是否使用默认排序
     */
    private void addSortConditions(LambdaQueryWrapper<CoolApkHotData> queryWrapper,
                                   Map<String, String> sortFields,
                                   boolean isDefault) {
        if (!isDefault && CollUtil.isNotEmpty(sortFields)) {
            for (Map.Entry<String, String> entry : sortFields.entrySet()) {
                String field = entry.getKey();
                String direction = entry.getValue().toLowerCase();

                switch (field) {
                    case "hotRank":
                        if ("asc".equals(direction)) {
                            queryWrapper.orderByAsc(CoolApkHotData::getHotRank);
                        } else {
                            queryWrapper.orderByDesc(CoolApkHotData::getHotRank);
                        }
                        break;
                    case "updateTime":
                        if ("asc".equals(direction)) {
                            queryWrapper.orderByAsc(CoolApkHotData::getUpdateTime);
                        } else {
                            queryWrapper.orderByDesc(CoolApkHotData::getUpdateTime);
                        }
                        break;
                }
            }
        } else {
            // 默认排序：日期倒序，然后热度排名正序
            queryWrapper.last("ORDER BY DATE(collection_time) DESC, hot_rank ASC");
        }
    }


    /**
     * 获取总数据量
     */
    private long getTotalCount(CoolApkDataDTO dto) {
        LambdaQueryWrapper<CoolApkHotData> queryWrapper = new LambdaQueryWrapper<>();
        if (ObjectUtil.isNotEmpty(dto.getCollectionTime())) {
            LocalDate date = dto.getCollectionTime();
            LocalDateTime startOfDay = date.atStartOfDay();
            LocalDateTime endOfDay = date.atTime(23, 59, 59);
            queryWrapper.between(CoolApkHotData::getUpdateTime, startOfDay, endOfDay);
        }
        queryWrapper
                .like(ObjectUtil.isNotEmpty(dto.getAuthor()), CoolApkHotData::getAuthor, dto.getAuthor())
                .like(ObjectUtil.isNotEmpty(dto.getContent()), CoolApkHotData::getContent, dto.getContent())
                .le(ObjectUtil.isNotEmpty(dto.getHotRank()), CoolApkHotData::getHotRank, dto.getHotRank());

        return coolApkHotDataRepository.getService().count(queryWrapper);
    }


    /**
     * 重新计算删除数据后的页码
     *
     * @param current   当前页码
     * @param size      每页大小
     * @param total     删除前总数据量
     * @param deleteIds 要删除的ID列表
     * @return 重新计算后的页码
     */
    private long calculatePageAfterDelete(long current, long size, long total, List<String> deleteIds) {
        if (deleteIds == null || deleteIds.isEmpty()) {
            return current; // 没有删除任何数据，返回当前页
        }

        // 计算删除后的总数据量
        long newTotal = total - deleteIds.size();
        if (newTotal <= 0) {
            return 1; // 删除后无数据，返回第一页
        }

        // 计算新的总页数
        long newTotalPages = (newTotal + size - 1) / size;

        // 如果当前页超过新的总页数，返回最后一页
        if (current > newTotalPages) {
            return Math.max(1, newTotalPages);
        }

        // 计算当前页起始位置在原数据中的索引范围
        long startIndex = (current - 1) * size;
        long endIndex = Math.min(startIndex + size, total);

        // 统计当前页范围内被删除的数据数量
        int deletedInCurrentRange = 0;
        if (deleteIds != null) {
            for (String deleteId : deleteIds) {
                try {
                    long deleteIdLong = Long.parseLong(deleteId);
                    if (deleteIdLong >= startIndex + 1 && deleteIdLong <= endIndex) {
                        deletedInCurrentRange++;
                    }
                } catch (NumberFormatException e) {
                    // ID格式不正确，跳过
                    continue;
                }
            }
        }

        // 如果当前页的数据被完全删除，需要向前查找有效数据
        if (deletedInCurrentRange >= size) {
            // 查找最近的有效页码
            long effectivePage = current;
            long checkPage = current - 1;
            while (checkPage >= 1) {
                long checkStartIndex = (checkPage - 1) * size;
                long checkEndIndex = Math.min(checkStartIndex + size, total);
                int deletedInCheckRange = 0;

                if (deleteIds != null) {
                    for (String deleteId : deleteIds) {
                        try {
                            long deleteIdLong = Long.parseLong(deleteId);
                            if (deleteIdLong >= checkStartIndex + 1 && deleteIdLong <= checkEndIndex) {
                                deletedInCheckRange++;
                            }
                        } catch (NumberFormatException e) {
                            continue;
                        }
                    }
                }

                if (deletedInCheckRange < size) {
                    effectivePage = checkPage;
                    break;
                }
                checkPage--;
            }
            return Math.max(1, effectivePage);
        }

        return Math.max(1, current);
    }


    /**
     * 根据字段配置设置酷安数据
     *
     * @param builder        VO构建器
     * @param baseDataVO     字段配置
     * @param coolApkHotData 数据源
     * @param fieldType      字段类型
     */
    private void setCoolApkFieldData(CoolApkDataVO.CoolApkDataVOBuilder builder, BaseDataVO baseDataVO,
                                     CoolApkHotData coolApkHotData, HotPostPointsDataEnum fieldType) {
        if (ObjectUtil.isEmpty(baseDataVO) || ObjectUtil.isEmpty(baseDataVO.getFieldData())) {
            return;
        }

        // 遍历配置的字段
        for (Map<String, String> fieldMap : baseDataVO.getFieldData()) {
            String point = fieldMap.get("point");
            if (ObjectUtil.isEmpty(point)) {
                continue;
            }

            // 根据字段类型和point值设置对应的数据
            switch (fieldType) {
                case ACCOUNTDATA:
                    setCoolApkAccountPointData(builder, point, coolApkHotData);
                    break;
                case BASEDATA:
                    setCoolApkBasePointData(builder, point, coolApkHotData);
                    break;
            }
        }
    }

    /**
     * 设置酷安账号信息字段数据
     */
    private void setCoolApkAccountPointData(CoolApkDataVO.CoolApkDataVOBuilder builder, String point,
                                            CoolApkHotData coolApkHotData) {
        switch (point) {
            case "author":
                builder.author(coolApkHotData.getAuthor());
                break;
            case "updateTime":
                builder.updateTime(coolApkHotData.getUpdateTime());
                break;
            case "hotRank":
                builder.hotRank(coolApkHotData.getHotRank());
        }
    }

    /**
     * 设置酷安基础数据字段数据
     */
    private void setCoolApkBasePointData(CoolApkDataVO.CoolApkDataVOBuilder builder, String point,
                                         CoolApkHotData coolApkHotData) {
        switch (point) {
            case "content":
                builder.content(coolApkHotData.getContent());
                break;
        }
    }

    @Override
    public String getAnalysisMsgById(String analysisId) {
        InternetPublicOpinionAnalysis byId = analysisDataRepository.getById(analysisId);
        if (null != byId) {
            return byId.getMessage();
        }
        return "";
    }

    @Override
    public List<AccountGroupVO> listAccountGroupById(String accountId) {
        return analysisDataRepository.getAccountGroupsByAccId(accountId);
    }

    @Override
    public void exportAnalysisData(HttpServletResponse response, AnalysisDataExportDTO dto) throws IOException {
        if (CollUtil.isEmpty(dto.getAnalysisIds())) {
            throw new BusinessException(messageSource.getMessage("error.export.select.data", null,
                    "请先选择数据", LocaleContextHolder.getLocale()));
        }
        response.setCharacterEncoding("UTF-8");
        response.setContentType("application/zip");
        String zipFileName = "multi_download_" + System.currentTimeMillis() + ".zip";
        String encodedFileName = URLEncoder.encode(zipFileName, StandardCharsets.UTF_8).replace("+", "%20");
        response.setHeader("Content-Disposition", "attachment; filename=" + encodedFileName);

        // 创建 ZIP 输出流（直接写入响应流，避免临时文件）
        try (ZipOutputStream zipOut = new ZipOutputStream(response.getOutputStream())) {
            List<AnalysisReport> list = analysisReportRepository.list(Wrappers.lambdaQuery(AnalysisReport.class)
                    .in(AnalysisReport::getAnalysisId, dto.getAnalysisIds()));
            for (int i = 0; i < list.size(); i++) {
                addMarkdownToZip(zipOut, i + list.get(i).getReportName(), i +list.get(i).getAnalysisReport());
            }
            addExcelToZip(zipOut, dto);
            // 刷新 ZIP 输出流，确保所有数据写入响应
            zipOut.finish();
        } catch (Exception e) {
            log.error("zipOut已关闭：{}", e.getMessage());
        }

    }
    /**
     * 生成 Markdown 文件并添加到 ZIP
     * @param zipOut ZIP 输出流
     * @param fileName Markdown 文件名
     * @param content Markdown 内容
     */
    private void addMarkdownToZip(ZipOutputStream zipOut, String fileName, String content) throws IOException {
        if (fileName == null || content == null) {
            return;
        }
        // 创建 ZIP 条目
        ZipEntry zipEntry = new ZipEntry(fileName);
        zipOut.putNextEntry(zipEntry);
        // 写入 Markdown 内容
        byte[] contentBytes = content.getBytes(StandardCharsets.UTF_8);
        zipOut.write(contentBytes);

    }

    /**
     * 生成 Excel 文件并添加到 ZIP
     * @param zipOut ZIP 输出流
     * @param dto 数据
     */
    private void addExcelToZip(ZipOutputStream zipOut, AnalysisDataExportDTO dto) throws IOException {
        // 查询数据库表数据
        String fileName = messageSource.getMessage("excel.report.analysis.name", null, "analysis_", LocaleContextHolder.getLocale()) + System.currentTimeMillis() + ".csv";
        List<AnalysisDataExport> list = analysisDataRepository.getAnalysisDataByAnalysisIds(dto.getAnalysisIds());
        list.forEach(record -> {
            if (AnalysisStatus.NOT_STARTED.name().equals(record.getAnalysisStatus())) {
                record.setAnalysisStatus("未开始");
            }
            if (AnalysisStatus.IN_PROGRESS.name().equals(record.getAnalysisStatus())) {
                record.setAnalysisStatus("分析中");
            }
            if (AnalysisStatus.COMPLETED.name().equals(record.getAnalysisStatus())) {
                record.setAnalysisStatus("已完成");
            }
            if (AnalysisStatus.FAILED.name().equals(record.getAnalysisStatus())) {
                record.setAnalysisStatus("失败");
            }
            List<AnalysisReport> reports = analysisReportRepository.list(Wrappers.lambdaQuery(AnalysisReport.class)
                    .eq(AnalysisReport::getAnalysisId, record.getAnalysisId()));
            if (CollUtil.isNotEmpty(reports)) {
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < reports.size(); i++) {
                    String reportName = reports.get(i).getReportName();
                    if (sb.isEmpty() /*&& (i==0 || i == reports.size() - 1)*/) {
                        sb.append(reportName);
                    } else if (i <= reports.size() - 1) {
                        sb.append(",").append(reportName);
                    }
                }
                record.setAnalysisReport(sb.toString());
            }
        });

        String key = "points:" + PointsEnum.ANALYSIS + ":" + dto.getAppId() + ":" + SecurityUtils.getUserId();;
        PointsVO points = (PointsVO) redisTemplate.opsForList().index(key, -1);

        // 获取用户设置的字段
        LinkedHashSet<String> fields;
        if (ObjectUtil.isEmpty(points)) {
            // 导出全字段
            fields = new LinkedHashSet<>(Arrays.stream(AnalysisDataExport.class.getDeclaredFields())
                    .map(Field::getName)
                    .toList());
        } else {
//             获取用户设置的字段
            fields = getDisplayFields(points);
        }
        LinkedHashSet<String> disDisplayFields = getDisDisplayFields(points);

        // 获取国际化标题
        String sheetName = messageSource.getMessage("excel.sheet.analysis.data", null, "社區資訊", LocaleContextHolder.getLocale());

        List<List<String>> analysisHead = getAnalysisHead(new ArrayList<>(fields), LocaleContextHolder.getLocale(), messageSource);
        // 创建 Excel 文件名（表名 + 当前时间）
        ZipEntry zipEntry = new ZipEntry(fileName);
        zipOut.putNextEntry(zipEntry);

        // 使用 EasyExcel 生成 Excel 并写入 ZIP 流
        // 这里需要先获取表头（字段名）
        EasyExcel.write(zipOut)
                .excludeColumnFiledNames(new ArrayList<>(disDisplayFields))
                .head(analysisHead)
                .registerConverter(new LongStringConverter()) // 避免 Long 类型丢失精度
                .registerWriteHandler(new LongestMatchColumnWidthStyleStrategy())
                .sheet(sheetName)
                .doWrite(list);

    }

    @Override
    public void downloadAnalysisData(HttpServletResponse response, String reportId, Integer reportType) throws IOException {
        String markdownContent = ""; String fileName = "";
        // 生成 Markdown 内容
        if (reportType == 0) {
            AnalysisReport report = analysisReportRepository.getById(reportId);
            markdownContent = report.getAnalysisProcess();
            fileName = report.getProcessName();
        } else if (reportType == 1){
            AnalysisReport report = analysisReportRepository.getById(reportId);
            markdownContent = report.getAnalysisReport();
            fileName = report.getReportName();
        } else {
            InternetPublicOpinionAnalysis byId = analysisDataRepository.getById(reportId);
            if (Objects.nonNull(byId)) {
                markdownContent = byId.getMessage();
                fileName = byId.getGroupName() + "_message.md";
            }
        }
        // 设置响应头
        response.setContentType("text/markdown; charset=UTF-8");
        response.setCharacterEncoding("UTF-8");
        // 设置 Content-Disposition 为附件，触发下载
        response.setHeader("Content-Disposition", "attachment; filename=" + URLEncoder.encode(fileName, StandardCharsets.UTF_8).replace("+", "%20"));
        // 将内容转换为字节数组
        try (OutputStreamWriter writer = new OutputStreamWriter(
                response.getOutputStream(), StandardCharsets.UTF_8)) {
            writer.write(markdownContent);
            writer.flush();
        }
    }

    @Override
    public String getAnalysisReportById(String reportId, Boolean reportType) {
        AnalysisReport report = analysisReportRepository.getById(reportId);
        if (reportType) {
            return report.getAnalysisReport();
        }
        return report.getAnalysisProcess();
    }

    @Override
    public void analysisDate(AnalysisDataDTO dto) {
        List<InternetPublicOpinionAnalysis> analyses = this.analysisDataRepository.getService().listByIds(dto.getAnalysisIds());
        StringBuilder groupName = new StringBuilder();
        if (CollUtil.isNotEmpty(analyses)) {
            Locale local = LocaleContextHolder.getLocale();
            if (StrUtil.isBlank(dto.getAgentId()) &&analyses.stream().map(InternetPublicOpinionAnalysis::getAgentId).anyMatch(Objects::isNull)) {
                throw new BusinessException(messageSource.getMessage("open.ai.server.persona.error",
                        null , "人设设定不能为空" , local));
            }
            AnalysisReport historyReport = analysisReportRepository.getService().getOne(Wrappers.lambdaQuery(AnalysisReport.class)
                            .in(AnalysisReport::getAnalysisId, dto.getAnalysisIds())
                            .orderByDesc(AnalysisReport::getCreateTime)
                            .last("LIMIT 1"));
            if (Objects.nonNull(historyReport) && StrUtil.isBlank(dto.getAgentId())
                    && analyses.get(0).getAgentId().equals(historyReport.getAgentId().toString())) {
                throw new BusinessException(messageSource.getMessage("open.ai.server.change.msg",
                        null , "选择的人设已经完成了分析，如需再次分析请更换人设" , local));
            }
            // 更新到表，是否为待执行状态
            ChainWrappers.lambdaUpdateChain(InternetPublicOpinionAnalysis.class)
                    .in(InternetPublicOpinionAnalysis::getId, analyses.stream().map(InternetPublicOpinionAnalysis::getId).toList())
                    .set(InternetPublicOpinionAnalysis::getAnalysisStatus, AnalysisStatus.IN_PROGRESS)
                    .update();
        }
        if (analyses.size() > 1) {
            analyses.forEach(analyse -> analyse.setGroupName("合并_".concat(analyse.getGroupName())));
        }
        groupName.append(analyses.get(0).getGroupName());
        if (CollUtil.isNotEmpty(analyses)) {
            threadPool.submitListenable(() -> {
                List<String> messages = analyses.stream().map(InternetPublicOpinionAnalysis::getMessage).toList();
                // 去执行分析
                if (StrUtil.isBlank(dto.getAgentId())) {
                    dto.setAgentId(analyses.get(0).getAgentId());
                }
                AnalysisCharacterSetting setting = settingRepository.getById(dto.getAgentId());
                StreamAnalysisService.AnalysisResult analysisResult =
                        analysisService.setupStreamAnalysis(groupName.toString(), DateUtils.getNow(),
                                messages, setting.getSetting());
                log.info("報告生成成功：{}",analysisResult.getFinalFileName());
                if (analysisResult.getSuccess()) {
                    analyses.forEach(analysis -> {
                        log.info("將數據更新到具體關聯表中：{}", analysis.getId());
                        AnalysisReport report = new AnalysisReport();
                        report.setAnalysisId(analysis.getId());
                        report.setAnalysisReport(analysisResult.getContent());
                        report.setAnalysisProcess(analysisResult.getReasoning());
                        report.setReportName(analysis.getGroupName() + "_" + setting.getSettingName() + analysisResult.getFinalFileName());
                        report.setProcessName(analysis.getGroupName() + "_" + setting.getSettingName() + analysisResult.getReasoningFileName());
                        report.setAppId(Long.valueOf(dto.getAppId()));
                        report.setAgentId(Long.valueOf(analysis.getAgentId()));
                        analysisReportRepository.getService().save(report);
                    });

                    // 更新到表，是否为待执行状态
                    internetPublicOpinionAnalysisService.update(
                            Wrappers.lambdaUpdate(InternetPublicOpinionAnalysis.class).in(InternetPublicOpinionAnalysis::getId, analyses.stream().map(InternetPublicOpinionAnalysis::getId).toList())
                                    .set(InternetPublicOpinionAnalysis::getUpdateTime, LocalDateTime.now())
                                    .set(InternetPublicOpinionAnalysis::getFailMsg, analysisResult.getMsg())
                                    .set(InternetPublicOpinionAnalysis::getAnalysisStatus, AnalysisStatus.COMPLETED)

                    );
                    log.info("更新導表成功");
                } else {

                    internetPublicOpinionAnalysisService.update(
                            Wrappers.lambdaUpdate(InternetPublicOpinionAnalysis.class).in(InternetPublicOpinionAnalysis::getId, analyses.stream()
                                    .map(InternetPublicOpinionAnalysis::getId).toList())
                                    .set(InternetPublicOpinionAnalysis::getUpdateTime, LocalDateTime.now())
                                    .set(InternetPublicOpinionAnalysis::getAnalysisStatus, AnalysisStatus.FAILED)
                                    .set(InternetPublicOpinionAnalysis::getFailMsg, analysisResult.getMsg())
                    );
                }
            });
        }
    }

    @Override
    public IPage<AnalysisReportVO> findAnalysisReportList(AnalysisReportListDTO dto) {
        return analysisReportRepository.pageList(dto, Wrappers.lambdaQuery(AnalysisReport.class)
                        .eq(AnalysisReport::getAnalysisId, dto.getAnalysisId())
                        .eq(AnalysisReport::getAppId, dto.getAppId())
                        .orderByDesc(AnalysisReport::getCreateTime),
                records -> JSONUtil.toBean(JSONUtil.parseObj(records), AnalysisReportVO.class));
    }



    /**
     * 从Redis获取锁定数据ID列表
     */
    private List<String> getLockIdsFromRedis(String lockKey) {
        List<String> lockIds = new ArrayList<>();
        List<Object> rawLockData = redisTemplate.opsForList().range(lockKey, 0, -1);

        if (rawLockData != null && !rawLockData.isEmpty()) {
            for (Object item : rawLockData) {
                if (item instanceof List<?>) {
                    @SuppressWarnings("unchecked")
                    List<String> list = (List<String>) item;
                    lockIds.addAll(list);
                } else if (item instanceof String) {
                    try {
                        List<String> parsedList = JSONObject.parseArray((String) item, String.class);
                        lockIds.addAll(parsedList);
                    } catch (Exception e) {
                        lockIds.add((String) item);
                    }
                } else {
                    String str = item.toString();
                    try {
                        List<String> parsedList = JSONObject.parseArray(str, String.class);
                        lockIds.addAll(parsedList);
                    } catch (Exception e) {
                        log.warn("无法解析锁数据: {}", str);
                    }
                }
            }
        }

        return lockIds.stream().distinct().collect(Collectors.toList());
    }

    /**
     * 导出酷安数据
     *
     * @param response 响应
     * @param dto      查询参数
     */
    @Override
    public void exportCoolApkData(HttpServletResponse response, AccountsHosPostExportDTO dto) {
        if (ObjectUtil.isEmpty(dto.getIds())) {
            String message = messageSource.getMessage("error.export.select.data", null,
                    "请先选择数据", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        Long userId = SecurityUtils.getUserId();
        if (ObjectUtil.isEmpty(dto.getIds())) {
            String message = messageSource.getMessage("error.export.select.data", null,
                    "请先选择数据", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        List<CoolApkHotData> coolApkHotDataList = coolApkHotDataRepository.getService().list(
                new LambdaQueryWrapper<CoolApkHotData>().in(CoolApkHotData::getId, dto.getIds())
        );
        if (ObjectUtil.isEmpty(coolApkHotDataList)) {
            return;
        }

        List<CoolApkDataExport> coolApkDataExports = BeanUtil.copyToList(coolApkHotDataList, CoolApkDataExport.class);


        // 获取用户选择的字段配置
        String key = "points:" + PointsEnum.HOTLIST + ":" + dto.getAppId() + ":" + userId;
        PointsVO points = (PointsVO) redisTemplate.opsForList().index(key, -1);

        // 获取用户设置的字段
        Set<String> fields;
        if (ObjectUtil.isEmpty(points)) {
            // 导出全字段
            fields = new HashSet<>(Arrays.stream(CoolApkDataExport.class.getDeclaredFields())
                    .map(Field::getName)
                    .toList());
        } else {
            // 获取用户设置的字段
            fields = getDisplayFields(points);
        }

        // 写入csv
        writeCoolApkExcelToResponse(response, coolApkDataExports, String.valueOf(LocalDateTime.now()) + "酷安数据", new ArrayList<>(fields));
    }

    /**
     * 写入酷安数据Excel到响应
     */
    private void writeCoolApkExcelToResponse(HttpServletResponse response, List<CoolApkDataExport> exportList, String filename, List<String> includeFields) {
        try {
            // 获取当前请求的语言环境
            Locale locale = LocaleContextHolder.getLocale();

            // 设置响应头为CSV格式
            response.setContentType("text/csv");
            response.setCharacterEncoding("utf-8");

            // 设置文件名（支持中文），并添加.csv扩展名
            String csvFilename = filename.endsWith(".csv") ? filename : filename + ".csv";
            String encodedFilename = URLEncoder.encode(csvFilename, StandardCharsets.UTF_8);
            response.setHeader("Content-Disposition", "attachment;filename=" + encodedFilename);

            // 获取国际化标题
            String sheetName = messageSource.getMessage("excel.sheet.coolapk.data", null, "CoolApk Data", locale);

            // 获取国际化头部
            List<List<String>> localizedHead = getLocalizedCoolApkHead(CoolApkDataExport.class, locale, messageSource);

            // 使用 EasyExcel 写出 CSV 文件，如果指定了字段则只导出指定字段
            if (includeFields != null && !includeFields.isEmpty()) {
                EasyExcel.write(response.getOutputStream(), CoolApkDataExport.class)
                        .head(getFilteredLocalizedCoolApkHead(localizedHead, includeFields))
                        .includeColumnFieldNames(includeFields)
                        .registerWriteHandler(new LongestMatchColumnWidthStyleStrategy())
                        .sheet(sheetName)
                        .doWrite(exportList);
            } else {
                EasyExcel.write(response.getOutputStream())
                        .head(localizedHead)  // 使用动态国际化头部
                        .registerWriteHandler(new LongestMatchColumnWidthStyleStrategy())
                        .sheet(sheetName)
                        .doWrite(exportList);
            }

        } catch (IOException e) {
            log.error("导出酷安数据失败", e);
            String message = messageSource.getMessage("error.export.failed", null,
                    "导出失败，请联系管理员", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
    }

    // 获取国际化头部 - 用于酷安数据导出
    private List<List<String>> getLocalizedCoolApkHead(Class<?> headClass, Locale locale, MessageSource messageSource) {
        List<List<String>> headList = new ArrayList<>();

        // 定义字段与国际化键的映射关系
        Map<String, String> fieldKeyMap = new HashMap<>();
        fieldKeyMap.put("updateTime", "excel.header.coolapk.update.time");
        fieldKeyMap.put("hotRank", "excel.header.coolapk.hot.rank");
        fieldKeyMap.put("author", "excel.header.coolapk.author");
        fieldKeyMap.put("content", "excel.header.coolapk.content");

        // 获取所有字段并按顺序处理
        Field[] fields = headClass.getDeclaredFields();
        for (Field field : fields) {
            field.setAccessible(true);
            String fieldName = field.getName();

            if (fieldKeyMap.containsKey(fieldName)) {
                String key = fieldKeyMap.get(fieldName);
                String localizedHeader = messageSource.getMessage(key, null, fieldName, locale);
                headList.add(Collections.singletonList(localizedHeader));
            }
        }

        return headList;
    }

    // 获取国际化头部 - 用于社群数据导出
    private List<List<String>> getAnalysisHead(List<String> heads, Locale locale, MessageSource messageSource) {
        List<List<String>> headList = new ArrayList<>();

        // 定义字段与国际化键的映射关系
        Map<String, String> fieldKeyMap = new HashMap<>();
        fieldKeyMap.put("updateTime", "excel.header.coolapk.update.time");
        fieldKeyMap.put("deviceIp", "point.deviceIp");
        fieldKeyMap.put("nickName", "point.nickName");
        fieldKeyMap.put("groupName", "point.groupName");
        fieldKeyMap.put("groupMemberCount", "point.groupMemberCount");
        fieldKeyMap.put("groupTags", "point.groupTags");
        fieldKeyMap.put("collectionCycle", "point.collectionCycle");
        fieldKeyMap.put("messageVolume", "point.messageVolume");
        fieldKeyMap.put("analysisStatus", "point.analysisStatus");
        fieldKeyMap.put("analysisAgent", "point.analysisAgent");
        fieldKeyMap.put("analysisReport", "point.analysisReport");

        // 获取所有字段并按顺序处理
        for (String fieldName : heads) {
            if (fieldKeyMap.containsKey(fieldName)) {
                String key = fieldKeyMap.get(fieldName);
                String localizedHeader = messageSource.getMessage(key, null, fieldName, locale);
                headList.add(Collections.singletonList(localizedHeader));
            }
        }

        return headList;
    }

    // 根据字段列表过滤国际化头部 - 用于酷安数据
    private List<List<String>> getFilteredLocalizedCoolApkHead(List<List<String>> originalHead, List<String> includeFields) {
        // 创建字段名到索引的映射
        Map<String, Integer> fieldIndexMap = new HashMap<>();

        // 获取CoolApkDataExport类的所有字段，并建立映射关系
        Field[] fields = CoolApkDataExport.class.getDeclaredFields();
        for (int i = 0; i < fields.length; i++) {
            fieldIndexMap.put(fields[i].getName(), i);
        }

        List<List<String>> filteredHead = new ArrayList<>();
        for (String fieldName : includeFields) {
            if (fieldIndexMap.containsKey(fieldName) && fieldIndexMap.get(fieldName) < originalHead.size()) {
                filteredHead.add(originalHead.get(fieldIndexMap.get(fieldName)));
            }
        }

        return filteredHead;
    }

    // ============================================================
    // 辅助: String → 数值安全转换 (总计/导出聚合用)
    // ============================================================
    private static double dz(Double v) {
        return v == null ? 0.0 : v;
    }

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

}

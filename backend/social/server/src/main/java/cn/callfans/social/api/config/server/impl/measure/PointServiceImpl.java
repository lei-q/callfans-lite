package cn.callfans.social.api.config.server.impl.measure;

import cn.callfans.commons.utils.SecurityUtils;
import cn.callfans.social.api.config.api.enums.*;
import cn.callfans.commons.utils.EmptyUtil;
import cn.callfans.social.api.config.api.dto.account.AccountQueryDTO;
import cn.callfans.social.api.config.api.dto.datacenter.PointsFindDTO;
import cn.callfans.social.api.config.api.dto.datacenter.PointsSaveDTO;
import cn.callfans.social.api.config.api.dto.maesure.MeasurePointDTO;
import cn.callfans.social.api.config.api.dto.maesure.MeasurePointDataDTO;
import cn.callfans.social.api.config.api.dto.maesure.MeasurePointHotPostDTO;
import cn.callfans.social.api.config.api.repository.*;
import cn.callfans.social.api.config.api.service.account.AccountAdminService;
import cn.callfans.social.api.config.api.service.app.AppManageService;
import cn.callfans.social.api.config.api.service.measure.PointService;
import cn.callfans.social.api.config.api.vo.Points.BaseDataVO;
import cn.callfans.social.api.config.api.vo.Points.PointsVO;
import cn.callfans.social.api.config.api.vo.account.AccountDataInfoVO;
import cn.callfans.social.api.config.api.vo.account.AccountHotPostVO;
import cn.callfans.social.api.config.api.vo.measure.MeasurePointVO;
import cn.callfans.commons.aspectj.DataScopeParams;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.entities.*;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import com.alibaba.fastjson2.JSON;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;


@Slf4j
@Service
@DS(DB.CS)

public class PointServiceImpl implements PointService {

    @Resource
    private MeasurePointRepository measurePointRepository;

    @Resource
    private AccountRepository accountRepository;

    @Resource
    private MeasurePointDataRepository measurePointDataRepository;

    @Resource
    private MeasurePointBaseDataRepository measurePointBaseDataRepository;

    @Resource
    private MeasureHotPostDataRepository measureHotPostDataRepository;

    @Autowired
    private List<AccountOverView> accountOverViews;

    @Resource
    private AppManageService appManageService;

    @Resource
    private AccountAdminService accountAdminService;

    @Resource
    private UserAccountRepository userAccountRepository;

    @Resource
    private RedisTemplate<String, Object> redisTemplate;

    @Resource
    private MessageSource messageSource;

    /**
     * 查询测点
     *
     * @return 结果
     */
    @Override
    public MeasurePointVO findMeasurePoint(String appId) {
        List<MeasurePoint> measurePoints = measurePointRepository.list(new LambdaQueryWrapper<MeasurePoint>().eq(MeasurePoint::getAppId, appId));
        if (EmptyUtil.isNullOrEmpty(measurePoints)) {
            return new MeasurePointVO();
        }
        MeasurePointVO measurePointVO = new MeasurePointVO();
        // measurePoints转成List<Map<String,String>> 类型 key是point value是pointName
        List<Map<String, String>> points = measurePoints.stream().map(measurePoint -> {
            Map<String, String> measurePointMap = new HashMap<>();
            measurePointMap.put("point", measurePoint.getPoint());
            measurePointMap.put("name", measurePoint.getPointName());
            measurePointMap.put("order", String.valueOf(measurePoint.getPointOrder()));
            measurePointMap.put("type", measurePoint.getPointType());
            return measurePointMap;
        }).toList();

        measurePointVO.setPoints(points);
        return measurePointVO;
    }

    /**
     * 查询账号信息
     *
     * @return 结果
     */
    @Override
    public AccountDataInfoVO findAccountInfo(String appId, DataScopeParams dsp) {
        AccountDataInfoVO accountDataInfoVO = new AccountDataInfoVO();

        // 获取当前登录用户信息
        Long userId = SecurityUtils.getUserId();
        boolean isAdmin = SecurityUtils.isAdmin(userId);

        // 获取用户绑定的账号 ID 列表
        List<Long> userAccountIds;
        if (!isAdmin) {
            userAccountIds = userAccountRepository.getService().list(
                            new LambdaQueryWrapper<UserAccount>()
                                    .eq(UserAccount::getUserId, userId))
                    .stream()
                    .map(UserAccount::getAccountId)
                    .toList();
        } else {
            userAccountIds = Collections.emptyList();
        }

        // 构建基础查询条件（包含权限过滤）
        LambdaQueryWrapper<Account> baseWrapper = buildBaseQueryWrapper(appId, userId, isAdmin, userAccountIds);

        // 查询账号总数
        long accountCount = accountRepository.getService().count(baseWrapper);
        accountDataInfoVO.setTotalAccounts(String.valueOf(accountCount));

        if (accountCount == 0) {
            accountDataInfoVO.setTotalFans("0");
            accountDataInfoVO.setTotalLikes("0");
            accountDataInfoVO.setTotalPlays("0");
            accountDataInfoVO.setAccountLogin("0");
            accountDataInfoVO.setAccountLogout("0");
            return accountDataInfoVO;
        }

        // === 修改点：登录状态统计复用基础权限查询条件 ===
        // 查询登录账号总数
        LambdaQueryWrapper<Account> loginWrapper = baseWrapper.clone()
                .eq(Account::getLoginStatus, LoginStatusEnum.LOGINED);
        long loginCount = accountRepository.getService().count(loginWrapper);
        accountDataInfoVO.setAccountLogin(String.valueOf(loginCount));

        // 查询未登录账号总数
        LambdaQueryWrapper<Account> logoutWrapper = baseWrapper.clone()
                .in(Account::getLoginStatus,
                        LoginStatusEnum.NOT_LOGIN,
                        LoginStatusEnum.LOGIN_FAILE,
                        LoginStatusEnum.BE_LOGIN);
        long loginOutCount = accountRepository.getService().count(logoutWrapper);
        accountDataInfoVO.setAccountLogout(String.valueOf(loginOutCount));

        // 构造测点数据查询条件
        LambdaQueryWrapper<MeasurePointData> measurePointDataLambdaQueryWrapper = new LambdaQueryWrapper<MeasurePointData>()
                .eq(MeasurePointData::getAppId, appId)
                .orderByDesc(MeasurePointData::getStatisticalDate);

        // 如果仅查看自己绑定或创建的账号
        if (!isAdmin && !userAccountIds.isEmpty()) {
            List<Account> accounts = accountRepository.getService().list(
                    new LambdaQueryWrapper<Account>()
                            .eq(Account::getAppId, appId)
                            .and(wrapper -> wrapper
                                    .eq(Account::getCreatorId, userId.toString())
                                    .or()
                                    .in(Account::getId, userAccountIds)
                            ));

            measurePointDataLambdaQueryWrapper.in(MeasurePointData::getAccountId, accounts.stream().map(Account::getId).toList());
        } else if (dsp.getOnlyMyself()) {
            List<Account> accounts = accountRepository.getService().list(
                    new LambdaQueryWrapper<Account>()
                            .eq(Account::getAppId, appId)
                            .apply(StrUtil.isNotBlank(dsp.getExtendSql()), dsp.getExtendSql()));
            measurePointDataLambdaQueryWrapper.in(MeasurePointData::getAccountId, accounts.stream().map(Account::getId).toList());
        }

        // 查询最新数据
        List<MeasurePointData> measurePointDatum = measurePointDataRepository.list(measurePointDataLambdaQueryWrapper);

        // 按账号和测点分组
        Map<Long, Map<String, MeasurePointData>> accountToPointDataMap = measurePointDatum.stream()
                .collect(Collectors.groupingBy(
                        MeasurePointData::getAccountId,
                        Collectors.toMap(
                                MeasurePointData::getPoint,
                                data -> data,
                                (existing, replacement) -> existing.getStatisticalDate().isAfter(replacement.getStatisticalDate()) ? existing : replacement
                        )
                ));

        // 提取每个账号的最后日期的每一个测点的数据
        List<MeasurePointData> latestMeasurePointDatum = accountToPointDataMap.values().stream()
                .flatMap(map -> map.values().stream())
                .toList();

        // 粉丝数
        List<MeasurePointData> fans = latestMeasurePointDatum.stream()
                .filter(measurePointData -> measurePointData.getPoint().equals("fans"))
                .toList();
        BigDecimal fansTotal = fans.stream()
                .map(measurePointData -> new BigDecimal(measurePointData.getPointValue()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        accountDataInfoVO.setTotalFans(String.valueOf(fansTotal.longValue()));

        // 点赞数
        List<MeasurePointData> likes = latestMeasurePointDatum.stream()
                .filter(measurePointData -> measurePointData.getPoint().equals("likes"))
                .toList();
        BigDecimal likesTotal = likes.stream()
                .map(measurePointData -> new BigDecimal(measurePointData.getPointValue()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        accountDataInfoVO.setTotalLikes(String.valueOf(likesTotal.longValue()));

        // 播放数
        List<MeasurePointData> plays = latestMeasurePointDatum.stream()
                .filter(measurePointData -> measurePointData.getPoint().equals("postViews"))
                .toList();
        BigDecimal playsTotal = plays.stream()
                .map(measurePointData -> new BigDecimal(measurePointData.getPointValue()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        accountDataInfoVO.setTotalPlays(String.valueOf(playsTotal.longValue()));

        return accountDataInfoVO;
    }

    // 新增方法：构建基础查询条件（包含权限过滤）
    private LambdaQueryWrapper<Account> buildBaseQueryWrapper(String appId, Long userId, boolean isAdmin, List<Long> userAccountIds) {
        LambdaQueryWrapper<Account> wrapper = new LambdaQueryWrapper<Account>()
                .eq(Account::getAppId, appId);

        if (!isAdmin) {
            // 非管理员：只能查看自己创建或绑定的账号
            wrapper.and(wrapper1 -> wrapper1
                    .eq(Account::getCreatorId, userId.toString())
                    .or()
                    .in(!userAccountIds.isEmpty(), Account::getId, userAccountIds)
            );
        }

        return wrapper;
    }


    /**
     * 查询账号年月日概览信息
     *
     * @param measurePointDataDTO 查询条件
     * @param asp
     * @return 结果
     */
    @Override
    public Map<String, Map<String, Integer>> findAccountOverViewInfo(MeasurePointDataDTO measurePointDataDTO, DataScopeParams asp) {

        AccountQueryDTO accountQueryDTO = new AccountQueryDTO();
        if (StrUtil.isNotBlank(measurePointDataDTO.getAppId())) {
            ApplicationManagement upperCase = appManageService.getById(measurePointDataDTO.getAppId());
            if (Objects.nonNull(upperCase)) {
                accountQueryDTO.setAppName(upperCase.getApplicationName().toUpperCase(Locale.ROOT));
            }
        }

        // 获取当前登录用户信息
        Long userId = SecurityUtils.getUserId();
        boolean isAdmin = SecurityUtils.isAdmin(userId);

        List<Long> accountIds;
        if (isAdmin) {
            // 管理员获取全部账号 ID
            accountIds = accountAdminService.accountAll4Id(accountQueryDTO, asp);
        } else {
            // 普通用户只能看到自己创建或绑定的账号
            List<Long> userAccountIds = userAccountRepository.getService().list(
                            new LambdaQueryWrapper<UserAccount>()
                                    .eq(UserAccount::getUserId, userId))
                    .stream()
                    .map(UserAccount::getAccountId)
                    .toList();

            // 如果 userAccountIds 为空，则赋值为空列表，避免后续 NPE
            if (EmptyUtil.isNullOrEmpty(userAccountIds)) {
                userAccountIds = Collections.emptyList();
            }

            // 查询自己创建的账号
            List<Account> creatorAccounts = accountRepository.getService().list(
                    new LambdaQueryWrapper<Account>()
                            .eq(Account::getCreatorId, userId.toString())
                            .eq(Account::getAppId, measurePointDataDTO.getAppId())
            );

            // 查询绑定给自己的账号
            List<Account> boundAccounts = Collections.emptyList(); // 默认初始化为空列表

            if (!userAccountIds.isEmpty()) {
                boundAccounts = accountRepository.getService().listByIds(userAccountIds);
            }

            // 合并两个账号列表，并去重
            Set<Long> accountIdSet = new HashSet<>();
            List<Account> combinedAccounts = new ArrayList<>(creatorAccounts);

            if (boundAccounts != null) {
                combinedAccounts.addAll(boundAccounts);
            }

            accountIds = combinedAccounts.stream()
                    .filter(account -> account.getAppId().toString().equals(measurePointDataDTO.getAppId()))
                    .filter(account -> accountIdSet.add(account.getId())) // 去重
                    .map(Account::getId)
                    .toList();

        }

        // 总量 获取所有粉丝 点赞 播放 评论 分享 的数据
        AccountOverView accountOverView = accountOverViews.stream().filter(item ->
                        StrUtil.containsAnyIgnoreCase(item.getClass().getName(), measurePointDataDTO.getAccountDateEnum().getName()))
                .findFirst()
                .orElseThrow();

        if (CollUtil.isEmpty(accountIds)) {
            return accountOverView.getZeroDataResult(measurePointDataDTO.getAccountDateEnum());
        }

        MeasurePointDTO measurePointDTO = new MeasurePointDTO();
        measurePointDTO.setAccountDateEnum(measurePointDataDTO.getAccountDateEnum());
        measurePointDTO.setAccountIds(accountIds.stream().map(String::valueOf).toList());

        return accountOverView.statisticsTotal(measurePointDTO);
    }


    /**
     * 获取账号数据概览
     *
     * @param measurePointDTO 查询条件
     * @return 结果
     */
    @Override
    public Map<String, Map<String, Integer>> findAccountOverView(MeasurePointDTO measurePointDTO) {
        // 查询账号
        List<Account> accounts = accountRepository.getService().listByIds(measurePointDTO.getAccountIds());
        if (EmptyUtil.isNullOrEmpty(accounts)) {
            String message = messageSource.getMessage("account.not.exists",
                    null, "账号不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        // 1、根据前端条件查出全部统计数据
        //增量 日 账号id[]
        // where getAccountId in [] and statistical_date  = 30
        // 2、根据增量还是总量实现计算逻辑
        //增量

        // 总量 获取所有粉丝 点赞 播放 评论 分享 的数据
        AccountOverView accountOverView = accountOverViews.stream().filter(item ->
                        StrUtil.containsAnyIgnoreCase(item.getClass().getName(), measurePointDTO.getAccountDateEnum().getName()))
                .findFirst()
                .orElseThrow();
        if (measurePointDTO.getAccountViewEnum().equals(AccountViewEnum.TOTAL)) {
            return accountOverView.statisticsTotal(measurePointDTO);
        } else {
            return accountOverView.statisticsIncrement(measurePointDTO);
        }

    }

    /**
     * 查询账号热帖
     *
     * @param measurePointHotPostDTO 查询条件
     * @return 结果
     */
    @Override
    public AccountHotPostVO findAccountHotPost(MeasurePointHotPostDTO measurePointHotPostDTO) {
        // 查询账号
        List<Account> accounts = accountRepository.getService().listByIds(measurePointHotPostDTO.getAccountIds());
        if (EmptyUtil.isNullOrEmpty(accounts)) {
            throw new BusinessException("账号不存在");
        }

        // 将账号信息存入Map，方便后续查找
        Map<String, Account> accountMap = accounts.stream()
                .collect(Collectors.toMap(account -> account.getId().toString(), account -> account));

        // 查询热帖
        List<MeasureHotPostData> measureHotPostDatum = measureHotPostDataRepository.list(
                new LambdaQueryWrapper<MeasureHotPostData>()
                        .in(MeasureHotPostData::getAccountId, measurePointHotPostDTO.getAccountIds())
                        .eq(MeasureHotPostData::getPostDateEnum, measurePointHotPostDTO.getPostDateEnum().toString())
        );

        if (EmptyUtil.isNullOrEmpty(measureHotPostDatum)) {
            return new AccountHotPostVO();
        }

        // 构建账号到数据的映射，保留每个账号在最后一个日期的数据
        Map<String, List<MeasureHotPostData>> accountToLastDataMap = new HashMap<>();
        for (MeasureHotPostData data : measureHotPostDatum) {
            String accountId = data.getAccountId().toString();
            LocalDate dataDate = data.getStatisticalDate();
            List<MeasureHotPostData> dataList = accountToLastDataMap.getOrDefault(accountId, new ArrayList<>());
            if (dataList.isEmpty() || dataDate.isAfter(dataList.get(0).getStatisticalDate())) {
                dataList.clear();
                dataList.add(data);
            } else if (dataDate.isEqual(dataList.get(0).getStatisticalDate())) {
                dataList.add(data);
            }
            accountToLastDataMap.put(accountId, dataList);
        }

        // 构建热帖列表
        List<AccountHotPost> accountHotPosts = accountToLastDataMap.values().stream()
                .flatMap(List::stream)
                .map(pointData -> {
                    Account account = accountMap.get(pointData.getAccountId().toString());
                    if (account == null) {
                        return null;
                    }
                    AccountHotPost accountHotPost = new AccountHotPost();
                    accountHotPost.setAccountId(account.getId().toString());
                    accountHotPost.setAccountName(account.getAppAccount());
                    accountHotPost.setPostName(pointData.getPostName());
                    accountHotPost.setPostUrl(pointData.getPostUrl());
                    accountHotPost.setPostTime(pointData.getPostTime());
                    accountHotPost.setPostView(pointData.getPostView());
                    return accountHotPost;
                })
                .filter(Objects::nonNull)
                .sorted(Comparator.comparingInt(accountHotPost -> {
                    String postView = accountHotPost.getPostView();
                    String[] parts = postView.split(" ");
                    String numberStr = parts[0];

                    // 判断是否为合法整数字符串
                    if (numberStr != null && numberStr.matches("\\d+")) {
                        return -Integer.parseInt(numberStr);
                    } else {
                        // 非法输入返回一个默认值，比如 0 或者最小值以排到最后
                        return Integer.MAX_VALUE;
                    }
                }))
                .collect(Collectors.toList());

        // accountHotPosts 排完序后，取前10个
        accountHotPosts = accountHotPosts.subList(0, Math.min(10, accountHotPosts.size()));

        AccountHotPostVO accountHotPostVO = new AccountHotPostVO();
        accountHotPostVO.setHotPosts(accountHotPosts);
        return accountHotPostVO;
    }

    /**
     * 查询测点
     *
     * @param pointsFindDTO 查询条件
     * @return 结果
     */
    /**
     * 查询测点
     *
     * @param pointsFindDTO 查询条件
     * @return 结果
     */
    @Override
    public PointsVO findPoints(PointsFindDTO pointsFindDTO) {
        PointsVO pointsVO = new PointsVO();
        List<MeasurePoint> points = measurePointRepository.list(
                new LambdaQueryWrapper<MeasurePoint>()
                        .eq(MeasurePoint::getPointType, pointsFindDTO.getCustom().name())
                        .eq(MeasurePoint::getAppId, pointsFindDTO.getAppId())
        );
        if (EmptyUtil.isNullOrEmpty(points)) {
            BaseDataVO baseDataVO = new BaseDataVO();
            baseDataVO.setFieldData(new ArrayList<>());
            return PointsVO.builder().baseDataPoints(baseDataVO).build();
        }
        // 一次性按pointData分类所有数据并直接转换
        Map<String, List<Map<String, String>>> resultMap = points.stream()
                .filter(measurePoint -> measurePoint.getPointData() != null &&
                        StrUtil.isNotBlank(measurePoint.getPoint()) &&
                        measurePoint.getPointOrder() != null)
                .collect(Collectors.groupingBy(
                        MeasurePoint::getPointData,
                        Collectors.mapping(measurePoint -> {
                            Map<String, String> map = new HashMap<>();
                            map.put("point", measurePoint.getPoint());
                            map.put("name", measurePoint.getPointName());
                            map.put("order", String.valueOf(measurePoint.getPointOrder()));
                            map.put("id", measurePoint.getId().toString());
                            map.put("isDisplay", measurePoint.getIsDisplay());
                            map.put("columnType", measurePoint.getColumnType());
                            map.put("ellipsis", measurePoint.getEllipsis());
                            map.put("isSort", measurePoint.getIsSort().toString());
                            return map;
                        }, Collectors.toList())
                ));

        switch (pointsFindDTO.getCustom()) {
            case ACCOUNT -> {
                // 直接设置各个字段的数据
                setAccountDataIfExists(pointsVO, resultMap, AccountPointsDataEnum.ACCOUNTDATA);
                setAccountDataIfExists(pointsVO, resultMap, AccountPointsDataEnum.BASEDATA);
                setAccountDataIfExists(pointsVO, resultMap, AccountPointsDataEnum.INTERACTIVITYDATA);
                setAccountDataIfExists(pointsVO, resultMap, AccountPointsDataEnum.RECOMMENDDATA);
                setAccountDataIfExists(pointsVO, resultMap, AccountPointsDataEnum.PLATFORMDATA);
            }
            case HOTPOST -> {
                // 设置热帖数据测点
                setHotPostDataIfExists(pointsVO, resultMap, HotPostPointsDataEnum.ACCOUNTDATA);
                setHotPostDataIfExists(pointsVO, resultMap, HotPostPointsDataEnum.WORKDATA);
                setHotPostDataIfExists(pointsVO, resultMap, HotPostPointsDataEnum.BASEDATA);
                setHotPostDataIfExists(pointsVO, resultMap, HotPostPointsDataEnum.INTERACTIVITYDATA);
                setHotPostDataIfExists(pointsVO, resultMap, HotPostPointsDataEnum.RECOMMENDDATA);
            } case OTHER ->  {
                // 设置其他数据测点
                setHotPostDataIfExists(pointsVO, resultMap, HotPostPointsDataEnum.ACCOUNTDATA);
                setHotPostDataIfExists(pointsVO, resultMap, HotPostPointsDataEnum.WORKDATA);
                setHotPostDataIfExists(pointsVO, resultMap, HotPostPointsDataEnum.BASEDATA);
                setHotPostDataIfExists(pointsVO, resultMap, HotPostPointsDataEnum.INTERACTIVITYDATA);
                setHotPostDataIfExists(pointsVO, resultMap, HotPostPointsDataEnum.RECOMMENDDATA);
            }
            case HOTLIST -> {
                setHotPostDataIfExists(pointsVO, resultMap, HotPostPointsDataEnum.ACCOUNTDATA);
                setHotPostDataIfExists(pointsVO, resultMap, HotPostPointsDataEnum.BASEDATA);
            }
            case ANALYSIS -> {
                setAssociationDataIfExists(pointsVO, resultMap, AssociationPointsDataEnum.ACCOUNT_DATA);
                setAssociationDataIfExists(pointsVO, resultMap, AssociationPointsDataEnum.ASSOCIATION_DATA);
                setAssociationDataIfExists(pointsVO, resultMap, AssociationPointsDataEnum.PUBLIC_SENTIMENT_DATA);
            }
        }
        return pointsVO;
    }

    /**
     * 保存测点
     *
     * @param pointsSaveDTO 保存条件
     */
    @Override
    public void savePoints(PointsSaveDTO pointsSaveDTO) {
        // 查询全部测点
        PointsFindDTO pointsFindDTO = new PointsFindDTO();
        pointsFindDTO.setAppId(pointsSaveDTO.getAppId());
        pointsFindDTO.setCustom(pointsSaveDTO.getCustom());
        PointsVO points = this.findPoints(pointsFindDTO);
        if (ObjectUtil.isEmpty(points)) {
            return;
        }

        // 过滤出测点是ellipsis 和 columnType 不加入缓存
        filterAndProcessPoints(points, pointsSaveDTO.getPointIds());

        // 将新的测点保存到redis中
        // 获取用户id
        Long userId = SecurityUtils.getUserId();
        String key = "points:" + pointsFindDTO.getCustom() + ":" + pointsSaveDTO.getAppId() + ":" + userId;

        // 先删除旧数据，防止内存溢出
        redisTemplate.delete(key);

        // 重新保存新数据
        redisTemplate.opsForList().rightPush(key, points);
    }

    /**
     * 过滤并处理测点数据，移除 ellipsis 和 columnType 类型的测点
     */
    private void filterAndProcessPoints(PointsVO points, List<String> pointIds) {
        // 设置显示字段
        setDisPlayField(points.getAccountPoints(), pointIds);
        setDisPlayField(points.getBaseDataPoints(), pointIds);
        setDisPlayField(points.getInteractionDataPoints(), pointIds);
        setDisPlayField(points.getRecommendDataPoints(), pointIds);
        setDisPlayField(points.getPlatformDataPoints(), pointIds);
        setDisPlayField(points.getWorkDataPoints(), pointIds);
        setDisPlayField(points.getPublicSentimentDataPoints(), pointIds);
        setDisPlayField(points.getAssociationDataPoints(), pointIds);

        // 过滤掉 ellipsis 和 columnType 类型的测点
        filterPointsByType(points.getAccountPoints());
        filterPointsByType(points.getBaseDataPoints());
        filterPointsByType(points.getInteractionDataPoints());
        filterPointsByType(points.getRecommendDataPoints());
        filterPointsByType(points.getPlatformDataPoints());
        filterPointsByType(points.getWorkDataPoints());
        filterPointsByType(points.getPublicSentimentDataPoints());
        filterPointsByType(points.getAssociationDataPoints());
    }

    /**
     * 过滤单个 BaseDataVO 中的测点数据
     */
    private void filterPointsByType(BaseDataVO baseDataVO) {
        if (baseDataVO != null && baseDataVO.getFieldData() != null) {
            baseDataVO.setFieldData(
                    baseDataVO.getFieldData().stream()
                            .filter(map -> {
                                // 过滤掉字段名为 columnType 或 ellipsis 的测点
                                String point = map.get("point");
                                return !(point != null &&
                                        (point.equalsIgnoreCase("columnType") ||
                                                point.equalsIgnoreCase("ellipsis")));
                            })
                            .peek(map -> {
                                // 移除 columnType 和 ellipsis 字段本身
                                map.remove("columnType");
                                map.remove("ellipsis");
                            })
                            .collect(Collectors.toList())
            );
        }
    }

    /**
     * 为指定的BaseDataVO中的fieldData设置disPlay字段
     *
     * @param baseDataVO 数据点对象
     * @param pointIds   需要设置为不显示的测点ID列表
     */
    private void setDisPlayField(BaseDataVO baseDataVO, List<String> pointIds) {
        if (baseDataVO != null && baseDataVO.getFieldData() != null) {
            baseDataVO.getFieldData().forEach(map -> {
                String id = map.get("id");
                if (pointIds.contains(id)) {
                    map.put("isDisplay", Boolean.TRUE.toString().toUpperCase());
                } else {
                    map.put("isDisplay", Boolean.FALSE.toString().toUpperCase());
                }
            });
        }
    }


    /**
     * 查询自定义测点
     *
     * @return 结果
     */
    @Override
    public PointsVO customPoints(PointsFindDTO dto) {
        Long userId = SecurityUtils.getUserId();
        String key = "points:" + dto.getCustom() + ":" + dto.getAppId() + ":" + userId;
        Object obj = redisTemplate.opsForList().index(key, -1);

        PointsVO points = null;
        if (obj != null) {
            if (obj instanceof PointsVO) {
                points = (PointsVO) obj;
            } else {
                try {
                    String jsonStr = JSON.toJSONString(obj);
                    points = JSON.parseObject(jsonStr, PointsVO.class);
                } catch (Exception e) {
                    log.warn("Redis数据解析失败，清空缓存: key={}, error={}", key, e.getMessage());
                    redisTemplate.delete(key);
                    points = null;
                }
            }
        }

        if (points == null || isPointsEmpty(points)) {
            PointsFindDTO pointsFindDTO = new PointsFindDTO();
            pointsFindDTO.setAppId(dto.getAppId());
            pointsFindDTO.setCustom(dto.getCustom());
            PointsVO allPoints = findPoints(pointsFindDTO);
            restoreColumnTypeAndEllipsis(allPoints);
            internationalizePointNames(allPoints);
            return allPoints;
        }

        restoreColumnTypeAndEllipsis(points);
        internationalizePointNames(points);
        return points;
    }

    private boolean isPointsEmpty(PointsVO points) {
        if (points == null) {
            return true;
        }

        // 只要任一 BaseDataVO 有 fieldData 数据，就返回 false（非空）
        return Stream.of(
                        points.getAccountPoints(),
                        points.getBaseDataPoints(),
                        points.getInteractionDataPoints(),
                        points.getRecommendDataPoints(),
                        points.getPlatformDataPoints(),
                        points.getWorkDataPoints(),
                        points.getAssociationDataPoints(),
                        points.getPublicSentimentDataPoints()
                )
                .noneMatch(baseDataVO -> baseDataVO != null &&
                        baseDataVO.getFieldData() != null &&
                        !baseDataVO.getFieldData().isEmpty());
    }


    /**
     * 国际化处理测点名称
     */
    private void internationalizePointNames(PointsVO pointsVO) {
        if (pointsVO == null) return;

        // 获取当前语言环境
        Locale currentLocale = LocaleContextHolder.getLocale();

        log.info("当前语言环境：{}", currentLocale);

        internationalizeSingleDataVO(pointsVO.getAccountPoints(), currentLocale, pointsVO);
        internationalizeSingleDataVO(pointsVO.getBaseDataPoints(), currentLocale, pointsVO);
        internationalizeSingleDataVO(pointsVO.getInteractionDataPoints(), currentLocale, pointsVO);
        internationalizeSingleDataVO(pointsVO.getRecommendDataPoints(), currentLocale, pointsVO);
        internationalizeSingleDataVO(pointsVO.getPlatformDataPoints(), currentLocale, pointsVO);
        internationalizeSingleDataVO(pointsVO.getWorkDataPoints(), currentLocale, pointsVO);
        internationalizeSingleDataVO(pointsVO.getPublicSentimentDataPoints(), currentLocale, pointsVO);
        internationalizeSingleDataVO(pointsVO.getAssociationDataPoints(), currentLocale, pointsVO);
    }

    /**
     * 国际化处理单个 BaseDataVO 中的测点名称
     */
    private void internationalizeSingleDataVO(BaseDataVO baseDataVO, Locale locale, PointsVO pointsVO) {
        if (baseDataVO == null) return;

        String fieldKey = null;
        if (baseDataVO == pointsVO.getAccountPoints()) {
            fieldKey = "field.account_info"; // 固定 key
        } else if (baseDataVO == pointsVO.getBaseDataPoints()) {
            fieldKey = "field.basic_data";
        } else if (baseDataVO == pointsVO.getInteractionDataPoints()) {
            fieldKey = "field.interaction_data";
        } else if (baseDataVO == pointsVO.getRecommendDataPoints()) {
            fieldKey = "field.recommendation_data";
        } else if (baseDataVO == pointsVO.getPlatformDataPoints()) {
            fieldKey = "field.platform_data";
        } else if (baseDataVO == pointsVO.getWorkDataPoints()) {
            fieldKey = "field.work_data";
        } else if (baseDataVO == pointsVO.getPublicSentimentDataPoints()) {
            fieldKey = "field.public_sentiment_data";
        } else if (baseDataVO == pointsVO.getAssociationDataPoints()) {
            fieldKey = "field.association_data";
        }

        if (fieldKey != null) {
            String localizedField = getMessage(fieldKey, new Object[]{}, baseDataVO.getField(), locale);
            baseDataVO.setField(localizedField);
        }

        if (baseDataVO.getFieldData() != null) {
            for (Map<String, String> fieldData : baseDataVO.getFieldData()) {
                String point = fieldData.get("point");
                if (StrUtil.isNotBlank(point)) {
                    String localizedMessageKey = "point." + point;
                    String originalName = fieldData.get("name");
                    String localizedValue = getMessage(localizedMessageKey, new Object[]{}, originalName, locale);
                    fieldData.put("name", localizedValue);
                }
            }
        }
    }


    /**
     * 获取国际化消息
     */
    private String getMessage(String key, Object[] args, String defaultMessage, Locale locale) {
        try {
            return messageSource.getMessage(key, args, defaultMessage, locale);
        } catch (Exception e) {
            // 如果找不到对应的国际化消息，返回默认值
            return defaultMessage;
        }
    }


    /**
     * 恢复 BaseDataVO 中的 columnType 和 ellipsis 字段
     */
    private void restoreColumnTypeAndEllipsis(PointsVO pointsVO) {
        if (pointsVO == null) return;

        restoreSingleDataVO(pointsVO.getAccountPoints());
        restoreSingleDataVO(pointsVO.getBaseDataPoints());
        restoreSingleDataVO(pointsVO.getInteractionDataPoints());
        restoreSingleDataVO(pointsVO.getRecommendDataPoints());
        restoreSingleDataVO(pointsVO.getPlatformDataPoints());
        restoreSingleDataVO(pointsVO.getWorkDataPoints());
        restoreSingleDataVO(pointsVO.getPublicSentimentDataPoints());
        restoreSingleDataVO(pointsVO.getAssociationDataPoints());
    }

    /**
     * 恢复单个 BaseDataVO 中的 columnType 和 ellipsis 字段
     */
    private void restoreSingleDataVO(BaseDataVO baseDataVO) {
        if (baseDataVO == null || baseDataVO.getFieldData() == null) return;

        // 重新查询原始测点数据以获取 columnType 和 ellipsis 信息
        List<MeasurePoint> originalPoints = measurePointRepository.list();
        Map<Long, MeasurePoint> pointMap = originalPoints.stream()
                .collect(Collectors.toMap(MeasurePoint::getId, mp -> mp));

        for (Map<String, String> fieldData : baseDataVO.getFieldData()) {
            String idStr = fieldData.get("id");
            if (idStr != null) {
                try {
                    Long id = Long.valueOf(idStr);
                    MeasurePoint originalPoint = pointMap.get(id);
                    if (originalPoint != null) {
                        fieldData.put("columnType", originalPoint.getColumnType());
                        fieldData.put("ellipsis", originalPoint.getEllipsis());
                        fieldData.put("isSort", originalPoint.getIsSort());
                    }
                } catch (NumberFormatException e) {
                    String message = messageSource.getMessage("invalid.point.id",
                            null, "无效的测点ID", LocaleContextHolder.getLocale());
                    throw new BusinessException(message);
                }
            }
        }
    }


    private void setAccountDataIfExists(PointsVO pointsVO, Map<String, List<Map<String, String>>> resultMap, AccountPointsDataEnum dataEnum) {
        List<Map<String, String>> dataList = resultMap.getOrDefault(dataEnum.toString(), new ArrayList<>());
        // 排序
        dataList.sort(Comparator.comparingInt(map -> Integer.parseInt(map.get("order"))));

        if (!dataList.isEmpty()) {
            BaseDataVO baseDataVO = new BaseDataVO();
            baseDataVO.setFieldData(dataList);

            // 使用国际化键获取本地化字段标题
            Locale currentLocale = LocaleContextHolder.getLocale();
            String localizedField = getMessage(dataEnum.getI18nKey(), new Object[]{}, dataEnum.getContent(), currentLocale);
            baseDataVO.setField(localizedField);

            switch (dataEnum) {
                case ACCOUNTDATA:
                    pointsVO.setAccountPoints(baseDataVO);
                    baseDataVO.setSort(1);
                    break;
                case BASEDATA:
                    pointsVO.setBaseDataPoints(baseDataVO);
                    baseDataVO.setSort(2);
                    break;
                case INTERACTIVITYDATA:
                    pointsVO.setInteractionDataPoints(baseDataVO);
                    baseDataVO.setSort(3);
                    break;
                case RECOMMENDDATA:
                    pointsVO.setRecommendDataPoints(baseDataVO);
                    baseDataVO.setSort(4);
                    break;
                case PLATFORMDATA:
                    pointsVO.setPlatformDataPoints(baseDataVO);
                    baseDataVO.setSort(5);
                    break;
                default:
                    break;
            }
        }
    }

    private void setAssociationDataIfExists(PointsVO pointsVO, Map<String, List<Map<String, String>>> resultMap,
                                            AssociationPointsDataEnum dataEnum) {
        List<Map<String, String>> dataList = resultMap.getOrDefault(dataEnum.toString(), new ArrayList<>());
        // 排序
        dataList.sort(Comparator.comparingInt(map -> Integer.parseInt(map.get("order"))));

        if (!dataList.isEmpty()) {
            BaseDataVO baseDataVO = new BaseDataVO();
            baseDataVO.setFieldData(dataList);

            // 使用国际化键获取本地化字段标题
            Locale currentLocale = LocaleContextHolder.getLocale();
            String localizedField = getMessage(dataEnum.getI18nKey(), new Object[]{}, dataEnum.getContent(), currentLocale);
            baseDataVO.setField(localizedField);

            switch (dataEnum) {
                case ASSOCIATION_DATA:
                    pointsVO.setAssociationDataPoints(baseDataVO);
                    baseDataVO.setSort(2);
                    break;
                case PUBLIC_SENTIMENT_DATA:
                    pointsVO.setPublicSentimentDataPoints(baseDataVO);
                    baseDataVO.setSort(3);
                    break;
                case ACCOUNT_DATA:
                    pointsVO.setAccountPoints(baseDataVO);
                    baseDataVO.setSort(1);
                    break;
                default:
                    break;
            }
        }
    }

    private void setHotPostDataIfExists(PointsVO pointsVO, Map<String, List<Map<String, String>>> resultMap, HotPostPointsDataEnum dataEnum) {
        List<Map<String, String>> dataList = resultMap.getOrDefault(dataEnum.toString(), new ArrayList<>());
        // 排序
        dataList.sort(Comparator.comparingInt(map -> Integer.parseInt(map.get("order"))));

        if (!dataList.isEmpty()) {
            BaseDataVO baseDataVO = new BaseDataVO();
            baseDataVO.setFieldData(dataList);
            baseDataVO.setField(dataEnum.getContent());

            switch (dataEnum) {
                case ACCOUNTDATA:
                    pointsVO.setAccountPoints(baseDataVO);
                    baseDataVO.setSort(1);
                    break;
                case WORKDATA:
                    pointsVO.setWorkDataPoints(baseDataVO);
                    baseDataVO.setSort(2);
                    break;
                case BASEDATA:
                    pointsVO.setBaseDataPoints(baseDataVO);
                    baseDataVO.setSort(3);
                    break;
                case INTERACTIVITYDATA:
                    pointsVO.setInteractionDataPoints(baseDataVO);
                    baseDataVO.setSort(4);
                    break;
                case RECOMMENDDATA:
                    pointsVO.setRecommendDataPoints(baseDataVO);
                    baseDataVO.setSort(5);
                    break;
                default:
                    break;
            }
        }
    }


}

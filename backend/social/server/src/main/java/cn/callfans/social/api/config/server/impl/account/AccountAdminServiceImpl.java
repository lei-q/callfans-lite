package cn.callfans.social.api.config.server.impl.account;

import cn.callfans.social.api.config.server.impl.dispatch.DeviceStatusService;
import cn.callfans.commons.aspectj.DataScopeParams;
import cn.callfans.commons.config.DB;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.utils.EmptyUtil;
import cn.callfans.commons.utils.SecurityUtils;
import cn.callfans.mobile.api.service.notice.INoticeCenterService;
import cn.callfans.mobile.api.service.notice.param.NoticeReportParam;
import org.springframework.beans.factory.ObjectProvider;
import cn.callfans.commons.utils.bean.PropertyUtils;
import cn.callfans.framework.cache.RedisUtil;
import cn.callfans.framework.job.CallfansJobService;
import cn.callfans.mobile.api.constants.CloudCacheJobKeyUtil;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.mobile.api.service.device.dto.DeviceNodeArmInfoDTO;
import cn.callfans.mobile.api.service.device.dto.PageMobileDeviceDTO;
import cn.callfans.social.api.config.api.dataobject.BaseDTO;
import cn.callfans.social.api.config.api.dto.account.*;
import cn.callfans.social.api.config.api.dto.forest.body.JobResultBody;
import cn.callfans.social.api.config.api.dto.forest.body.MobileLoginBody;
import cn.callfans.social.api.config.api.dto.forest.body.RunJobBody;
import cn.callfans.social.api.config.api.dto.network.MobileNetworkUnbindDTO;
import cn.callfans.social.api.config.api.dto.sms.SmsDTO;
import cn.callfans.social.api.config.api.entities.*;
import cn.callfans.social.api.config.api.enums.*;
import cn.callfans.social.api.config.api.repository.*;
import cn.callfans.social.api.config.api.service.IDynamicFormService;
import cn.callfans.social.api.config.api.service.ISystemPlanRelService;
import cn.callfans.social.api.config.api.service.account.AccountAdminService;
import cn.callfans.social.api.config.api.service.datacenter.DataCenterCoreService;
import cn.callfans.social.api.config.api.service.network.NetworkService;
import cn.callfans.social.api.config.api.vo.AccountGroupVO;
import cn.callfans.social.api.config.api.vo.AccountTagVO;
import cn.callfans.social.api.config.api.vo.AccountVO;
import cn.callfans.social.api.config.api.vo.account.*;
import cn.callfans.social.api.config.server.event.AccountCollectionSwitchEvent;
import cn.callfans.social.api.config.server.event.DeviceAccountUnboundEvent;
import cn.callfans.social.api.config.server.forest.RpaClient;
import cn.callfans.social.api.config.server.forest.vo.rpa.AccountInfoVo;
import cn.callfans.social.api.config.server.forest.vo.rpa.JobResultVo;
import cn.callfans.social.api.config.server.forest.vo.rpa.RunProcessVo;
import cn.callfans.social.api.config.server.listener.excel.model.AccountLoginErrorModel;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.NumberUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.RandomUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.alibaba.excel.EasyExcel;
import com.alibaba.excel.ExcelWriter;
import com.alibaba.excel.write.metadata.WriteSheet;
import com.alibaba.fastjson.JSON;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.gy.queue.DelayQueue;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.net.URI;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

import static cn.callfans.social.api.config.api.utils.RedisKeyUtils.CURRENT_ACTIVE_TASK_LOCK;

@Service
@DS(DB.CS)
public class AccountAdminServiceImpl implements AccountAdminService {

    private static final Logger log = LoggerFactory.getLogger(AccountAdminServiceImpl.class);

    /**
     * 登录作业下发给 RPA 的二次验证密钥变量名。
     * <p>
     * 跨系统契约，改名需与 RPA 脚本同步发布；历史名 {@code twofa} 已与 RPA 读取的名字不一致。
     */
    static final String RPA_2FA_VAR_NAME = "two_fa_secret";

    /**
     * 登录作业下发给 RPA 的回调地址变量名。
     * <p>
     * RPA 平台无 token，登录结束后按该地址匿名回调 {@link #LOGIN_CALLBACK_PATH} 回传终态。
     */
    static final String RPA_CALLBACK_VAR_NAME = "callback_url";

    /**
     * 登录状态回调接口路径（与 {@code AccountController} 上的映射保持一致）。
     */
    static final String LOGIN_CALLBACK_PATH = "/social/account/login/callback";

    /**
     * 回调未携带失败原因时的默认文案，与轮询链路保持一致。
     */
    static final String DEFAULT_LOGIN_FAILED_REASON = "RPA登录脚本执行失败";

    /**
     * {@code social_account.failed_reason} 列宽。
     */
    private static final int FAILED_REASON_MAX_LEN = 100;

    /**
     * 平台对 RPA 暴露的回调基地址（如 {@code https://nginx-web} 或 {@code http://admin:13200}）。
     * <p>
     * 为空时不下发 {@code callback_url} 变量，登录链路退回纯轮询，与引入回调前一致。
     */
    @Value("${callfans.callback.base-url:}")
    private String callbackBaseUrl;

    /**
     * RPA 任务日志地址前缀（形如 {@code https://nginx-web/mobile_web/tasklog?task_id=}）。
     * <p>
     * 仅在「未显式配置回调地址 + 没有 HTTP 请求上下文」时，取其协议+主机作为回调基地址兜底。
     */
    @Value("${callfans.rpa.logUrl:}")
    private String rpaLogUrl;

    /**
     * 轮询兜底的总次数（每次间隔 10s）。默认 180 次 ≈ 30 分钟；RPA 支持回调时通常由回调提前落终态。
     */
    @Value("${callfans.account.login.poll-max-retry:180}")
    private int pollMaxRetry;

    @Resource
    private AccountRepository accountRepository;
    /**
     * 应用功能（social_app_form）：批量登录按「登录」业务场景匹配登录脚本
     */
    @Resource
    private IDynamicFormService dynamicFormService;

    @Resource
    private ObjectProvider<INoticeCenterService> noticeCenterServiceProvider;
    @Resource
    private SmsRepository smsRepository;
    @Resource
    private RpaClient rpaClient;
    @Resource
    private RedisTemplate<String, Object> redisTemplate;
    @Value("${callfans.error.file_path}")
    private String FAIL_FILE_PATH;
    @Resource
    private MobileSuiteRepository suiteRepository;

    @Resource
    private MeasurePointDataRepository measurePointDataRepository;
    @Resource
    private ApplicationManagementRepository applicationManagement;

    @Resource
    private UserAccountRepository userAccountRepository;

    @Resource
    private AccountTagRepository accountTagRepository;

    @Resource
    private RedisUtil redisUtil;
    /**
     * 异步队列
     */
    private final DelayQueue<String> delayAsynQueue = new DelayQueue<>(1024, false);
    /**
     * 阻塞队列
     */
    private final DelayQueue<String> delayQueue = new DelayQueue<>(1024, true);
    @Qualifier("messageSource")
    @Autowired
    private MessageSource messageSource;
    @Resource
    private DataCenterCoreService dataCenterCoreService;

    @Resource
    private MobileNetworkAssRepository mobileNetworkAssRepository;

    @Resource
    private MobileNetworkRepository mobileNetworkRepository;

    @Resource
    private IMobileDeviceService mobileDeviceService;

    @Resource
    private SystemPlanRelRepository planRelRepository;
    @Resource
    private ISystemPlanRelService iSystemPlanRelService;

    @Resource
    private NetworkService networkService;

    @Resource
    private SystemTaskScheduleRepository taskScheduleRepository;

    @Resource
    private CallfansJobService callfansJobService;

    @Resource
    private AccountSuiteRepository accountSuiteRepository;

    @Resource
    private MeasureHotPostDataRepository measureHotPostDataRepository;
    @Resource
    private ApplicationEventPublisher eventPublisher;

    @Resource
    private AccountTagOrgRepository accountTagOrgRepository;

    @Resource
    private DispatchDevicePoolRepository dispatchDevicePoolRepository;

    @Resource
    private DeviceStatusService deviceStatusService;

    /**
     * 设备地区文案：兼容旧数据中文（国内/国外）与枚举值（CN/OVERSEAS）。
     */
    private String localizeDeviceArea(String armArea) {
        if (StrUtil.isBlank(armArea)) {
            return armArea;
        }
        String value = armArea.trim().toLowerCase();
        String key = null;
        if ("cn".equals(value) || value.contains("国内") || value.contains("china")) {
            key = "device.area.china";
        } else if ("overseas".equals(value) || value.contains("国外") || value.contains("海外")
                || value.contains("oversea") || value.contains("abroad")) {
            key = "device.area.foreign";
        }
        return key == null ? armArea : messageSource.getMessage(key, null, armArea, LocaleContextHolder.getLocale());
    }

    @Override
    public String accountUpload(AccountDTO accountDTO) {

        accountRepository.save(accountDTO.toEntity());

        return "";

    }

    @Override
    public IPage<AccountVO> accountList(AccountQueryDTO accountQueryDTO) {
        // 获取
        List<Long> accountsBySuiteId = new ArrayList<>();
        if (CollUtil.isNotEmpty(accountQueryDTO.getSuiteIds())) {
            accountsBySuiteId.addAll(suiteRepository.getAccountsBySuiteIds(accountQueryDTO.getSuiteIds()));
            if (accountsBySuiteId.isEmpty()) return new Page<>();
        }
        // 设备 ID 集合查询:任一设备命中即保留该账号,直接走 social_account.device_id IN (...) 即可。
        // 传了 deviceIds 但不希望混入"无设备"账号时,由前端自行取舍;此处不强制短路。
        boolean deviceIdFilter = CollUtil.isNotEmpty(accountQueryDTO.getDeviceIds());
//        Map<String, String> params = (Map<String, String>) ReflectUtil.getFieldValue(accountQueryDTO, DataScopeAspect.PARAMS);
//        if (CollUtil.isEmpty(params)) {
//            params = new HashMap<>();
//        }

        List<ApplicationManagement> applicationManagements = List.of();
        if (Objects.nonNull(accountQueryDTO.getAppIds())) {
            applicationManagements = applicationManagement.list(Wrappers.lambdaQuery(ApplicationManagement.class)
                    .eq(ApplicationManagement::getApplicationStatus, 0)
                    .in(ApplicationManagement::getId, accountQueryDTO.getAppIds()));
        } else {
            // 如果没有指定 appIds，查询所有启用状态的应用
            applicationManagements = applicationManagement.list(Wrappers.lambdaQuery(ApplicationManagement.class)
                    .eq(ApplicationManagement::getApplicationStatus, 0));
        }

        List<Long> enableAppIds = new ArrayList<>();
        if (CollUtil.isNotEmpty(applicationManagements)) {
            enableAppIds.addAll(applicationManagements.stream().map(ApplicationManagement::getId).toList());
        }

        // 账号 ID 集合查询:前端为防 JS 长整数丢精度以字符串数组提交,此处转 Long 拼条件
        List<Long> accountIdList = CollUtil.isEmpty(accountQueryDTO.getAccountIds())
                ? List.of()
                : accountQueryDTO.getAccountIds().stream()
                        .map(Long::parseLong)
                        .toList();

        LambdaQueryWrapper<Account> queryWrapper = Wrappers.lambdaQuery(Account.class)
                .eq(Objects.nonNull(accountQueryDTO.getId()), Account::getId, accountQueryDTO.getId())
                .like(StrUtil.isNotBlank(accountQueryDTO.getAppAccount()), Account::getAppAccount, accountQueryDTO.getAppAccount())
                .eq(StrUtil.isNotBlank(accountQueryDTO.getAppId()), Account::getAppId, accountQueryDTO.getAppId())
                .eq(Objects.nonNull(accountQueryDTO.getLoginStatus()), Account::getLoginStatus, accountQueryDTO.getLoginStatus())
                .eq(StrUtil.isNotBlank(accountQueryDTO.getEmailAddr()), Account::getEmailAddr, accountQueryDTO.getEmailAddr())
                .in(CollUtil.isNotEmpty(enableAppIds), Account::getAppId, enableAppIds)
                .in(!accountsBySuiteId.isEmpty(), Account::getId, accountsBySuiteId)
                .in(deviceIdFilter, Account::getDeviceId, accountQueryDTO.getDeviceIds())
                .in(CollUtil.isNotEmpty(accountIdList), Account::getId, accountIdList)
                // 设备 IP 搜索:只匹配设备 IP 与设备别名;
                // 不再匹配 device_idx(设备序号 con_idx-device_no-arm_idx),
                // 该列内嵌全局裸编号 device_no,按裸数字搜会误命中一批无关账号。
                .and(StrUtil.isNotBlank(accountQueryDTO.getDeviceIp()),
                        i -> i.like(Account::getDeviceIp, accountQueryDTO.getDeviceIp())
                                .or().like(Account::getDeviceAliases, accountQueryDTO.getDeviceIp()))
                .and(StrUtil.isNotBlank(accountQueryDTO.getAccountName()),
                        i -> i.like(Account::getNickName, accountQueryDTO.getAccountName())
                                .or().like(Account::getAppAccount, accountQueryDTO.getAccountName())
                                .or().like(Account::getRemark, accountQueryDTO.getAccountName())
                                .or().like(Account::getEmailAddr, accountQueryDTO.getAccountName()));

        // 处理排序条件
        if (Objects.nonNull(accountQueryDTO.getSortType())) {
            if (AccountSortTypeEnum.RISK.equals(accountQueryDTO.getSortType())) {
                // 按风险排序：低风险 (LOW) -> 高风险 (HIGH) -> 已禁用 (DISABLE) -> 未使用 (UNUSED/NONE)
                // 黄色：低风险 —— 环境变动
                // 红色：高风险 —— 平台限流
                // 黑色：已禁用 —— 平台封禁
                queryWrapper.last("ORDER BY CASE risk_level " +
                        "WHEN 'UNUSED' THEN 1 " +
                        "WHEN 'NONE' THEN 2 " +
                        "WHEN 'LOW' THEN 3 " +
                        "WHEN 'HIGH' THEN 4 " +
                        "WHEN 'DISABLE' THEN 5 " +
                        "ELSE 6 END ASC, create_time DESC");
            } else if (AccountSortTypeEnum.TIME.equals(accountQueryDTO.getSortType())) {
                // 按录入时间排序（新录入的先显示）
                queryWrapper.orderByDesc(Account::getCreateTime);
            }
        } else {
            // 默认排序：按 ID 降序
            queryWrapper.orderByDesc(Account::getId);
        }

        // 根据 fansMagnitude 添加条件
        if (Objects.nonNull(accountQueryDTO.getFansMagnitude())) {
            FansMagnitudeEnum fansMagnitude = accountQueryDTO.getFansMagnitude();
            switch (fansMagnitude) {
                case LT_1000:
                    queryWrapper.apply(
                            "(exists (select 1 from social_measure_point_data d where d.account_id = social_account.id and d.point = 'fans' " +
                                    "and (select point_value from social_measure_point_data where account_id = d.account_id and point = 'fans' " +
                                    "order by statistical_date desc limit 1) < 1000) " +
                                    "OR social_account.total_fans = 0)"
                    );
                    break;
                case RANGE_1000_5K:
                    queryWrapper.apply(
                            "exists (select 1 from (select * from social_measure_point_data d where d.account_id = social_account.id and d.point = 'fans' order by d.statistical_date desc limit 1) t where t.point_value >= 1000 and t.point_value < 5000)"
                    );
                    break;
                case RANGE_5K_10K:
                    queryWrapper.apply(
                            "exists (select 1 from (select * from social_measure_point_data d where d.account_id = social_account.id and d.point = 'fans' order by d.statistical_date desc limit 1) t where t.point_value >= 5000 and t.point_value < 10000)"
                    );
                    break;
                case RANGE_10K_50K:
                    queryWrapper.apply(
                            "exists (select 1 from (select * from social_measure_point_data d where d.account_id = social_account.id and d.point = 'fans' order by d.statistical_date desc limit 1) t where t.point_value >= 10000 and t.point_value < 50000)"
                    );
                    break;
                case RANGE_50K_100K:
                    queryWrapper.apply(
                            "exists (select 1 from (select * from social_measure_point_data d where d.account_id = social_account.id and d.point = 'fans' order by d.statistical_date desc limit 1) t where t.point_value >= 50000 and t.point_value < 100000)"
                    );
                    break;
                case RANGE_100K_500K:
                    queryWrapper.apply(
                            "exists (select 1 from (select * from social_measure_point_data d where d.account_id = social_account.id and d.point = 'fans' order by d.statistical_date desc limit 1) t where t.point_value >= 100000 and t.point_value < 500000)"
                    );
                    break;
                case RANGE_500K_1M:
                    queryWrapper.apply(
                            "exists (select 1 from (select * from social_measure_point_data d where d.account_id = social_account.id and d.point = 'fans' order by d.statistical_date desc limit 1) t where t.point_value >= 500000 and t.point_value < 1000000)"
                    );
                    break;
                case GT_1M:
                    queryWrapper.apply(
                            "exists (select 1 from (select * from social_measure_point_data d where d.account_id = social_account.id and d.point = 'fans' order by d.statistical_date desc limit 1) t where t.point_value >= 1000000)"
                    );
                    break;
                default:
                    log.warn("未知的粉丝数量区间：{}", fansMagnitude);
                    break;
            }
        }

        Long userId = SecurityUtils.getUserId();
        if (!SecurityUtils.isAdmin(userId)) {
            // 获取用户绑定的账号 ID 列表
            List<Long> userAccountIds = userAccountRepository.list(new LambdaQueryWrapper<UserAccount>()
                            .eq(UserAccount::getUserId, userId))
                    .stream()
                    .map(UserAccount::getAccountId)
                    .toList();

            // 拼接权限条件：创建者是自己 或者 账号属于用户绑定的账号列表
            queryWrapper.and(wrapper -> wrapper
                    .eq(Account::getCreatorId, userId.toString())
                    .or()
                    .in(!userAccountIds.isEmpty(), Account::getId, userAccountIds));
        }

        IPage<AccountVO> accountVOIPage = accountRepository.pageList(accountQueryDTO, queryWrapper,
                account -> JSONUtil.toBean(JSONUtil.parseObj(account), AccountVO.class));

        accountVOIPage.getRecords().forEach(record -> {

            // 获取账号标签（从关联表查询）
            List<AccountTagOrg> accountTagOrgs = accountTagOrgRepository.list(
                    new LambdaQueryWrapper<AccountTagOrg>()
                            .eq(AccountTagOrg::getAccountId, record.getId()));
            if (CollUtil.isNotEmpty(accountTagOrgs)) {
                List<AccountTagVO> accountTagVOS = accountTagOrgs.stream().map(tagOrg -> {
                    AccountTagVO accountTagVO = new AccountTagVO();
                    accountTagVO.setTagName(tagOrg.getTagName());
                    accountTagVO.setTagId(tagOrg.getTagId().toString());
                    return accountTagVO;
                }).toList();
                record.setTags(accountTagVOS);
            }

            // 一个账号可属于多个分组，这里返回全部分组
            List<MobileSuite> suites = suiteRepository.getSuitesByAccId(Long.valueOf(record.getAccountId()));
            if (CollUtil.isNotEmpty(suites)) {
                record.setSuiteId(suites.stream().map(suite -> String.valueOf(suite.getId())).toList());
                record.setSuiteName(suites.stream().map(MobileSuite::getSuiteName)
                        .filter(Objects::nonNull).toList());
            }
            // 设备分组信息（设备状态）
            MobileSuiteOrg deviceSuiteOrg = suiteRepository.getDeviceSuiteOrgByDeviceId(record.getDeviceId());
            if (Objects.nonNull(deviceSuiteOrg) && Objects.nonNull(deviceSuiteOrg.getDeviceState())) {
                record.setDeviceStatus(deviceSuiteOrg.getDeviceState().name());
            }
            if (StrUtil.isBlank(record.getNickName())) {
                record.setNickName(record.getNickName());
            }
            if (StrUtil.isNotBlank(record.getDeviceIp())) {
                if ("UNUSE".equals(record.getDeviceIp())) {
                    record.setDeviceIp("-");
                }
            }
            if (StrUtil.isNotBlank(record.getDeviceId())) {
                if ("UNUSE".equals(record.getDeviceId())) {
                    record.setDeviceId("-");
                }
            }
//            String accountActiveKey = CURRENT_ACTIVE_KEY.concat(record.getAccountId());
            String riskLevelContent = record.getRiskLevel();
            record.setRiskLevelEnum(riskLevelContent);
            for (RiskLevel riskLevel : RiskLevel.values()) {
                if (riskLevelContent.equals(riskLevel.toString())) {
                    String localizedRiskLevel = messageSource.getMessage(
                            riskLevel.getContent(),
                            null,
                            riskLevel.getContent(),
                            LocaleContextHolder.getLocale()
                    );
                    record.setRiskLevel(localizedRiskLevel);
                    break;
                }
            }
            LoginStatusEnum loginStatus = record.getLoginStatus();
            if (ObjectUtil.isNotEmpty(loginStatus)) {
                try {
                    LoginStatusEnum loginStatusEnum = LoginStatusEnum.valueOf(loginStatus.getName());
                    String localizedLoginStatus = messageSource.getMessage(
                            loginStatusEnum.getContent(),
                            null,
                            loginStatusEnum.getContent(),
                            LocaleContextHolder.getLocale()
                    );
                    record.setLoginStatusName(localizedLoginStatus);
                } catch (IllegalArgumentException e) {
                    log.warn("未知的登录状态：{}", loginStatus);
                    record.setLoginStatusName(loginStatus.getName());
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

            // 查询代理
            MobileNetworkAssociation mobileNetworkAssociation = mobileNetworkAssRepository.getService().getOne(new LambdaQueryWrapper<MobileNetworkAssociation>().eq(MobileNetworkAssociation::getPhoneId, record.getDeviceId()));
            if (Objects.nonNull(mobileNetworkAssociation)) {
                MobileNetwork mobileNetwork = mobileNetworkRepository.getService().getOne(new LambdaQueryWrapper<MobileNetwork>()
                        .eq(MobileNetwork::getId, mobileNetworkAssociation.getNetworkId())
                        .eq(MobileNetwork::getOperationStatus, Boolean.TRUE.toString()));
                if (Objects.nonNull(mobileNetwork)) {
                    record.setNetworkLink(mobileNetwork.getNetworkLink());
                    record.setProxyIp(mobileNetwork.getIp());
                }
            }

            // 查询最新的数据
            List<MeasurePointData> measurePointDatum = measurePointDataRepository.list(new LambdaQueryWrapper<MeasurePointData>()
                    .eq(MeasurePointData::getAccountId, record.getAccountId())
                    .orderByDesc(MeasurePointData::getStatisticalDate));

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
            List<MeasurePointData> lastMeasurePointData = accountToPointDataMap.values().stream()
                    .flatMap(map -> map.values().stream())
                    .toList();
            List<AccountGroupVO> accountGroupVOS = dataCenterCoreService.listAccountGroupById(record.getAccountId());
            if (CollUtil.isNotEmpty(accountGroupVOS)) {
                record.setGroupName(new ArrayList<>());
                accountGroupVOS.forEach(
                        accountGroupVO -> record.getGroupName().add(accountGroupVO.getGroupName() + "(" + accountGroupVO.getGroupMemberCount() + ")")
                );
            }
            if (EmptyUtil.isNotNullOrEmpty(lastMeasurePointData)) {
                // 处理测点数据
                for (MeasurePointData measurePointData : lastMeasurePointData) {
                    if (measurePointData.getPoint().equals("comments") && measurePointData.getAccountId().toString().equals(record.getAccountId())) {
                        record.setTotalComments(measurePointData.getPointValue());
                    }
                    if (measurePointData.getPoint().equals("fans") && measurePointData.getAccountId().toString().equals(record.getAccountId())) {
                        record.setTotalFans(measurePointData.getPointValue());
                    }
                    if (measurePointData.getPoint().equals("posts") && measurePointData.getAccountId().toString().equals(record.getAccountId())) {
                        record.setTotalPost(measurePointData.getPointValue());
                    }
                    if (measurePointData.getPoint().equals("flowing") && measurePointData.getAccountId().toString().equals(record.getAccountId())) {
                        record.setTotalFollowers(measurePointData.getPointValue());
                    }
                }
            }

            // 获取应用logo
            ApplicationManagement management = applicationManagement.getById(record.getAppId());
            if (management != null) {
                record.setLogoPath(management.getLogoPath());
            }

            // 账号颜色 黄色：低风险 —— 环境变动
            //红色：高风险 —— 平台限流
            //黑色：已禁用 —— 平台封禁
            if (RiskLevel.DISABLE.name().equals(record.getRiskLevelEnum())) {
                record.setColor("black");
            } else if (RiskLevel.LOW.name().equals(record.getRiskLevelEnum())) {
                record.setColor("yellow");
            } else if (RiskLevel.HIGH.name().equals(record.getRiskLevelEnum())) {
                record.setColor("red");
            } else if (RiskLevel.NONE.name().equals(record.getRiskLevelEnum())) {
                record.setColor("green");
            } else if (RiskLevel.UNUSED.name().equals(record.getRiskLevelEnum())) {
                record.setColor("gray");
            }
        });

        return accountVOIPage;
    }

    @Override
    public boolean accountUpload(List<AccountDTO> dtos) {
        return accountRepository.accountUpload(dtos);
    }

    @Override
    public boolean loginAgain(Account account) {
        this.delayQueue(Collections.singletonList(BaseDTO.convert2Dto(account, AccountDTO.class)));
        log.info("rpa賬戶重新登錄任務執行中");
        return true;
    }


    /**
     * 异步丢手
     *
     * @param retry
     * @param dtos
     */
    private void asyn(int retry, List<AccountDTO> dtos, String notifyUser, String callbackBase) {
        List<String> login_succ = new ArrayList<>();
        List<AccountDTO> login_fails = new ArrayList<>();
        // 同一批内同一应用只查一次「登录」业务场景的功能脚本，避免按账号重复查库
        Map<Long, DynamicForm> loginFormCache = new HashMap<>();
        dtos.forEach(dto -> {
            RunJobBody runJobBody = new RunJobBody();
            AppTypeEnum appType = convertAppType(dto.getAppName());
            DynamicForm loginForm = findLatestLoginForm(dto.getAppId(), loginFormCache);
            String processId = resolveLoginScriptId(loginForm);
            runJobBody.setJob_name(appType.getContent().concat("设备登录作业") + RandomUtil.randomInt(0, 9999));
            runJobBody.setInterval(0);
            runJobBody.setPhones_run(Collections.singletonList(dto.getDeviceIp().concat(":5555")));
            addTwoFaVar(runJobBody, dto);
            addCallbackVar(runJobBody, callbackBase);
            RunProcessVo<AccountInfoVo> runProcess = new RunProcessVo<>();
            if (StrUtil.isBlank(processId)) {
                log.info("应用未配置登录脚本, accountId={}, appId={}, appName={}", dto.getId(), dto.getAppId(), dto.getAppName());
                runProcess.setSuccess(Boolean.FALSE);
                runProcess.setMsg("未配置登录脚本");
            } else {
                runJobBody.setProcess_id(processId);
                // YouTube 用邮箱/邮箱密码登录，其余（含新配置的应用）用账号/账号密码
                boolean emailLogin = AppTypeEnum.YOUTUBE.equals(appType);
                runJobBody.addVar(var -> var.id("").name("username").cuser("admin")
                        .scope("flow").value(emailLogin ? dto.getEmailAddr() : dto.getAppAccount())
                        .visible("yes").dataType("string").job_editable(true).exec());
                runJobBody.addVar(var -> var.id("").name("password").cuser("admin")
                        .scope("flow").value(emailLogin ? dto.getEmailPasswd() : dto.getAccountPasswd())
                        .visible("yes").dataType("string").job_editable(true).exec());
                runProcess = rpaClient.runProcess(runJobBody);
                if (runProcess.getData() != null) {
                    dto.setJobId(runProcess.getData().getJob_id());
                }
            }
            dto.setLoginStatus(LoginStatusEnum.BE_LOGIN);
            if (!runProcess.getSuccess()) {
                dto.setFailedReason(runProcess.getMsg());
                dto.setLoginStatus(LoginStatusEnum.LOGIN_FAILE);
                login_fails.add(dto);
                log.error("调用RPA作业失败，job：{}", dto.getFailedReason());
                dto.setLoginStatus(LoginStatusEnum.LOGIN_FAILE);
            }
            this.accountRepository.getService().updateById(dto.toEntity());
            // 只有成功提交作业才排轮询兜底（不支持的 app 类型 / RPA 调用失败没有 jobId，排了也只会空转）
            if (Boolean.TRUE.equals(runProcess.getSuccess())) {
                delayQueue.write("", Duration.ofMillis(10000), (item) -> extracted(item, retry, dto, login_fails, login_succ));
            }
        });

        if (!login_fails.isEmpty()) {
            SmsDTO init = smsRepository.init(notifyUser).messageDesc("登录失败：RPA执行失败").setSmsContent("【异常】本次任务存在异常登录").messageTitle("登录");
            int sn = 0;
            Map<String, List<AccountLoginErrorModel>> err = new HashMap<>();
            for (AccountDTO login_fail : login_fails) {
                AccountLoginErrorModel model = new AccountLoginErrorModel();
//                model.setNickName(login_fail.get);
                model.setAccount(login_fail.getAppAccount());
                model.setAccountPasswd(login_fail.getAccountPasswd());
                model.setEmailAddr(login_fail.getEmailAddr());
                model.setEmailPasswd(login_fail.getEmailPasswd());
//                model.setTwiceCheck(login_fail.getTwiceCheck());
                model.setAppType(login_fail.getAppName());
                model.setError(Collections.singleton(login_fail.getFailedReason()));
                sn++;
                List<AccountLoginErrorModel> accountLoginErrorModels = err.get(model.getAppType());
                if (null == accountLoginErrorModels) {
                    accountLoginErrorModels = new ArrayList<>();
                    accountLoginErrorModels.add(model);
                    err.put(model.getAppType(), accountLoginErrorModels);
                } else {
                    accountLoginErrorModels.add(model);
                    err.put(model.getAppType(), accountLoginErrorModels);
                }
            }
            String fileName = "fail_login_accounts" + System.currentTimeMillis() + ".xlsx";
            log.info("将文件写入路径：{}", FAIL_FILE_PATH + fileName);
            try (ExcelWriter writer = EasyExcel.write(FAIL_FILE_PATH + fileName, AccountLoginErrorModel.class).build()) {
                for (String s : err.keySet()) {
                    WriteSheet sheet = EasyExcel.writerSheet(s).head(AccountLoginErrorModel.class).build();
                    writer.write(err.get(s), sheet);
                }
                writer.finish();
            }
            log.info("文件生成完成：{}", fileName);
            init.setFailedFile(fileName);
            smsRepository.save(init.toEntity());
        }
        if (!login_succ.isEmpty()) {
            SmsDTO init = smsRepository.init(notifyUser).messageDesc("登录成功").setSmsContent("【正常】本次任务已全部登录成功！").messageTitle("登录");
            smsRepository.save(init.toEntity());
        }
    }

    /**
     * 下发二次验证密钥给 RPA 登录作业。
     * <p>
     * 变量名 {@code two_fa_secret} 是与 RPA 的跨系统契约：历史名 {@code twofa} 与 RPA 读取的名字对不上，
     * RPA 取到空值后需要二次验证的账号一律登录失败，且失败原因只显示通用「RPA登录脚本执行失败」。
     * <p>
     * 值取账号的 {@code twice_check}（TOTP base32 密钥）。为空/空白时统一下发空字符串，
     * 保持"变量始终存在"的行为——RPA 脚本按变量存在与否分支。
     *
     * @param runJobBody 登录作业请求
     * @param dto        账号数据
     */
    static void addTwoFaVar(RunJobBody runJobBody, AccountDTO dto) {
        String secret = StrUtil.isBlank(dto.getTwiceCheck()) ? "" : dto.getTwiceCheck();
        runJobBody.addVar(var -> var.id("").name(RPA_2FA_VAR_NAME).cuser("admin")
                .scope("flow").value(secret).visible("yes").dataType("string").job_editable(true).exec());
    }

    /**
     * 下发登录状态回调地址给 RPA 登录作业。
     * <p>
     * 基地址为空（未配置）时不下发变量，登录链路退回纯轮询，与引入回调前行为一致。
     *
     * @param runJobBody    登录作业请求
     * @param callbackBaseUrl 平台对 RPA 暴露的回调基地址
     */
    static void addCallbackVar(RunJobBody runJobBody, String callbackBaseUrl) {
        if (StrUtil.isBlank(callbackBaseUrl)) {
            return;
        }
        String base = StrUtil.removeSuffix(callbackBaseUrl.trim(), "/");
        String url = base.concat(LOGIN_CALLBACK_PATH);
        runJobBody.addVar(var -> var.id("").name(RPA_CALLBACK_VAR_NAME).cuser("admin")
                .scope("flow").value(url).visible("yes").dataType("string").job_editable(true).exec());
    }

    /**
     * 解析下发给 RPA 的回调基地址。全部可取不到时返回 {@code null}（不下发 callback_url，退回纯轮询）。
     * <p>
     * 优先级：
     * <ol>
     *     <li>显式配置 {@code callfans.callback.base-url}；</li>
     *     <li>当前登录 HTTP 请求的 {@code Origin} / {@code X-Forwarded-Proto+Host} / {@code Host}；</li>
     *     <li>{@code callfans.rpa.logUrl} 的协议+主机（该配置自带默认值，保证不配置也能下发）。</li>
     * </ol>
     *
     * @param configured 配置的回调基地址
     * @param request    触发登录的 HTTP 请求（可为 null）
     * @param rpaLogUrl  RPA 任务日志地址前缀
     */
    static String resolveCallbackBaseUrl(String configured, HttpServletRequest request, String rpaLogUrl) {
        if (StrUtil.isNotBlank(configured)) {
            return StrUtil.removeSuffix(configured.trim(), "/");
        }
        String fromRequest = callbackBaseUrlFromRequest(request);
        if (StrUtil.isNotBlank(fromRequest)) {
            return fromRequest;
        }
        return originOfUrl(rpaLogUrl);
    }

    /**
     * 从触发登录的请求推导回调基地址（{@code scheme://host[:port]}）。
     * <p>
     * 与仓库内飞书 OAuth 的 redirect-uri 推导同序：Origin（浏览器出站最可信）→
     * X-Forwarded-Proto + X-Forwarded-Host → Host → serverName[:serverPort]。
     */
    static String callbackBaseUrlFromRequest(HttpServletRequest request) {
        if (request == null) {
            return null;
        }
        String origin = firstHeaderValue(request.getHeader("Origin"));
        if (isHttpOrigin(origin)) {
            return StrUtil.removeSuffix(origin, "/");
        }
        String scheme = firstHeaderValue(request.getHeader("X-Forwarded-Proto"));
        if (StrUtil.isBlank(scheme)) {
            scheme = request.getScheme();
        }
        String host = firstHeaderValue(request.getHeader("X-Forwarded-Host"));
        if (StrUtil.isBlank(host)) {
            host = firstHeaderValue(request.getHeader("Host"));
        }
        if (StrUtil.isBlank(host)) {
            host = request.getServerName();
            int port = request.getServerPort();
            if (port > 0 && port != 80 && port != 443) {
                host = host + ":" + port;
            }
        }
        if (StrUtil.isBlank(scheme) || StrUtil.isBlank(host)) {
            return null;
        }
        return scheme + "://" + host;
    }

    private static String firstHeaderValue(String value) {
        if (StrUtil.isBlank(value)) {
            return null;
        }
        return value.split(",")[0].trim();
    }

    private static boolean isHttpOrigin(String origin) {
        return StrUtil.isNotBlank(origin)
                && !"null".equalsIgnoreCase(origin)
                && (StrUtil.startWithIgnoreCase(origin, "http://")
                || StrUtil.startWithIgnoreCase(origin, "https://"));
    }

    /**
     * 取 URL 的 {@code scheme://host[:port]}；解析不出返回 null。
     */
    static String originOfUrl(String url) {
        if (StrUtil.isBlank(url)) {
            return null;
        }
        try {
            URI uri = URI.create(url.trim());
            if (uri.getScheme() == null || uri.getHost() == null) {
                return null;
            }
            String origin = uri.getScheme() + "://" + uri.getHost();
            return uri.getPort() > 0 ? origin + ":" + uri.getPort() : origin;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 取当前线程的 HTTP 请求；非请求线程（或线程池异步执行）返回 null。
     */
    private static HttpServletRequest currentRequestOrNull() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes instanceof ServletRequestAttributes servletRequestAttributes) {
            return servletRequestAttributes.getRequest();
        }
        return null;
    }

    /**
     * RPA 登录作业是否仍在执行（Waiting / Running 都算）。
     * <p>
     * 进行中不能判失败：旧实现只认 Running，Waiting 会直接掉进失败分支；
     * 轮询次数用尽时也不该把仍在执行的作业写成失败（回调仍可能落终态）。
     */
    static boolean isLoginJobInProgress(String state) {
        return RunProcessVo.State.WAITING.equals(state) || RunProcessVo.State.RUNNING.equals(state);
    }

    /**
     * 应用名称匹配 {@link AppTypeEnum}（忽略大小写/首尾空格；库里历史 app_name 为 Twitter/YouTube 等大小写混写）。
     */
    static AppTypeEnum convertAppType(String appName) {
        return AppTypeEnum.convert(appName == null ? null : appName.trim().toUpperCase(Locale.ROOT));
    }

    /**
     * 批量登录的 RPA 脚本（{@code process_id}）只认应用下「登录」业务场景功能
     * （{@code social_app_form.script_id}）：
     * 未配置（loginForm 为 null 或 script_id 空白）直接返回 {@code null}，不回退旧 {@link AppTypeEnum} 枚举脚本，
     * 由调用方按失败处理并提示「未配置登录脚本」。
     */
    static String resolveLoginScriptId(DynamicForm loginForm) {
        if (loginForm == null || StrUtil.isBlank(loginForm.getScriptId())) {
            return null;
        }
        return loginForm.getScriptId();
    }

    /**
     * 批量登录取应用下「登录」业务场景功能；同一批内按 appId 缓存，避免按账号重复查库。
     */
    private DynamicForm findLatestLoginForm(Long appId, Map<Long, DynamicForm> cache) {
        if (appId == null) {
            return null;
        }
        if (cache.containsKey(appId)) {
            return cache.get(appId);
        }
        DynamicForm loginForm = dynamicFormService.getLatestLoginForm(appId);
        cache.put(appId, loginForm);
        return loginForm;
    }

    /**
     * 把 RPA 回调的 state 归一为登录终态；无法识别时返回 {@code null}（调用方保持原状态）。
     * <p>
     * 取值同 {@code RunProcessVo.State}，大小写不敏感。
     *
     * <p>
     * 返回的是 {@code Account} 实体使用的 {@link cn.callfans.commons.enums.LoginStatusEnum}
     * （注意与 {@code AccountDTO} 使用的同名枚举 {@code social.api...enums.LoginStatusEnum} 区分）。
     *
     * @param state RPA 回传状态
     * @return {@code LOGINED} / {@code LOGIN_FAILE} / {@code null}
     */
    static cn.callfans.commons.enums.LoginStatusEnum resolveCallbackStatus(String state) {
        if (StrUtil.isBlank(state)) {
            return null;
        }
        String normalized = state.trim();
        if (RunProcessVo.State.SUCCESSFUL.equalsIgnoreCase(normalized)) {
            return cn.callfans.commons.enums.LoginStatusEnum.LOGINED;
        }
        if (RunProcessVo.State.FAILED.equalsIgnoreCase(normalized)
                || RunProcessVo.State.CANCELED.equalsIgnoreCase(normalized)
                || RunProcessVo.State.TIMEOUT.equalsIgnoreCase(normalized)) {
            return cn.callfans.commons.enums.LoginStatusEnum.LOGIN_FAILE;
        }
        return null;
    }

    /**
     * 结束时间戳归一到秒（兼容毫秒入参），null 原样返回。
     */
    static Long normalizeEndTime(Long endTime) {
        if (endTime == null) {
            return null;
        }
        return endTime > 9999999999L ? endTime / 1000 : endTime;
    }

    /**
     * 截断失败原因到 {@code social_account.failed_reason} 列宽，空白时用默认文案。
     */
    static String resolveFailReason(String failReason) {
        String reason = StrUtil.isBlank(failReason) ? DEFAULT_LOGIN_FAILED_REASON : failReason.trim();
        // 直接截断而不是 StrUtil.maxLength：后者会拼 "..." 反而超列宽，写入时被 DB 截断/报错
        return reason.length() <= FAILED_REASON_MAX_LEN ? reason : reason.substring(0, FAILED_REASON_MAX_LEN);
    }

    @Override
    public void loginStatusCallback(LoginStatusCallbackDTO dto) {
        if (dto == null || StrUtil.isBlank(dto.getRpaJobId())) {
            log.warn("RPA 登录回调：rpaJobId 为空，忽略");
            return;
        }
        cn.callfans.commons.enums.LoginStatusEnum target = resolveCallbackStatus(dto.getState());
        if (target == null) {
            // 状态缺失/未知：保持原登录态，仅记录，避免误判
            log.info("RPA 登录回调：状态无法识别，不修改登录态, rpaJobId={}, state={}",
                    dto.getRpaJobId(), dto.getState());
            return;
        }
        Long endSeconds = normalizeEndTime(dto.getEndTime());
        LambdaUpdateWrapper<Account> update = Wrappers.<Account>lambdaUpdate()
                .set(Account::getLoginStatus, target)
                .eq(Account::getJobId, dto.getRpaJobId())
                // 只改仍处于「登录中」的记录：终态不可逆，重复回调/回调与轮询并发都安全
                .eq(Account::getLoginStatus, cn.callfans.commons.enums.LoginStatusEnum.BE_LOGIN);
        if (cn.callfans.commons.enums.LoginStatusEnum.LOGINED == target) {
            update.set(Account::getLoginTime, endSeconds == null ? LocalDateTime.now()
                    : LocalDateTime.ofEpochSecond(endSeconds, 0, ZoneOffset.ofHours(8)))
                    .set(Account::getFailedReason, null);
        } else {
            update.set(Account::getFailedReason, resolveFailReason(dto.getFailReason()));
        }
        boolean updated = accountRepository.getService().update(update);
        log.info("RPA 登录回调处理完成, rpaJobId={}, state={}, 落库状态={}, 是否更新={}",
                dto.getRpaJobId(), dto.getState(), target, updated);
    }

    /**
     * 异步轮询job执行结果
     *
     * @param wrapper
     * @param retry
     * @param dto
     */
    private void extracted(DelayQueue.DataWrapper<String> wrapper, int retry, AccountDTO dto, List<AccountDTO> loginFail, List<String> loginSucc) {
        log.info("持续做账号登录日志输出,账号主键: {}", JSON.toJSONString(dto.getId()));
        // RPA 回调（或其它链路）可能已把账号推进到终态：停止轮询，避免用旧 DTO 覆盖回调结果
        Account latest = accountRepository.getService().getById(dto.getId());
        if (latest == null || latest.getLoginStatus() != cn.callfans.commons.enums.LoginStatusEnum.BE_LOGIN) {
            log.info("账号登录态已非「登录中」（可能已由 RPA 回调推进），停止轮询, accountId={}, loginStatus={}",
                    dto.getId(), latest == null ? null : latest.getLoginStatus());
            return;
        }
        JobResultBody jobResultBody = new JobResultBody();
        jobResultBody.setExecute_type(JobResultBody.ExecuteType.SYNC.getValue());
        jobResultBody.setJob_id(dto.getJobId());
        JobResultVo<AccountInfoVo> jobResult = rpaClient.getJobResult(jobResultBody);
        log.info("轮询查询rpa执行结果：{}", JSON.toJSONString(jobResult));

        // Waiting / Running 都算进行中：继续轮询，绝不判失败
        if (isLoginJobInProgress(jobResult.getState())) {
            if (retry > 0) {
                int finalRetry = retry - 1;
                delayQueue.write(wrapper.getData(), wrapper.getExpire(),
                        (item) -> extracted(item, finalRetry, dto, loginFail, loginSucc));
                return;
            }
            // 轮询预算用尽仍在执行：不误判失败，保持「登录中」，等待 RPA 回调/人工处理
            log.warn("RPA 登录作业轮询次数用尽仍在执行，保持登录中, accountId={}, jobId={}, state={}",
                    dto.getId(), dto.getJobId(), jobResult.getState());
            return;
        }

        boolean success = RunProcessVo.State.SUCCESSFUL.equals(jobResult.getState());
        if (success) {
            log.info("登录成功，变更登录态为成功");
            dto.setLoginStatus(LoginStatusEnum.LOGINED);
            dto.setLoginTime(LocalDateTime.now());
            loginSucc.add(dto.getAppAccount());
            MobileLoginBody body = new MobileLoginBody().nodeIp(dto.getNodeIp())
                    .deviceIp(dto.getDeviceIp()).armId(dto.getArmId()).appType(dto.getAppName());
//            mobileClient.notifyLoginSucc(SecurityUtils.getLoginUser().getToken(), body);
        } else {
            log.info("登录失败，变更登录态为失败, state={}", jobResult.getState());
            dto.setLoginStatus(LoginStatusEnum.LOGIN_FAILE);
            dto.setFailedReason(DEFAULT_LOGIN_FAILED_REASON);
            loginFail.add(dto);
        }
        // 与回调一致的条件更新：只有仍处于「登录中」才落库，避免覆盖回调已写入的终态
        if (!applyPolledLoginResult(dto, success)) {
            log.info("登录态已被回调推进为终态，轮询结果丢弃, accountId={}", dto.getId());
        }
    }

    /**
     * 轮询结果条件落库：{@code WHERE id=? AND login_status='BE_LOGIN'}。
     * <p>
     * 与 {@link #loginStatusCallback} 的条件互斥，保证回调与轮询并发时谁先到谁生效、后到者不覆盖。
     *
     * @return true 表示本次更新生效
     */
    private boolean applyPolledLoginResult(AccountDTO dto, boolean success) {
        LambdaUpdateWrapper<Account> update = Wrappers.<Account>lambdaUpdate()
                .eq(Account::getId, dto.getId())
                .eq(Account::getLoginStatus, cn.callfans.commons.enums.LoginStatusEnum.BE_LOGIN);
        if (success) {
            update.set(Account::getLoginStatus, cn.callfans.commons.enums.LoginStatusEnum.LOGINED)
                    .set(Account::getLoginTime, LocalDateTime.now())
                    .set(Account::getFailedReason, null);
        } else {
            update.set(Account::getLoginStatus, cn.callfans.commons.enums.LoginStatusEnum.LOGIN_FAILE)
                    .set(Account::getFailedReason, resolveFailReason(null));
        }
        return accountRepository.getService().update(update);
    }

    @Override
    public void delayQueue(List<AccountDTO> dtos) {
        if (null != dtos && !dtos.isEmpty()) {
            String updatorId = dtos.get(0).getUpdatorId();
            // 登录由 HTTP 接口触发：在请求线程解析一次回调基地址（配置 → 请求域名 → rpa.logUrl 兜底），
            // 交给异步线程后请求上下文已丢失，不能等到 asyn() 里再取
            String callbackBase = resolveCallbackBaseUrl(callbackBaseUrl, currentRequestOrNull(), rpaLogUrl);
            delayAsynQueue.write("", Duration.ofMillis(5000), (item) -> asyn(pollMaxRetry, dtos, updatorId, callbackBase));
        }
    }


    @Override
    public boolean isAccountExist(String id, String account, String appName) {
        log.info(">>>>>>>> 开始判断账号是否已存在：id：{}， account:{}, appName: {}", id, account, appName);
        Account one = accountRepository.getService().getOne(new LambdaQueryWrapper<Account>().eq(Account::getAppAccount, account)
                .eq(Account::getAppName, appName));
        if (Objects.isNull(one)) {
            // 账号信息不存在，可以落库
            log.info("账号信息不存在，可以落库");
            return Boolean.TRUE;
        }
        if (one.getId().toString().equals(id)) {
            log.info("账号信息对等，可以落库");
            return Boolean.TRUE;
        }
        log.error("账号信息主键不对等，不允许修改");
        return Boolean.FALSE;
    }

    @Override
    public List<Long> accountAll4Id(AccountQueryDTO accountQueryDTO, DataScopeParams asp) {
        LambdaQueryWrapper<Account> queryWrapper = new LambdaQueryWrapper<Account>()
                .select(Account::getId)
                .eq(Account::getAppName, accountQueryDTO.getAppName())
                .last("limit 999");
        if (asp.getOnlyMyself()) {
            queryWrapper.apply(StrUtil.isNotBlank(asp.getExtendSql()), asp.getExtendSql());
        }
        List<Account> list = accountRepository.getService().list(queryWrapper);
        return list.stream().map(Account::getId).toList();
    }

    @Override
    public reverseVO reverse(ReverseDTO dto) {
        List<String> accountIds = dto.getAccountIds();
        List<String> proxyIds = dto.getProxyIds();
        List<String> deviceIds = dto.getDeviceIds();

        reverseVO result = new reverseVO();

        if (ObjectUtil.isNotEmpty(accountIds)) {
            queryByAccountIds(accountIds, result);
        } else if (ObjectUtil.isNotEmpty(proxyIds)) {
            queryByProxyIds(proxyIds, result);
        } else if (ObjectUtil.isNotEmpty(deviceIds)) {
            queryByDeviceIds(deviceIds, result);
        }

        return result;
    }

    private void queryByAccountIds(List<String> accountIds, reverseVO result) {
        List<Account> accounts = accountRepository.list(new LambdaQueryWrapper<Account>()
                .in(Account::getId, accountIds));

        if (ObjectUtil.isEmpty(accounts)) {
            return;
        }

        Set<String> deviceIds = new HashSet<>();

        for (Account account : accounts) {
            if (ObjectUtil.isNotEmpty(account.getDeviceId()) && !"-".equals(account.getDeviceId())) {
                deviceIds.add(account.getDeviceId());
            }
        }

        if (ObjectUtil.isEmpty(deviceIds)) {
            return;
        }

        Map<String, MobileNetwork> deviceProxyMap = new HashMap<>();
        List<AssociationProxyVO> proxyInfos = new ArrayList<>();
        Map<String, MobileNetworkAssociation> deviceAssociationMap = new HashMap<>();

        for (String deviceId : deviceIds) {
            MobileNetworkAssociation networkAssociation = mobileNetworkAssRepository.getService().getOne(
                    new LambdaQueryWrapper<MobileNetworkAssociation>()
                            .eq(MobileNetworkAssociation::getPhoneId, deviceId)
            );

            if (networkAssociation != null && networkAssociation.getNetworkId() != null) {
                MobileNetwork mobileNetwork = mobileNetworkRepository.getOne(
                        new LambdaQueryWrapper<MobileNetwork>()
                                .eq(MobileNetwork::getId, networkAssociation.getNetworkId())
                );

                if (mobileNetwork != null) {
                    deviceProxyMap.put(deviceId, mobileNetwork);
                    deviceAssociationMap.put(deviceId, networkAssociation);

                    AssociationProxyVO proxyVO = convertToAssociationProxyVO(mobileNetwork);
                    if (!proxyInfos.stream().anyMatch(p -> p.getProxyId().equals(proxyVO.getProxyId()))) {
                        proxyInfos.add(proxyVO);
                    }
                }
            }
        }

        List<AssociationDeviceInfoVO> deviceInfos = new ArrayList<>();
        Map<String, List<Account>> deviceAccountMap = accounts.stream()
                .collect(Collectors.groupingBy(Account::getDeviceId));

        for (String deviceId : deviceIds) {
            AssociationDeviceInfoVO deviceVO = new AssociationDeviceInfoVO();

            PageMobileDeviceDTO pageMobileDeviceDTO = mobileDeviceService.selectMobileById(deviceId);
            if (ObjectUtil.isNotEmpty(pageMobileDeviceDTO)) {
                deviceVO.setDeviceId(deviceId);
                deviceVO.setDeviceIp(pageMobileDeviceDTO.getDeviceIp());
                deviceVO.setDeviceVersion(localizeDeviceArea(pageMobileDeviceDTO.getArmArea()));
                deviceVO.setDeviceStatus(pageMobileDeviceDTO.getDeviceStatus());
                deviceVO.setConnIp(pageMobileDeviceDTO.getConnIp());
                deviceVO.setConnPort(pageMobileDeviceDTO.getConnPort());
                deviceVO.setBrand(pageMobileDeviceDTO.getBrand());

                deviceVO.setSuiteNames(suiteRepository.getSuiteNameByDeviceId(deviceId, null));

                Long networkAssociationCount = mobileNetworkAssRepository.getService().count(
                        new LambdaQueryWrapper<MobileNetworkAssociation>()
                                .eq(MobileNetworkAssociation::getPhoneId, deviceId)
                );

                MobileNetwork mobileNetwork = deviceProxyMap.get(deviceId);

                String devicePrompt = null;
                String deviceColor = null;

                if (Boolean.FALSE.equals(pageMobileDeviceDTO.getDeployed())) {
                    deviceColor = "red";
                    devicePrompt = messageSource.getMessage("device.status.not_deployed", null, "未初始化设备", LocaleContextHolder.getLocale());
                } else if (networkAssociationCount == 0) {
                    deviceColor = "yellow";
                    devicePrompt = messageSource.getMessage("device.status.no_network_proxy", null, "未配置网络代理", LocaleContextHolder.getLocale());
                } else if (mobileNetwork == null) {
                    deviceColor = "yellow";
                    devicePrompt = messageSource.getMessage("device.status.no_network_proxy", null, "未配置网络代理", LocaleContextHolder.getLocale());
                } else if (!MobileNetworkEnum.BINDING.equals(mobileNetwork.getNetworkStatus()) || !Boolean.TRUE.toString().equals(mobileNetwork.getOperationStatus())) {
                    deviceColor = "yellow";
                    devicePrompt = messageSource.getMessage("device.status.no_network_proxy", null, "未配置网络代理", LocaleContextHolder.getLocale());
                } else {
                    deviceColor = "green";
                    devicePrompt = messageSource.getMessage("device.status.ready", null, "一切就绪", LocaleContextHolder.getLocale());
                }

                deviceVO.setRiskTip(devicePrompt);

                List<Account> deviceAccounts = accountRepository.list(new LambdaQueryWrapper<Account>()
                        .eq(Account::getDeviceId, deviceId));

                String proxyRiskColor = null;
                String proxyRiskTip = null;
                String proxyRiskStatus = null;

                if (ObjectUtil.isNotEmpty(deviceAccounts)) {
                    List<AccountInfosVO> accountInfosList = new ArrayList<>();
                    for (Account account : deviceAccounts) {
                        AssociationAccountVO associationAccountVO = convertToAssociationAccountVO(account);

                        AccountInfosVO infoVO = new AccountInfosVO();
                        infoVO.setAccountId(account.getId().toString());
                        infoVO.setUserAccount(account.getAppAccount());
                        infoVO.setAppId(account.getAppId().toString());
                        infoVO.setAccountNickname(account.getNickName());

                        if (RiskLevel.DISABLE.name().equals(account.getRiskLevel())) {
                            infoVO.setColor("black");
                        } else if (RiskLevel.LOW.name().equals(account.getRiskLevel())) {
                            infoVO.setColor("yellow");
                        } else if (RiskLevel.HIGH.name().equals(account.getRiskLevel())) {
                            infoVO.setColor("red");
                        } else if (RiskLevel.NONE.name().equals(account.getRiskLevel())) {
                            infoVO.setColor("green");
                        } else if (RiskLevel.UNUSED.name().equals(account.getRiskLevel())) {
                            infoVO.setColor("gray");
                        }

                        ApplicationManagement management = applicationManagement.getById(account.getAppId());
                        if (ObjectUtil.isNotEmpty(management)) {
                            infoVO.setAppLogo(management.getLogoPath());
                        }
                        accountInfosList.add(infoVO);
                    }
                    deviceVO.setAccountInfos(accountInfosList);

                    boolean hasDisabledAccount = deviceAccounts.stream()
                            .anyMatch(a -> RiskLevel.DISABLE.toString().equals(a.getRiskLevel()));

                    if (hasDisabledAccount && mobileNetwork != null) {
                        String proxyIp = mobileNetwork.getIp();
                        proxyRiskColor = "black";
                        proxyRiskTip = messageSource.getMessage("device.risk.proxy.banned",
                                new Object[]{proxyIp},
                                LocaleContextHolder.getLocale());
                        proxyRiskStatus = RiskLevel.DISABLE.toString();
                    } else if (networkAssociationCount == 0) {
                        proxyRiskColor = "gray";
                        proxyRiskTip = messageSource.getMessage("device.risk.proxy.unused",
                                null,
                                LocaleContextHolder.getLocale());
                        proxyRiskStatus = RiskLevel.UNUSED.toString();
                    } else if (networkAssociationCount == 1) {
                        proxyRiskColor = "green";
                        proxyRiskTip = messageSource.getMessage("device.risk.proxy.safe",
                                new Object[]{mobileNetwork != null ? mobileNetwork.getIp() : ""},
                                LocaleContextHolder.getLocale());
                        proxyRiskStatus = RiskLevel.NONE.toString();
                    } else if (networkAssociationCount >= 2 && networkAssociationCount <= 3) {
                        proxyRiskColor = "yellow";
                        proxyRiskTip = messageSource.getMessage("device.risk.proxy.yellow",
                                new Object[]{mobileNetwork != null ? mobileNetwork.getIp() : ""},
                                LocaleContextHolder.getLocale());
                        proxyRiskStatus = RiskLevel.LOW.toString();
                    } else if (networkAssociationCount >= 4) {
                        proxyRiskColor = "red";
                        proxyRiskTip = messageSource.getMessage("device.risk.proxy.red",
                                new Object[]{mobileNetwork != null ? mobileNetwork.getIp() : ""},
                                LocaleContextHolder.getLocale());
                        proxyRiskStatus = RiskLevel.HIGH.toString();
                    }
                }

                String accountRiskColor = null;
                String accountRiskTip = null;
                String accountRiskStatus = null;

                if (ObjectUtil.isNotEmpty(deviceAccounts)) {
                    boolean hasBlack = false;
                    boolean hasRed = false;
                    boolean hasYellow = false;
                    boolean hasGreen = false;
                    boolean hasGray = false;

                    List<String> blackApps = new ArrayList<>();
                    List<String> redApps = new ArrayList<>();
                    List<String> yellowApps = new ArrayList<>();
                    List<String> greenApps = new ArrayList<>();
                    List<String> grayApps = new ArrayList<>();

                    for (Account account : deviceAccounts) {
                        String riskLevel = account.getRiskLevel();
                        String nickName = account.getAppName();
                        if (RiskLevel.DISABLE.name().equals(riskLevel)) {
                            hasBlack = true;
                            if (nickName != null && !nickName.isEmpty()) blackApps.add(nickName);
                        } else if (RiskLevel.HIGH.name().equals(riskLevel)) {
                            hasRed = true;
                            if (nickName != null && !nickName.isEmpty()) redApps.add(nickName);
                        } else if (RiskLevel.LOW.name().equals(riskLevel)) {
                            hasYellow = true;
                            if (nickName != null && !nickName.isEmpty()) yellowApps.add(nickName);
                        } else if (RiskLevel.NONE.name().equals(riskLevel)) {
                            hasGreen = true;
                            if (nickName != null && !nickName.isEmpty()) greenApps.add(nickName);
                        } else if (RiskLevel.UNUSED.name().equals(riskLevel)) {
                            hasGray = true;
                            if (nickName != null && !nickName.isEmpty()) grayApps.add(nickName);
                        }
                    }

                    if (hasBlack) {
                        accountRiskColor = "black";
                        accountRiskStatus = RiskLevel.DISABLE.toString();
                        String appNames = String.join("、", blackApps);
                        accountRiskTip = messageSource.getMessage("device.risk.account.banned",
                                new Object[]{appNames},
                                LocaleContextHolder.getLocale());
                    } else if (hasRed) {
                        accountRiskColor = "red";
                        accountRiskStatus = RiskLevel.HIGH.toString();
                        String appNames = String.join("、", redApps);
                        accountRiskTip = messageSource.getMessage("device.risk.account.red",
                                new Object[]{appNames},
                                LocaleContextHolder.getLocale());
                    } else if (hasYellow) {
                        accountRiskColor = "yellow";
                        accountRiskStatus = RiskLevel.LOW.toString();
                        String appNames = String.join("、", yellowApps);
                        accountRiskTip = messageSource.getMessage("device.risk.account.yellow",
                                new Object[]{appNames},
                                LocaleContextHolder.getLocale());
                    } else if (hasGreen) {
                        accountRiskColor = "green";
                        accountRiskStatus = RiskLevel.NONE.toString();
                        String appNames = String.join("、", greenApps);
                        accountRiskTip = messageSource.getMessage("device.risk.account.safe",
                                new Object[]{appNames},
                                LocaleContextHolder.getLocale());
                    } else if (hasGray) {
                        accountRiskColor = "gray";
                        accountRiskStatus = RiskLevel.UNUSED.toString();
                        String appNames = String.join("、", grayApps);
                        accountRiskTip = messageSource.getMessage("device.risk.account.unused",
                                new Object[]{appNames},
                                LocaleContextHolder.getLocale());
                    }
                }

                if (accountRiskColor != null) {
                    Map<String, Integer> colorPriority = new HashMap<>();
                    colorPriority.put("black", 5);
                    colorPriority.put("red", 4);
                    colorPriority.put("yellow", 3);
                    colorPriority.put("green", 2);
                    colorPriority.put("gray", 1);

                    int accountPriority = colorPriority.getOrDefault(accountRiskColor, 0);
                    int proxyPriority = colorPriority.getOrDefault(proxyRiskColor, 0);

                    if (proxyPriority > accountPriority && proxyRiskTip != null) {
                        deviceVO.setRiskColor(proxyRiskColor);
                        deviceVO.setRiskTip(proxyRiskTip);
                    } else {
                        deviceVO.setRiskColor(accountRiskColor);
                        deviceVO.setRiskTip(accountRiskTip);
                    }
                } else if (proxyRiskColor != null) {
                    deviceVO.setRiskColor(proxyRiskColor);
                    deviceVO.setRiskTip(proxyRiskTip);
                } else {
                    deviceVO.setRiskColor(deviceColor);
                    deviceVO.setRiskTip(devicePrompt);
                }

                MobileNetwork network = deviceProxyMap.get(deviceId);
                if (network != null) {
                    deviceVO.setProxy(network.getNetworkLink());
                    deviceVO.setArea(network.getArea());
                    deviceVO.setProxyIp(network.getIp());
                    deviceVO.setProxyId(String.valueOf(network.getId()));

                    if (Boolean.FALSE.toString().equals(network.getOperationStatus())) {
                        deviceVO.setProxyStatus(messageSource.getMessage("proxy.status.not.enabled", null, LocaleContextHolder.getLocale()));
                    } else if (Boolean.TRUE.toString().equals(network.getOperationStatus())) {
                        deviceVO.setProxyStatus(messageSource.getMessage("proxy.status.enabled", null, LocaleContextHolder.getLocale()));
                    }

                    MobileNetworkAssociation association = deviceAssociationMap.get(deviceId);
                    if (association != null) {
                        deviceVO.setAssId(String.valueOf(association.getId()));
                    }
                }
            }

            deviceInfos.add(deviceVO);
        }

        if (ObjectUtil.isNotEmpty(proxyInfos)) {
            result.setProxyInfos(proxyInfos);
        }
        if (ObjectUtil.isNotEmpty(deviceInfos)) {
            result.setDeviceInfos(deviceInfos);
        }
    }


    private void queryByProxyIds(List<String> proxyIds, reverseVO result) {
        Set<Long> networkIdSet = proxyIds.stream()
                .map(Long::parseLong)
                .collect(Collectors.toSet());

        List<MobileNetwork> networks = mobileNetworkRepository.list(new LambdaQueryWrapper<MobileNetwork>()
                .in(MobileNetwork::getId, networkIdSet));

        if (ObjectUtil.isEmpty(networks)) {
            return;
        }

        Set<Long> networkIds = networks.stream()
                .map(MobileNetwork::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        List<MobileNetworkAssociation> associations = mobileNetworkAssRepository.getService().list(new LambdaQueryWrapper<MobileNetworkAssociation>()
                .in(MobileNetworkAssociation::getNetworkId, networkIds));

        if (ObjectUtil.isEmpty(associations)) {
            return;
        }

        Set<String> deviceIds = associations.stream()
                .map(MobileNetworkAssociation::getPhoneId)
                .collect(Collectors.toSet());

        List<AssociationDeviceInfoVO> deviceInfos = new ArrayList<>();
        List<AssociationAccountVO> allAccountInfos = new ArrayList<>();

        for (String deviceId : deviceIds) {
            List<Account> accounts = accountRepository.list(new LambdaQueryWrapper<Account>()
                    .eq(Account::getDeviceId, deviceId));

            AssociationDeviceInfoVO deviceVO = new AssociationDeviceInfoVO();

            PageMobileDeviceDTO pageMobileDeviceDTO = mobileDeviceService.selectMobileById(deviceId);
            if (ObjectUtil.isNotEmpty(pageMobileDeviceDTO)) {
                deviceVO.setDeviceId(deviceId);
                deviceVO.setDeviceIp(pageMobileDeviceDTO.getDeviceIp());
                deviceVO.setDeviceVersion(localizeDeviceArea(pageMobileDeviceDTO.getArmArea()));
                deviceVO.setDeviceStatus(pageMobileDeviceDTO.getDeviceStatus());
                deviceVO.setConnIp(pageMobileDeviceDTO.getConnIp());
                deviceVO.setConnPort(pageMobileDeviceDTO.getConnPort());
                deviceVO.setBrand(pageMobileDeviceDTO.getBrand());

                deviceVO.setSuiteNames(suiteRepository.getSuiteNameByDeviceId(deviceId, null));

                Long networkAssociationCount = mobileNetworkAssRepository.getService().count(
                        new LambdaQueryWrapper<MobileNetworkAssociation>()
                                .eq(MobileNetworkAssociation::getPhoneId, deviceId)
                );

                MobileNetworkAssociation networkAssociation = mobileNetworkAssRepository.getService().getOne(
                        new LambdaQueryWrapper<MobileNetworkAssociation>()
                                .eq(MobileNetworkAssociation::getPhoneId, deviceId)
                );

                MobileNetwork mobileNetwork = null;
                if (networkAssociation != null && networkAssociation.getNetworkId() != null) {
                    mobileNetwork = mobileNetworkRepository.getOne(
                            new LambdaQueryWrapper<MobileNetwork>()
                                    .eq(MobileNetwork::getId, networkAssociation.getNetworkId())
                    );
                }

                String devicePrompt = null;
                String deviceColor = null;

                if (Boolean.FALSE.equals(pageMobileDeviceDTO.getDeployed())) {
                    deviceColor = "red";
                    devicePrompt = messageSource.getMessage("device.status.not_deployed", null, "未初始化设备", LocaleContextHolder.getLocale());
                } else if (networkAssociationCount == 0) {
                    deviceColor = "yellow";
                    devicePrompt = messageSource.getMessage("device.status.no_network_proxy", null, "未配置网络代理", LocaleContextHolder.getLocale());
                } else if (mobileNetwork == null) {
                    deviceColor = "yellow";
                    devicePrompt = messageSource.getMessage("device.status.no_network_proxy", null, "未配置网络代理", LocaleContextHolder.getLocale());
                } else if (!MobileNetworkEnum.BINDING.equals(mobileNetwork.getNetworkStatus()) || !Boolean.TRUE.toString().equals(mobileNetwork.getOperationStatus())) {
                    deviceColor = "yellow";
                    devicePrompt = messageSource.getMessage("device.status.no_network_proxy", null, "未配置网络代理", LocaleContextHolder.getLocale());
                } else {
                    deviceColor = "green";
                    devicePrompt = messageSource.getMessage("device.status.ready", null, "一切就绪", LocaleContextHolder.getLocale());
                }

                deviceVO.setRiskTip(devicePrompt);

                List<AssociationAccountVO> accountsInfos = new ArrayList<>();
                if (ObjectUtil.isNotEmpty(accounts)) {
                    List<AccountInfosVO> accountInfos = new ArrayList<>();
                    for (Account account : accounts) {
                        AccountInfosVO infoVO = new AccountInfosVO();
                        AssociationAccountVO associationAccountVO = new AssociationAccountVO();
                        infoVO.setAccountId(account.getId().toString());
                        associationAccountVO.setAccountId(account.getId().toString());
                        infoVO.setUserAccount(account.getAppAccount());
                        associationAccountVO.setAccount(account.getAppAccount());
                        infoVO.setAppId(account.getAppId().toString());
                        infoVO.setAccountNickname(account.getNickName());
                        associationAccountVO.setNickName(account.getNickName());
                        if (RiskLevel.DISABLE.name().equals(account.getRiskLevel())) {
                            infoVO.setColor("black");
                            associationAccountVO.setColor("black");
                        } else if (RiskLevel.LOW.name().equals(account.getRiskLevel())) {
                            infoVO.setColor("yellow");
                            associationAccountVO.setColor("yellow");
                        } else if (RiskLevel.HIGH.name().equals(account.getRiskLevel())) {
                            infoVO.setColor("red");
                            associationAccountVO.setColor("red");
                        } else if (RiskLevel.NONE.name().equals(account.getRiskLevel())) {
                            infoVO.setColor("green");
                            associationAccountVO.setColor("green");
                        } else if (RiskLevel.UNUSED.name().equals(account.getRiskLevel())) {
                            infoVO.setColor("gray");
                            associationAccountVO.setColor("gray");
                        }
                        ApplicationManagement management = applicationManagement.getById(account.getAppId());
                        if (ObjectUtil.isNotEmpty(management)) {
                            infoVO.setAppLogo(management.getLogoPath());
                            associationAccountVO.setLogoPath(management.getLogoPath());
                        }
                        accountInfos.add(infoVO);
                        accountsInfos.add(associationAccountVO);
                    }
                    deviceVO.setAccountInfos(accountInfos);
                    allAccountInfos.addAll(accountsInfos);
                }

                String proxyRiskColor = null;
                String proxyRiskTip = null;
                String proxyRiskStatus = null;

                boolean hasDisabledAccount = false;
                if (ObjectUtil.isNotEmpty(accounts)) {
                    hasDisabledAccount = accounts.stream()
                            .anyMatch(a -> RiskLevel.DISABLE.toString().equals(a.getRiskLevel()));
                }

                if (hasDisabledAccount && mobileNetwork != null) {
                    String proxyIp = mobileNetwork.getIp();
                    proxyRiskColor = "black";
                    proxyRiskTip = messageSource.getMessage("device.risk.proxy.banned",
                            new Object[]{proxyIp},
                            LocaleContextHolder.getLocale());
                    proxyRiskStatus = RiskLevel.DISABLE.toString();
                } else if (networkAssociationCount == 0) {
                    proxyRiskColor = "gray";
                    proxyRiskTip = messageSource.getMessage("device.risk.proxy.unused",
                            null,
                            LocaleContextHolder.getLocale());
                    proxyRiskStatus = RiskLevel.UNUSED.toString();
                } else if (networkAssociationCount == 1) {
                    proxyRiskColor = "green";
                    proxyRiskTip = messageSource.getMessage("device.risk.proxy.safe",
                            new Object[]{mobileNetwork != null ? mobileNetwork.getIp() : ""},
                            LocaleContextHolder.getLocale());
                    proxyRiskStatus = RiskLevel.NONE.toString();
                } else if (networkAssociationCount >= 2 && networkAssociationCount <= 3) {
                    proxyRiskColor = "yellow";
                    proxyRiskTip = messageSource.getMessage("device.risk.proxy.yellow",
                            new Object[]{mobileNetwork != null ? mobileNetwork.getIp() : ""},
                            LocaleContextHolder.getLocale());
                    proxyRiskStatus = RiskLevel.LOW.toString();
                } else if (networkAssociationCount >= 4) {
                    proxyRiskColor = "red";
                    proxyRiskTip = messageSource.getMessage("device.risk.proxy.red",
                            new Object[]{mobileNetwork != null ? mobileNetwork.getIp() : ""},
                            LocaleContextHolder.getLocale());
                    proxyRiskStatus = RiskLevel.HIGH.toString();
                }

                String accountRiskColor = null;
                String accountRiskTip = null;
                String accountRiskStatus = null;

                if (ObjectUtil.isNotEmpty(accounts)) {
                    boolean hasBlack = false;
                    boolean hasRed = false;
                    boolean hasYellow = false;
                    boolean hasGreen = false;
                    boolean hasGray = false;

                    List<String> blackApps = new ArrayList<>();
                    List<String> redApps = new ArrayList<>();
                    List<String> yellowApps = new ArrayList<>();
                    List<String> greenApps = new ArrayList<>();
                    List<String> grayApps = new ArrayList<>();

                    for (Account account : accounts) {
                        String riskLevel = account.getRiskLevel();
                        String nickName = account.getAppName();
                        if (RiskLevel.DISABLE.name().equals(riskLevel)) {
                            hasBlack = true;
                            if (nickName != null && !nickName.isEmpty()) blackApps.add(nickName);
                        } else if (RiskLevel.HIGH.name().equals(riskLevel)) {
                            hasRed = true;
                            if (nickName != null && !nickName.isEmpty()) redApps.add(nickName);
                        } else if (RiskLevel.LOW.name().equals(riskLevel)) {
                            hasYellow = true;
                            if (nickName != null && !nickName.isEmpty()) yellowApps.add(nickName);
                        } else if (RiskLevel.NONE.name().equals(riskLevel)) {
                            hasGreen = true;
                            if (nickName != null && !nickName.isEmpty()) greenApps.add(nickName);
                        } else if (RiskLevel.UNUSED.name().equals(riskLevel)) {
                            hasGray = true;
                            if (nickName != null && !nickName.isEmpty()) grayApps.add(nickName);
                        }
                    }

                    if (hasBlack) {
                        accountRiskColor = "black";
                        accountRiskStatus = RiskLevel.DISABLE.toString();
                        String appNames = String.join("、", blackApps);
                        accountRiskTip = messageSource.getMessage("device.risk.account.banned",
                                new Object[]{appNames},
                                LocaleContextHolder.getLocale());
                    } else if (hasRed) {
                        accountRiskColor = "red";
                        accountRiskStatus = RiskLevel.HIGH.toString();
                        String appNames = String.join("、", redApps);
                        accountRiskTip = messageSource.getMessage("device.risk.account.red",
                                new Object[]{appNames},
                                LocaleContextHolder.getLocale());
                    } else if (hasYellow) {
                        accountRiskColor = "yellow";
                        accountRiskStatus = RiskLevel.LOW.toString();
                        String appNames = String.join("、", yellowApps);
                        accountRiskTip = messageSource.getMessage("device.risk.account.yellow",
                                new Object[]{appNames},
                                LocaleContextHolder.getLocale());
                    } else if (hasGreen) {
                        accountRiskColor = "green";
                        accountRiskStatus = RiskLevel.NONE.toString();
                        String appNames = String.join("、", greenApps);
                        accountRiskTip = messageSource.getMessage("device.risk.account.safe",
                                new Object[]{appNames},
                                LocaleContextHolder.getLocale());
                    } else if (hasGray) {
                        accountRiskColor = "gray";
                        accountRiskStatus = RiskLevel.UNUSED.toString();
                        String appNames = String.join("、", grayApps);
                        accountRiskTip = messageSource.getMessage("device.risk.account.unused",
                                new Object[]{appNames},
                                LocaleContextHolder.getLocale());
                    }
                }

                if (accountRiskColor != null) {
                    Map<String, Integer> colorPriority = new HashMap<>();
                    colorPriority.put("black", 5);
                    colorPriority.put("red", 4);
                    colorPriority.put("yellow", 3);
                    colorPriority.put("green", 2);
                    colorPriority.put("gray", 1);

                    int accountPriority = colorPriority.getOrDefault(accountRiskColor, 0);
                    int proxyPriority = colorPriority.getOrDefault(proxyRiskColor, 0);

                    if (proxyPriority > accountPriority && proxyRiskTip != null) {
                        deviceVO.setRiskColor(proxyRiskColor);
                        deviceVO.setRiskTip(proxyRiskTip);
                    } else {
                        deviceVO.setRiskColor(accountRiskColor);
                        deviceVO.setRiskTip(accountRiskTip);
                    }
                } else if (proxyRiskColor != null) {
                    deviceVO.setRiskColor(proxyRiskColor);
                    deviceVO.setRiskTip(proxyRiskTip);
                } else {
                    deviceVO.setRiskColor(deviceColor);
                    deviceVO.setRiskTip(devicePrompt);
                }
            }

            MobileNetwork deviceNetwork = null;
            MobileNetworkAssociation deviceAssociation = null;

            for (MobileNetworkAssociation association : associations) {
                if (association.getPhoneId().equals(deviceId)) {
                    deviceAssociation = association;
                    for (MobileNetwork network : networks) {
                        if (network.getId().equals(association.getNetworkId())) {
                            deviceNetwork = network;
                            break;
                        }
                    }
                    break;
                }
            }

            if (deviceNetwork != null) {
                deviceVO.setProxy(deviceNetwork.getNetworkLink());
                deviceVO.setArea(deviceNetwork.getArea());
                deviceVO.setProxyIp(deviceNetwork.getIp());
                deviceVO.setProxyId(String.valueOf(deviceNetwork.getId()));

                if (Boolean.FALSE.toString().equals(deviceNetwork.getOperationStatus())) {
                    deviceVO.setProxyStatus(messageSource.getMessage("proxy.status.not.enabled", null, LocaleContextHolder.getLocale()));
                } else if (Boolean.TRUE.toString().equals(deviceNetwork.getOperationStatus())) {
                    deviceVO.setProxyStatus(messageSource.getMessage("proxy.status.enabled", null, LocaleContextHolder.getLocale()));
                }

                if (deviceAssociation != null) {
                    deviceVO.setAssId(String.valueOf(deviceAssociation.getId()));
                }
            }

            deviceInfos.add(deviceVO);

        }

        if (ObjectUtil.isNotEmpty(deviceInfos)) {
            result.setDeviceInfos(deviceInfos);
        }
        if (ObjectUtil.isNotEmpty(allAccountInfos)) {
            result.setAccountInfos(allAccountInfos);
        }
    }

    private void queryByDeviceIds(List<String> deviceIds, reverseVO result) {
        List<Account> accounts = accountRepository.list(new LambdaQueryWrapper<Account>()
                .in(Account::getDeviceId, deviceIds));

        Map<String, List<Account>> deviceAccountMap = accounts.stream()
                .collect(Collectors.groupingBy(Account::getDeviceId));

        Set<String> deviceIdSet = new HashSet<>(deviceIds);

        List<MobileNetworkAssociation> associations = mobileNetworkAssRepository.getService().list(new LambdaQueryWrapper<MobileNetworkAssociation>()
                .in(MobileNetworkAssociation::getPhoneId, deviceIdSet));

        Map<String, MobileNetwork> deviceProxyMap = new HashMap<>();
        if (ObjectUtil.isNotEmpty(associations)) {
            Set<Long> networkIds = associations.stream()
                    .map(MobileNetworkAssociation::getNetworkId)
                    .collect(Collectors.toSet());

            List<MobileNetwork> networks = mobileNetworkRepository.list(new LambdaQueryWrapper<MobileNetwork>()
                    .in(MobileNetwork::getId, networkIds));

            Map<Long, MobileNetwork> networkMap = networks.stream()
                    .collect(Collectors.toMap(MobileNetwork::getId, n -> n));

            for (MobileNetworkAssociation association : associations) {
                MobileNetwork network = networkMap.get(association.getNetworkId());
                if (ObjectUtil.isNotEmpty(network)) {
                    deviceProxyMap.put(association.getPhoneId(), network);
                }
            }
        }

        List<AssociationAccountVO> accountInfos = new ArrayList<>();
        List<AssociationProxyVO> proxyInfos = new ArrayList<>();
        Set<String> addedProxyIds = new HashSet<>();

        for (String deviceId : deviceIdSet) {
            if (deviceAccountMap.containsKey(deviceId)) {
                List<Account> deviceAccounts = deviceAccountMap.get(deviceId);

                for (Account account : deviceAccounts) {
                    AssociationAccountVO accountVO = convertToAssociationAccountVO(account);
                    accountInfos.add(accountVO);
                }
            }

            if (deviceProxyMap.containsKey(deviceId)) {
                MobileNetwork network = deviceProxyMap.get(deviceId);
                AssociationProxyVO proxyVO = convertToAssociationProxyVO(network);
                if (addedProxyIds.add(proxyVO.getProxyId())) {
                    proxyInfos.add(proxyVO);
                }
            }
        }

        if (ObjectUtil.isNotEmpty(accountInfos)) {
            result.setAccountInfos(accountInfos);
        }
        if (ObjectUtil.isNotEmpty(proxyInfos)) {
            result.setProxyInfos(proxyInfos);
        }
    }

    private AssociationAccountVO convertToAssociationAccountVO(Account account) {
        AssociationAccountVO vo = new AssociationAccountVO();
        vo.setAccountId(account.getId().toString());
        vo.setAccount(account.getAppAccount());
        vo.setNickName(account.getNickName());
        // 账号颜色 黄色：低风险 —— 环境变动
        //红色：高风险 —— 平台限流
        //黑色：已禁用 —— 平台封禁
        if (RiskLevel.DISABLE.name().equals(account.getRiskLevel())) {
            vo.setColor("black");
        } else if (RiskLevel.LOW.name().equals(account.getRiskLevel())) {
            vo.setColor("yellow");
        } else if (RiskLevel.HIGH.name().equals(account.getRiskLevel())) {
            vo.setColor("red");
        } else if (RiskLevel.NONE.name().equals(account.getRiskLevel())) {
            vo.setColor("green");
        } else if (RiskLevel.UNUSED.name().equals(account.getRiskLevel())) {
            vo.setColor("gray");
        }
        if (ObjectUtil.isNotEmpty(account.getAppId())) {
            ApplicationManagement management = applicationManagement.getById(account.getAppId());
            if (ObjectUtil.isNotEmpty(management)) {
                vo.setLogoPath(management.getLogoPath());
            }
        }

        return vo;
    }

    private AssociationProxyVO convertToAssociationProxyVO(MobileNetwork network) {
        AssociationProxyVO vo = new AssociationProxyVO();
        vo.setProxyId(network.getId().toString());
        vo.setArea(network.getArea());
        vo.setIp(network.getIp());
        MobileNetwork mobileNetwork = mobileNetworkRepository.getOne(new LambdaQueryWrapper<MobileNetwork>()
                .eq(MobileNetwork::getId, network.getId())
                .eq(MobileNetwork::getOperationStatus, "true"));
        long count = 0L;
        boolean hasDisabledAccount = false;
        if (Objects.nonNull(mobileNetwork)) {
            count = mobileNetworkAssRepository.getService().count(new LambdaQueryWrapper<MobileNetworkAssociation>()
                    .eq(MobileNetworkAssociation::getNetworkId, mobileNetwork.getId()));

            List<MobileNetworkAssociation> associations = mobileNetworkAssRepository.getService().list(new LambdaQueryWrapper<MobileNetworkAssociation>()
                    .eq(MobileNetworkAssociation::getNetworkId, mobileNetwork.getId()));

            if (CollUtil.isNotEmpty(associations)) {
                List<String> deviceIds = associations.stream()
                        .map(MobileNetworkAssociation::getPhoneId)
                        .toList();

                if (CollUtil.isNotEmpty(deviceIds)) {
                    long disabledCount = accountRepository.getService().count(new LambdaQueryWrapper<Account>()
                            .in(Account::getDeviceId, deviceIds)
                            .eq(Account::getRiskLevel, RiskLevel.DISABLE.name()));
                    hasDisabledAccount = disabledCount > 0;
                }
            }
        }

        if (hasDisabledAccount) {
            vo.setColor("black");
        } else if (count == 0) {
            vo.setColor("gray");
        } else if (count == 1) {
            vo.setColor("green");
        } else if (count >= 2 && count <= 3) {
            vo.setColor("yellow");
        } else if (count >= 4) {
            vo.setColor("red");
        }
//        if (ObjectUtil.isNotEmpty(blackColor)) {
//            vo.setColor("black");
//        }
        vo.setBandingCount(String.valueOf(count));

        if (Objects.nonNull(mobileNetwork) && Objects.nonNull(mobileNetwork.getExpirationTime())) {
            long surplusDaysCount = ChronoUnit.DAYS.between(LocalDateTime.now(), mobileNetwork.getExpirationTime());
            if (surplusDaysCount >= 30) {
                vo.setSurplusDays(String.valueOf(surplusDaysCount));
                vo.setSurplusDaysColor("green");
            } else if (surplusDaysCount >= 7) {
                vo.setSurplusDays(String.valueOf(surplusDaysCount));
                vo.setSurplusDaysColor("yellow");
            } else if (surplusDaysCount >= 2) {
                vo.setSurplusDays(String.valueOf(surplusDaysCount));
                vo.setSurplusDaysColor("red");
            }
//        if (ObjectUtil.isNotEmpty(blackColor)) {
//            vo.setSurplusDaysColor("black");
//        }
        }

        return vo;
    }

    /**
     * 锁定账号
     *
     * @param dto 锁定账号参数
     */
    @Override
    public void lockAccount(AccountLockDTO dto) {
        List<Account> accounts = accountRepository.getService().listByIds(dto.getAccountIds());
        ArrayList<Account> accountArrayList = new ArrayList<>();
        Set<String> lockedAccountIds = new HashSet<>();
        if (ObjectUtil.isNotEmpty(accounts)) {
            for (Account account : accounts) {
                account.setIsLock(dto.getLock());
                accountArrayList.add(account);
                lockedAccountIds.add(String.valueOf(account.getId()));
            }
        }
        accountRepository.getService().updateBatchById(accountArrayList);

        // 账号锁定→设备池对应设备禁用；解锁不修改设备池状态
        if (CollUtil.isNotEmpty(lockedAccountIds) && Boolean.TRUE.equals(dto.getLock())) {
            deviceStatusService.disable(
                    DeviceStatusService.Scope.accounts(lockedAccountIds, null), "accountLock");
            log.info("账号锁定已同步设备池: accountIds={}", lockedAccountIds);
        }
    }

    /**
     * 批量删除账号
     *
     * @param dto 删除账号参数
     */
    @Override
    public void delAccounts(AccountDelDTO dto) {
        log.info("开始删除账号信息：{}", JSON.toJSONString(dto));

        // 查询待删除账号，剔除正在执行任务的账号
        List<Account> accounts = accountRepository.listAccounts(dto.getAccountIds());
        accounts.removeIf(account -> {
            if (account.getDeviceIdx() != null) {
                return redisUtil.hasKey(CURRENT_ACTIVE_TASK_LOCK.concat(account.getDeviceIdx()));
            }
            return false;
        });
        if (accounts.isEmpty()) {
            String message = messageSource.getMessage("account.delete.active.task",
                    null, "选择的账号中正在执行任务，请稍后再试", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        // 实际被删除的账号ID
        List<String> delAccountIds = accounts.stream().map(account -> String.valueOf(account.getId())).toList();

        // 删除账号的日程及其job平台任务
        deleteAccountSchedules(delAccountIds);

        // 删除账号前先解除设备与账号的绑定关系
        List<Account> boundAccounts = accounts.stream()
                .filter(AccountAdminServiceImpl::isDeviceBound)
                .toList();
        if (CollUtil.isNotEmpty(boundAccounts)) {
            unbindDeviceBeforeDelete(boundAccounts);
        }
        accountRepository.delBatchByIds(accounts.stream().map(Account::getId).toList());
        // 删除账号与分组的关联信息
        accountSuiteRepository.getMapper().delete(Wrappers.lambdaQuery(AccountSuiteOrg.class).in(AccountSuiteOrg::getAccountId, delAccountIds));
        // 删除选中账号中管理关系
        planRelRepository.getService().remove(Wrappers.lambdaQuery(SystemPlanRel.class).in(SystemPlanRel::getTargetId, delAccountIds));
        log.info("删除账号信息结束");
        // 删除账号采集的数据数据
        log.info("开始删除账号采集的数据数据");
        measurePointDataRepository.getService().remove(new LambdaQueryWrapper<MeasurePointData>().in(MeasurePointData::getAccountId, delAccountIds));
        log.info("删除账号采集的数据数据结束");
        log.info("开始删除账号采集的热帖数据");
        measureHotPostDataRepository.getService().remove(new LambdaQueryWrapper<MeasureHotPostData>().in(MeasureHotPostData::getAccountId, delAccountIds));
        log.info("删除账号采集的热帖数据结束");
    }

    /**
     * 删除账号的日程及其job平台任务
     * <p>
     * 日程按账号维度查询（含数据采集日程），连同job平台任务一起删除，
     * 同时清理延迟任务、任务记录等关联数据
     *
     * @param delAccountIds 被删除的账号ID
     */
    private void deleteAccountSchedules(List<String> delAccountIds) {
        // 账号关联的计划（取计划关联的日程ID，避免遗漏按账号查不到的日程）
        List<SystemPlanRel> planRels = iSystemPlanRelService.getBaseMapper().selectList(Wrappers.lambdaQuery(SystemPlanRel.class)
                .in(SystemPlanRel::getTargetId, delAccountIds).eq(SystemPlanRel::getState, PlanAccountState.ENABLE));

        // 账号的全部日程
        List<SystemTaskSchedule> schedules = taskScheduleRepository.getService()
                .list(new LambdaQueryWrapper<SystemTaskSchedule>().in(SystemTaskSchedule::getAccountId, delAccountIds));

        Set<String> scheduleIds = schedules.stream()
                .map(schedule -> String.valueOf(schedule.getId()))
                .collect(Collectors.toCollection(LinkedHashSet::new));
        planRels.stream()
                .map(SystemPlanRel::getScheduleId)
                .filter(Objects::nonNull)
                .map(String::valueOf)
                .forEach(scheduleIds::add);

        if (CollUtil.isEmpty(scheduleIds)) {
            log.info("账号无关联日程，无需清理job平台任务: accountIds={}", delAccountIds);
            return;
        }
        // 删除日程（连同job平台任务、延迟任务、任务记录）
        taskScheduleRepository.deleteBatchTaskSchedule(new ArrayList<>(scheduleIds));
        log.info("删除账号日程及job平台任务完成: accountIds={}, scheduleIds={}", delAccountIds, scheduleIds);
    }

    /**
     * 判断账号是否绑定了设备
     *
     * @param account 账号
     * @return true：账号已绑定设备
     */
    private static boolean isDeviceBound(Account account) {
        return (StrUtil.isNotBlank(account.getDeviceId()) && !"-".equals(account.getDeviceId()))
                || (StrUtil.isNotBlank(account.getDeviceIdx()) && !"-".equals(account.getDeviceIdx()));
    }

    /**
     * 设备ID是否可用（设备ID为设备表主键，仅数字可查询）
     *
     * @param deviceId 设备ID
     * @return true：设备ID有效
     */
    private static boolean isValidDeviceId(String deviceId) {
        return StrUtil.isNotBlank(deviceId) && !"-".equals(deviceId) && NumberUtil.isNumber(deviceId);
    }

    /**
     * 删除账号前解除设备与账号的绑定关系
     * <p>
     * 依次处理：删除设备与账号的绑定关系 → 清除账号上的设备信息 → 清除设备池中的账号信息 → 设备置为解绑中 → 发布设备解绑事件
     *
     * @param accounts 已绑定设备的账号
     */
    private void unbindDeviceBeforeDelete(List<Account> accounts) {
        for (Account account : accounts) {
            String deviceId = account.getDeviceId();
            try {
                // 删除设备与账号的绑定关系
                if (isValidDeviceId(deviceId)) {
                    mobileDeviceService.unbindByDeviceId(deviceId, account.getAppAccount());
                }
                // 清除账号上的设备信息
                accountRepository.unbindAccount(account);
                if (!isValidDeviceId(deviceId)) {
                    log.info("账号[{}]的设备ID[{}]无效，仅清除账号上的设备信息", account.getAppAccount(), deviceId);
                    continue;
                }
                // 清除设备池中该账号的绑定信息（字段不允许为空，用空串表示设备暂无账号）
                dispatchDevicePoolRepository.getService().update(
                        new LambdaUpdateWrapper<DispatchDevicePool>()
                                .eq(DispatchDevicePool::getAccountId, String.valueOf(account.getId()))
                                .set(DispatchDevicePool::getAccountId, "")
                                .set(DispatchDevicePool::getAccountName, ""));
                // 设备绑定状态置为解绑中，等待设备刷新
                mobileDeviceService.updateBind(deviceId, "UNBINDING");
                // 发布设备解绑事件，触发重启任务销毁检查（需在账号设备信息清除后发布）
                eventPublisher.publishEvent(new DeviceAccountUnboundEvent(deviceId, account.getAppAccount()));
                log.info("账号[{}]删除前已解除设备[{}]的绑定关系", account.getAppAccount(), deviceId);
            } catch (Exception e) {
                log.error("账号[{}]解除设备[{}]绑定关系异常: {}", account.getAppAccount(), deviceId, e.getMessage(), e);
            }
        }
    }

    /**
     * 批量解绑
     *
     * @param dto 解绑参数
     */
    @Override
    public void batchUnbindByProxyOrAccount(BatchUnbindDTO dto) {

        // 根据设备查代理
        List<MobileNetworkAssociation> mobileNetworkAssociations = mobileNetworkAssRepository.getService().list(new LambdaQueryWrapper<MobileNetworkAssociation>()
                .in(MobileNetworkAssociation::getPhoneId, dto.getDeviceIds()));


        // 根据设备查询账号
        List<Account> accounts = accountRepository.getService().list(new LambdaQueryWrapper<Account>().in(Account::getDeviceId, dto.getDeviceIds()));

        switch (dto.getType()) {
            case PROXY:
                unbindProxy(mobileNetworkAssociations, dto.getIsDel());
                break;
            case ACCOUNT:
                unbindAccount(accounts, dto.getIsDel());
                break;
            case ALL:
                unbindProxy(mobileNetworkAssociations, dto.getIsDel());
                unbindAccount(accounts, dto.getIsDel());
                break;
            default:
                log.info("未知解绑类型: " + dto.getType());
        }

    }

    /**
     * 批量解绑
     *
     * @param dto 解绑参数
     */
    @Override
    public void batchUnbind(AccountBatchUnbindDTO dto) {
        if (ObjectUtil.isEmpty(dto.getAccountIds())) {
            log.warn("批量解绑失败：账号ID列表为空");
            return;
        }

        log.info("开始批量解绑账号，账号IDs: {}", dto.getAccountIds());

        // 查询账号信息
        List<Account> accounts = accountRepository.getService().listByIds(dto.getAccountIds());
        if (ObjectUtil.isEmpty(accounts)) {
            log.warn("批量解绑失败：未找到对应的账号信息");
            return;
        }

        // 遍历账号进行解绑
        for (Account account : accounts) {
            try {
                // 调用设备服务解绑
                Boolean b = mobileDeviceService.unbindByDeviceId(
                        account.getDeviceId(), account.getAppAccount());
                if (!b) {
                    log.error("账号 {} 解绑设备失败", account.getAppAccount());
                    continue;
                }

                // 更新账号解绑信息
                accountRepository.unbindAccount(account);

                // 更新计划关联关系
                List<SystemPlanRel> rels = planRelRepository.list(
                        Wrappers.lambdaQuery(SystemPlanRel.class).eq(SystemPlanRel::getTargetId, account.getId()));
                if (ObjectUtil.isNotEmpty(rels)) {
                    rels.forEach(rel -> rel.setTargetValue(account.getAppAccount().concat("/-")));
                    planRelRepository.updateBatch(rels);
                }
                // 发布设备解绑事件，触发重启任务销毁检查
                eventPublisher.publishEvent(new DeviceAccountUnboundEvent(account.getDeviceId(), account.getAppAccount()));
                // 关闭数据采集计划
                eventPublisher.publishEvent(new AccountCollectionSwitchEvent(String.valueOf(account.getId()), false, null));
                // 更新设备绑定状态为UNBINDING
                if (StrUtil.isNotBlank(account.getDeviceId())) {
                    PageMobileDeviceDTO pageMobileDeviceDTO = mobileDeviceService.selectMobileById(account.getDeviceId());
                    if (ObjectUtil.isNotEmpty(pageMobileDeviceDTO)) {
                        MobileDevice bean = PropertyUtils.toBean(pageMobileDeviceDTO, MobileDevice.class);
                        bean.setIsBindAccount("UNBINDING");
                        mobileDeviceService.updateById(bean);
                        log.info("设备 {} 状态已更新为UNBINDING", account.getDeviceId());
                    }
                }

                log.info("账号 {} 解绑完成", account.getAppAccount());
            } catch (Exception e) {
                log.error("账号 {} 解绑异常: {}", account.getAppAccount(), e.getMessage(), e);
            }
        }

        log.info("批量解绑完成，共处理 {} 个账号", accounts.size());
        reportBatchFinished("BATCH_UNBIND", accounts.size());
    }

    private static String operationText(String op) {
        return switch (op) {
            case "BATCH_UNBIND" -> "批量解绑账号";
            case "BATCH_IMPORT" -> "批量导入账号";
            default -> "批量操作";
        };
    }

    private void reportBatchFinished(String operation, int count) {
        try {
            Long loginUserId = SecurityUtils.getUserId();
            String userId = loginUserId == null ? "1" : String.valueOf(loginUserId);
            NoticeReportParam param = new NoticeReportParam();
            String batchId = java.util.UUID.randomUUID().toString();
            param.setEventId("n6-" + operation + "-" + batchId);
            param.setNoticeType("N6");
            param.setPhase("open");
            param.setStage(2);
            param.setLevel("NEUTRAL");
            param.setTitle("批量操作已完成");
            param.setImpactText(operationText(operation) + "，共处理 " + count + " 个账号");
            param.setActionText("查看结果");
            param.setBizType("batch");
            param.setBizId(batchId);
            param.setAggregationKey("N6:batch:" + operation + ":" + batchId);
            param.setReasonCode("BATCH_FINISHED");
            param.setBizLink("/Account");
            param.setBadge(false);
            param.setTargetUserIds(List.of(userId));
            noticeCenterServiceProvider.getObject().report(param);
        } catch (Exception e) {
            log.warn("N6 批量操作完成通知失败, operation={}", operation, e);
        }
    }

    /**
     * 解绑代理
     *
     * @param mobileNetworkAssociations 代理关联列表
     * @param isDel                     是否删除代理配置
     */
    private void unbindProxy(List<MobileNetworkAssociation> mobileNetworkAssociations, Boolean isDel) {
        if (ObjectUtil.isEmpty(mobileNetworkAssociations)) {
            return;
        }

        Set<Long> networkIds = new HashSet<>();

        for (MobileNetworkAssociation mobileNetworkAssociation : mobileNetworkAssociations) {
            networkIds.add(mobileNetworkAssociation.getNetworkId());

            MobileNetworkUnbindDTO mobileNetworkUnbindDTO = new MobileNetworkUnbindDTO();
            mobileNetworkUnbindDTO.setId(String.valueOf(mobileNetworkAssociation.getNetworkId()));
            mobileNetworkUnbindDTO.setAssIds(List.of(String.valueOf(mobileNetworkAssociation.getId())));
            networkService.unbindNetwork(mobileNetworkUnbindDTO);
        }

        if (Boolean.TRUE.equals(isDel)) {
            long count = mobileNetworkAssRepository.getService().count(
                    new LambdaQueryWrapper<MobileNetworkAssociation>()
                            .in(MobileNetworkAssociation::getNetworkId, networkIds)
            );
            if (count == 0) {
                mobileNetworkRepository.getService().removeByIds(networkIds);
                log.info("删除代理配置成功，代理ID: {}", networkIds);
            } else {
                log.info("代理仍存在绑定关系，跳过删除，代理ID: {}", networkIds);
            }
        }
    }

    /**
     * 解绑账号
     *
     * @param accounts 账号列表
     * @param isDel    是否删除账号
     */
    private void unbindAccount(List<Account> accounts, Boolean isDel) {
        if (ObjectUtil.isEmpty(accounts)) {
            return;
        }

        List<Account> list = accounts.stream().filter(account -> !"_".equals(account.getDeviceId())).toList();
        if (ObjectUtil.isEmpty(list)) {
            return;
        }

        // 解绑
        AccountBatchUnbindDTO accountBatchUnbindDTO = new AccountBatchUnbindDTO();
        accountBatchUnbindDTO.setAccountIds(list.stream().map(Account::getId).map(String::valueOf).toList());
        this.batchUnbind(accountBatchUnbindDTO);

        if (Boolean.TRUE.equals(isDel)) {
            AccountDelDTO accountDelDTO = new AccountDelDTO();
            accountDelDTO.setAccountIds(list.stream().map(Account::getId).map(String::valueOf).toList());
            this.delAccounts(accountDelDTO);
        }
    }

    /**
     * 批量添加标签
     *
     * @param dto 批量添加标签参数
     */
    @Override
    public String addTag(AccountTagDTO dto) {
        // 校验标签是否重复，重复则抛出异常
        long count = accountTagRepository.getService().count(new LambdaQueryWrapper<AccountTag>().eq(AccountTag::getTagName, dto.getTagName()));
        if (count > 0) {
            String message = messageSource.getMessage("account.tag.repeated",
                    null, "标签重复", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        // 新增标签
        AccountTag accountTag = new AccountTag();
        accountTag.setTagName(dto.getTagName());
        accountTagRepository.getService().save(accountTag);
        return accountTag.getId().toString();
    }


    /**
     * 账号绑定标签
     *
     * @param dto 绑定参数
     */
    @Override
    public void editTag(AccountTagUpdateDTO dto) {
        if (StrUtil.isBlank(dto.getAccountId()) || CollUtil.isEmpty(dto.getTagIds())) {
            return;
        }

        Long accountId = Long.parseLong(dto.getAccountId());

        // 先删除该账号原有的所有标签关联
        accountTagOrgRepository.getService().remove(
                new LambdaQueryWrapper<AccountTagOrg>()
                        .eq(AccountTagOrg::getAccountId, accountId));

        // 查询标签名称
        List<AccountTag> accountTags = accountTagRepository.getService().listByIds(dto.getTagIds());
        if (CollUtil.isEmpty(accountTags)) {
            return;
        }

        // 批量插入新的标签关联
        List<AccountTagOrg> tagOrgList = accountTags.stream().map(tag -> {
            AccountTagOrg tagOrg = new AccountTagOrg();
            tagOrg.setTagName(tag.getTagName());
            tagOrg.setAccountId(accountId);
            tagOrg.setTagId(tag.getId());
            return tagOrg;
        }).toList();

        accountTagOrgRepository.getService().saveBatch(tagOrgList);
    }


    /**
     * 批量删除标签
     *
     * @param dto 批量删除标签参数
     */
    @Override
    public void delTag(AccountTagDelDTO dto) {
        // 删除关联
        List<AccountTagOrg> accountTagOrgs = accountTagOrgRepository.list(new LambdaQueryWrapper<AccountTagOrg>().eq(AccountTagOrg::getTagId, dto.getTagId()));
        if (CollUtil.isNotEmpty(accountTagOrgs)){
            accountTagOrgRepository.getService().removeBatchByIds(accountTagOrgs);
        }
        AccountTag accountTag = accountTagRepository.getById(dto.getTagId());
        if (ObjectUtil.isNotEmpty(accountTag)) {
            accountTagRepository.delById(accountTag.getId());
        }
    }

    /**
     * 查询标签
     *
     * @param dto 查询标签参数
     * @return 标签列表
     */
    @Override
    public List<AccountTagVO> queryTags(AccountTagQueryDTO dto) {
        List<AccountTag> tags = accountTagRepository.list(
                Wrappers.lambdaQuery(AccountTag.class)
                        .like(ObjectUtil.isNotEmpty(dto.getTagName()), AccountTag::getTagName, dto.getTagName())
                        .orderByDesc(AccountTag::getCreateTime)
        );
        if (ObjectUtil.isEmpty(tags)) {
            return List.of();
        }
        return tags.stream().map(tag -> {
            AccountTagVO tagVO = new AccountTagVO();
            tagVO.setTagId(tag.getId().toString());
            tagVO.setTagName(tag.getTagName());
            return tagVO;
        }).toList();
    }

    /**
     * 按设备 ID 批量 + 应用 ID 查询绑定的账号信息（登录任务回填用）。
     * <p>
     * 数据权限复用 {@code accountList} 的口径：非管理员只能看「自己创建」或「user_account 绑定给自己」的账号。
     * 查询条件按字符串 device_id 归一化比较（设备 ID 在前端有 number / string 两种形态）。
     */
    @Override
    public List<AccountDeviceAccountVO> accountListByDevice(AccountDeviceQueryDTO dto) {
        List<String> deviceIds = normalizeDeviceIds(dto == null ? null : dto.getDeviceIds());
        Long appId = dto == null ? null : parseAppId(dto.getAppId());
        if (deviceIds.isEmpty() || appId == null) {
            return List.of();
        }

        LambdaQueryWrapper<Account> queryWrapper = Wrappers.<Account>lambdaQuery()
                .in(Account::getDeviceId, deviceIds)
                .eq(Account::getAppId, appId)
                // 同设备同应用可能多条（文档 §3.4）：按更新时间倒序，再按 id 倒序兜底
                .orderByDesc(Account::getUpdateTime)
                .orderByDesc(Account::getId);

        Long userId = SecurityUtils.getUserId();
        if (!SecurityUtils.isAdmin(userId)) {
            List<Long> userAccountIds = userAccountRepository.list(new LambdaQueryWrapper<UserAccount>()
                            .eq(UserAccount::getUserId, userId))
                    .stream()
                    .map(UserAccount::getAccountId)
                    .toList();
            queryWrapper.and(wrapper -> wrapper
                    .eq(Account::getCreatorId, userId.toString())
                    .or()
                    .in(!userAccountIds.isEmpty(), Account::getId, userAccountIds));
        }

        List<Account> accounts = accountRepository.list(queryWrapper);
        if (CollUtil.isEmpty(accounts)) {
            return List.of();
        }
        return accounts.stream().map(AccountAdminServiceImpl::toAccountDeviceVO).collect(Collectors.toList());
    }

    /**
     * 设备 ID 归一化：去 null / 去首尾空白 / 去空串 / 去重，保序。
     */
    static List<String> normalizeDeviceIds(List<String> deviceIds) {
        if (CollUtil.isEmpty(deviceIds)) {
            return List.of();
        }
        return deviceIds.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(StrUtil::isNotBlank)
                .distinct()
                .toList();
    }

    /**
     * 解析应用 ID（兼容 number / string 入参）；非法返回 null。
     */
    static Long parseAppId(String appId) {
        if (StrUtil.isBlank(appId)) {
            return null;
        }
        try {
            return Long.parseLong(appId.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * {@code Account} → 登录任务回填用 VO。
     */
    static AccountDeviceAccountVO toAccountDeviceVO(Account account) {
        AccountDeviceAccountVO vo = new AccountDeviceAccountVO();
        vo.setDeviceId(account.getDeviceId());
        vo.setAccountId(account.getId());
        vo.setAppId(account.getAppId());
        vo.setAppAccount(account.getAppAccount());
        vo.setAccountPasswd(account.getAccountPasswd());
        vo.setTwiceCheck(account.getTwiceCheck());
        vo.setAppName(account.getAppName());
        vo.setDeviceIp(account.getDeviceIp());
        vo.setDeviceIdx(account.getDeviceIdx());
        return vo;
    }
}

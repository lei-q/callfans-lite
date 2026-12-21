package cn.callfans.social.api.config.server.impl.network;


import cn.callfans.commons.config.DB;
import cn.callfans.commons.core.domain.model.LoginUser;
import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.utils.EmptyUtil;
import cn.callfans.commons.utils.I18nUtils;
import cn.callfans.commons.utils.SecurityUtils;
import cn.callfans.commons.utils.StringUtils;
import cn.callfans.commons.utils.bean.PropertyUtils;
import cn.callfans.framework.cache.RedisUtil;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.arm.IArmNodesService;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.mobile.api.service.device.dto.PageDeviceByUserIdDTO;
import cn.callfans.mobile.api.service.device.param.SelectDeviceByUserIdParam;
import cn.callfans.mobile.server.impl.device.cloud.CloudPhoneProxyService;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudProxyResultVO;
import cn.callfans.social.api.config.api.dto.network.*;
import cn.callfans.social.api.config.api.entities.*;
import cn.callfans.social.api.config.api.enums.*;
import cn.callfans.social.api.config.api.repository.*;
import cn.callfans.social.api.config.api.service.network.NetworkService;
import cn.callfans.social.api.config.api.utils.IpUtil;
import cn.callfans.social.api.config.api.utils.RedisKeyUtils;
import cn.callfans.social.api.config.api.vo.network.*;
import cn.callfans.social.api.config.server.forest.CloudFutureClient;
import cn.callfans.social.api.config.server.forest.ProtocolClient;
import cn.callfans.social.api.config.server.forest.ProxyClient;
import cn.callfans.social.api.config.server.forest.RouteManager;
import cn.callfans.social.api.config.server.forest.cloud.CloudFutureResp;
import cn.callfans.social.api.config.server.impl.network.aibox.AiboxProxyVerifier;
import cn.callfans.social.api.config.server.forest.protocol.*;
import cn.callfans.social.api.config.server.listener.excel.model.NetworkExcelModel;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import com.alibaba.excel.EasyExcel;
import com.alibaba.excel.metadata.data.CellData;
import com.alibaba.excel.metadata.Head;
import com.alibaba.excel.write.handler.AbstractCellWriteHandler;
import com.alibaba.excel.write.handler.context.CellWriteHandlerContext;
import com.alibaba.excel.write.metadata.holder.WriteSheetHolder;
import com.alibaba.excel.write.metadata.holder.WriteTableHolder;
import com.alibaba.excel.write.style.column.LongestMatchColumnWidthStyleStrategy;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Workbook;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.toolkit.ChainWrappers;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.gy.android.cmd.ConnectCmd;
import com.gy.android.cmdexec.ExecResult;
import com.gy.android.cmdexec.local.ExecLocal;
import com.gy.oss.OssUtil;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.formula.functions.T;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.ObjectUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static cn.callfans.social.api.config.api.enums.MobileNetworkEnum.*;

@Service
@DS(DB.CS)

@Slf4j
public class NetworkServiceImpl implements NetworkService {

    @Resource
    private MobileNetworkRepository mobileNetworkRepository;

    @Resource
    private org.springframework.beans.factory.ObjectProvider<cn.callfans.mobile.api.service.notice.INoticeCenterService> noticeCenterServiceProvider;

    @Resource
    private IMobileDeviceService mobileDeviceService;

    @Resource
    private MobileNetworkAssRepository mobileNetworkAssRepository;

    @Resource
    private MessageSource messageSource;

    @Resource
    private ProtocolClient protocolClient;

    @Value("${callfans.protocol.host:0.0.0.0}")
    private String address;

    @Value("${callfans.protocol.port:8080}")
    private Integer portValue;

    @Resource
    private IArmNodesService armNodesService;

    @Resource
    private CloudFutureClient cloudFutureClient;

    /**
     * 云机代理启停服务（走云 IaaS 开放平台 phone/proxy/start、phone/proxy/stop）
     */
    @Resource
    private CloudPhoneProxyService cloudPhoneProxyService;

    @Resource
    private ProxyClient proxyClient;

    @Resource
    private RouteManager routeManager;

    /**
     * AIBOX_L02 代理生效校验器（dump 回读 + 出口 IP 比对）
     */
    @Resource
    private AiboxProxyVerifier aiboxProxyVerifier;

    /**
     * 启用代理前是否要求「平台侧能经该代理出网」。
     * <p>
     * 默认 true：平台都连不通的代理，下发到设备上也不会有流量，属于死代理，
     * 应当在动设备之前就整体拦掉。特殊网络环境（平台与设备出网路径不同）可关闭。
     */
    @Value("${proxy.precheck.exit-ip-required:true}")
    private boolean proxyPrecheckRequired;

    @Value("${callfans.protocol.cloud-host:0.0.0.0}")
    private String cloudAddress;

    @Value("${callfans.protocol.cloud-port:8080}")
    private Integer cloudPortValue;

    @Value("${callfans.protocol.cloud-proxy-port:8081}")
    private Integer cloudProxyPort;

    @Resource
    private AccountRepository accountRepository;

    @Resource
    private ProxySuiteRepository proxySuiteRepository;

    @Resource
    private MobileSuiteRepository mobileSuiteRepository;

    @Resource
    private UserNetworkRepository userNetworkRepository;

    @Resource
    private OssUtil minioClient;

    @Resource
    private ImportDataTaskRepository importDataTaskRepository;

    @Resource
    private RedisUtil redisUtil;

    private static final String BUCKET_NAME = "temp-file";
    private static final String NETWORK_TEST_CACHE_KEY = "network:test:result";
    private static final String PROXY_TEST_URL = "http://ipinfo.io/json";

    /**
     * 代理分页
     *
     * @param dto 查询参数
     * @return 结果
     */
    @Override
    public Page<MobileNetworkVO> findPage(MobileNetworkPageDTO dto) {

        List<String> proxyIds = new ArrayList<>();

        if (Objects.isNull(dto.getAreas()) && StrUtil.isNotBlank(dto.getArea())) {
            dto.setAreas(List.of(dto.getArea()));
        }
        boolean hasValidSuite;
        if (ObjectUtil.isNotEmpty(dto.getSuiteIds())) {
            List<ProxySuite> proxySuites = proxySuiteRepository.getService().list(new LambdaQueryWrapper<ProxySuite>().in(ProxySuite::getSuiteId, dto.getSuiteIds()));
            proxyIds = proxySuites.stream().map(ProxySuite::getProxyId).map(String::valueOf).toList();
            hasValidSuite = CollUtil.isNotEmpty(proxyIds);
        } else {
            hasValidSuite = false;
        }

        List<Long> netIds = new ArrayList<>();
        boolean phoneIpExists = false;
        boolean deviceIdsExists = false;

        if (StrUtil.isNotBlank(dto.getPhoneIp())) {
            List<MobileNetworkAssociation> associations = mobileNetworkAssRepository.getService().list(
                    Wrappers.lambdaQuery(MobileNetworkAssociation.class)
                            .like(EmptyUtil.isNotNullOrEmpty(dto.getPhoneIp()), MobileNetworkAssociation::getPhoneIp, dto.getPhoneIp())
            );
            if (CollUtil.isNotEmpty(associations)) {
                netIds.addAll(associations.stream().map(MobileNetworkAssociation::getNetworkId).toList());
                phoneIpExists = true;
            }
        }

        // 设备 ID 集合查询:走 social_mobile_network_association.phone_id IN (deviceIds) → networkId,
        // 任一设备命中即保留该网络。只取 deleted=0 的有效关联,避免软删脏数据干扰。
        if (CollUtil.isNotEmpty(dto.getDeviceIds())) {
            List<MobileNetworkAssociation> associations = mobileNetworkAssRepository.getService().list(
                    Wrappers.lambdaQuery(MobileNetworkAssociation.class)
                            .in(MobileNetworkAssociation::getPhoneId, dto.getDeviceIds())
                            .eq(MobileNetworkAssociation::getDeleted, 0)
            );
            if (CollUtil.isNotEmpty(associations)) {
                netIds.addAll(associations.stream().map(MobileNetworkAssociation::getNetworkId).toList());
                deviceIdsExists = true;
            }
        }

        // 代理 id 集合查询:DTO 传的是 MobileNetwork.id 字符串(防 JS 长整数丢精度)。
        // 必须先求值成 List<Long>,因为 MyBatis-Plus 的 .in(condition,col,val) 会先求 val 再判 condition,
        // 直接传 dto.getProxyIds().stream() 会在 proxyIds=null 时 NPE。预解析后默认 null,
        // 与 .in(...) 的 guard 配合跳过过滤,参考上面 netIds 的处理。
        List<Long> proxyIdFilter = null;
        if (CollUtil.isNotEmpty(dto.getProxyIds())) {
            proxyIdFilter = dto.getProxyIds().stream().map(Long::valueOf).toList();
        }

        QueryWrapper<MobileNetwork> queryWrapper = new QueryWrapper<>();
        List<String> finalProxyIds = proxyIds;
        queryWrapper.lambda()
                .like(EmptyUtil.isNotNullOrEmpty(dto.getIp()), MobileNetwork::getIp, dto.getIp())
                .and(CollUtil.isNotEmpty(dto.getAreas()), wrapper -> {
                    for (int i = 0; i < dto.getAreas().size(); i++) {
                        String area = dto.getAreas().get(i);
                        if (i == 0) {
                            wrapper.like(MobileNetwork::getArea, area);
                        } else {
                            wrapper.or().like(MobileNetwork::getArea, area);
                        }
                    }
                })
                .and(StrUtil.isNotBlank(dto.getPhoneIp()) && !phoneIpExists, wrapper -> wrapper.apply("1 = 0"))
                .and(CollUtil.isNotEmpty(dto.getDeviceIds()) && !deviceIdsExists, wrapper -> wrapper.apply("1 = 0"))
                .in(EmptyUtil.isNotNullOrEmpty(netIds), MobileNetwork::getId, netIds)
                .apply(EmptyUtil.isNotNullOrEmpty(dto.getAgreement()),
                        "UPPER(agreement) = '" + StrUtil.trimToEmpty(dto.getAgreement()).toUpperCase() + "'")
                .eq(EmptyUtil.isNotNullOrEmpty(dto.getNetworkStatus()), MobileNetwork::getNetworkStatus, dto.getNetworkStatus())
                .eq(EmptyUtil.isNotNullOrEmpty(dto.getNetworkStatus()), MobileNetwork::getNetworkStatus, dto.getNetworkStatus())
                .apply(dto.getIsNearExpire(), "network_status <> 'ARREARAGE' and network_status <> 'INVALID'" +
                        " and expiration_time >= now() and TIMESTAMPDIFF(MINUTE, now(), expiration_time) <= 21600")
                .and(EmptyUtil.isNotNullOrEmpty(dto.getProxy()), wrapper -> wrapper
                        .like(StrUtil.isNotBlank(dto.getProxy()), MobileNetwork::getProxyAddr, dto.getProxy())
                        .or()
                        .like(StrUtil.isNotBlank(dto.getProxy()), MobileNetwork::getUsername, dto.getProxy())
                        .or()
                        .like(StrUtil.isNotBlank(dto.getProxy()), MobileNetwork::getProxyLinkIp, dto.getProxy())
                        .or()
                        .like(StrUtil.isNotBlank(dto.getProxy()), MobileNetwork::getProxyLinkPort, dto.getProxy())
                        .or()
                        .like(StrUtil.isNotBlank(dto.getProxy()), MobileNetwork::getIp, dto.getProxy())
                        .or()
                        .like(StrUtil.isNotBlank(dto.getProxy()), MobileNetwork::getRemark, dto.getProxy())
                )
                .and(
                        ObjectUtil.isNotEmpty(dto.getSuiteIds()),
                        wrapper -> {
                            if (!hasValidSuite) {
                                wrapper.apply("1 = 0");
                            } else {
                                wrapper.in(MobileNetwork::getId, finalProxyIds);
                            }
                        }
                )
                // 代理 id 集合查询:proxyIdFilter 已在上方预解析为 List<Long>(默认 null),
                // 此处直接传引用即可,避免链式 stream() 求值在 proxyIds=null 时触发 NPE。
                .in(CollUtil.isNotEmpty(proxyIdFilter),
                        MobileNetwork::getId,
                        proxyIdFilter);

        Long userId = SecurityUtils.getUserId();
        if (!SecurityUtils.isAdmin(userId)) {
            List<Long> userNetworkIds = userNetworkRepository.getService().list(
                            new LambdaQueryWrapper<UserNetwork>()
                                    .eq(UserNetwork::getUserId, userId))
                    .stream()
                    .map(UserNetwork::getNetworkId)
                    .toList();

            List<Long> createdNetworkIds = mobileNetworkRepository.getService().list(
                            new LambdaQueryWrapper<MobileNetwork>()
                                    .eq(MobileNetwork::getCreatorId, userId))
                    .stream()
                    .map(MobileNetwork::getId)
                    .toList();

            Set<Long> allowedNetworkIds = new HashSet<>();
            allowedNetworkIds.addAll(userNetworkIds);
            allowedNetworkIds.addAll(createdNetworkIds);

            if (allowedNetworkIds.isEmpty()) {
                queryWrapper.apply("1 = 0");
            } else {
                queryWrapper.lambda().in(MobileNetwork::getId, allowedNetworkIds);
            }
        }

        if (Objects.nonNull(dto.getSortType())) {
            if (AccountSortTypeEnum.RISK.equals(dto.getSortType())) {
                queryWrapper.last("ORDER BY \n" +
                        "CASE \n" +
                        "    -- 1. 黑色：已禁用（仅针对启用状态的网络）\n" +
                        "    WHEN social_mobile_network.operation_status = 'true' AND EXISTS (\n" +
                        "        SELECT 1 FROM social_mobile_network_association mna \n" +
                        "        LEFT JOIN social_account a ON CAST(a.device_id AS CHAR) = CAST(mna.phone_id AS CHAR) \n" +
                        "        WHERE mna.network_id = social_mobile_network.id AND a.risk_level = 'DISABLE'\n" +
                        "    ) THEN 5 \n" +
                        "    -- 2. 灰色：未启用 或 0 条绑定\n" +
                        "    WHEN social_mobile_network.operation_status = 'false' THEN 1 \n" +
                        "    WHEN (SELECT COUNT(*) FROM social_mobile_network_association mna WHERE mna.network_id = social_mobile_network.id) = 0 THEN 1 \n" +
                        "    -- 3. 绿色：1 条绑定\n" +
                        "    WHEN (SELECT COUNT(*) FROM social_mobile_network_association mna WHERE mna.network_id = social_mobile_network.id) = 1 THEN 2 \n" +
                        "    -- 4. 黄色：2~3 条绑定\n" +
                        "    WHEN (SELECT COUNT(*) FROM social_mobile_network_association mna WHERE mna.network_id = social_mobile_network.id) BETWEEN 2 AND 3 THEN 3 \n" +
                        "    -- 5. 红色：≥4 条绑定\n" +
                        "    WHEN (SELECT COUNT(*) FROM social_mobile_network_association mna WHERE mna.network_id = social_mobile_network.id) >= 4 THEN 4 \n" +
                        "    ELSE 6 \n" +
                        "END ASC, \n" +
                        "create_time DESC");
            } else if (AccountSortTypeEnum.TIME.equals(dto.getSortType())) {
                queryWrapper.last("ORDER BY create_time DESC");
            }
        } else {
            queryWrapper.last("ORDER BY create_time DESC, id DESC");
        }

        Page<MobileNetwork> networkPage = new Page<>(dto.getCurrent(), dto.getSize());
        Page<MobileNetwork> page = mobileNetworkRepository.getService().page(networkPage, queryWrapper);
        LocalDateTime now = LocalDateTime.now();

        List<Long> networkIds = page.getRecords().stream()
                .map(MobileNetwork::getId)
                .toList();

        Map<Long, List<ProxySuite>> proxySuiteMap = new HashMap<>();
        if (CollUtil.isNotEmpty(networkIds)) {
            List<ProxySuite> allProxySuites = proxySuiteRepository.getService().list(
                    new LambdaQueryWrapper<ProxySuite>()
                            .in(ProxySuite::getProxyId, networkIds)
            );
            proxySuiteMap = allProxySuites.stream()
                    .collect(Collectors.groupingBy(ProxySuite::getProxyId));
        }

        Map<Long, MobileSuite> suiteMap = new HashMap<>();
        if (!proxySuiteMap.isEmpty()) {
            Set<Long> suiteIds = proxySuiteMap.values().stream()
                    .flatMap(List::stream)
                    .map(ProxySuite::getSuiteId)
                    .collect(Collectors.toSet());
            if (!suiteIds.isEmpty()) {
                List<MobileSuite> suites = mobileSuiteRepository.getService().listByIds(suiteIds);
                suiteMap = suites.stream()
                        .collect(Collectors.toMap(MobileSuite::getId, s -> s));
            }
        }

        Map<Long, List<ProxySuite>> finalProxySuiteMap = proxySuiteMap;
        Map<Long, MobileSuite> finalSuiteMap = suiteMap;
        return (Page<MobileNetworkVO>) page.convert(mobileNetwork -> {
            List<MobileNetworkAssociation> associations = mobileNetworkAssRepository.list(
                    Wrappers.<MobileNetworkAssociation>lambdaQuery()
                            .eq(MobileNetworkAssociation::getNetworkId, mobileNetwork.getId())
            );

            String networkLink = mobileNetwork.getNetworkLink();
            NetworkLinkDTO networkLinkDTO = new NetworkLinkDTO();
            networkLinkDTO.setNetworkLink(networkLink);
            ProxySplitLinkVO proxySplitLinkVO = this.splitLink(networkLinkDTO);

            List<MobileNetworkVO.PhoneInfo> phones = new ArrayList<>();
            List<String> phoneIds = associations.stream()
                    .map(MobileNetworkAssociation::getPhoneId)
                    .filter(Objects::nonNull)
                    .toList();

            Map<Long, MobileDevice> deviceMap;
            if (!phoneIds.isEmpty()) {
                List<MobileDevice> devices = mobileDeviceService.listByIds(phoneIds);
                deviceMap = devices.stream()
                        .collect(Collectors.toMap(MobileDevice::getId, device -> device));
            } else {
                deviceMap = new HashMap<>();
            }

            List<String> appAccounts = new ArrayList<>();
            List<Account> accounts;
            if (!phoneIds.isEmpty()) {
                accounts = accountRepository.getService().list(new LambdaQueryWrapper<Account>().in(Account::getDeviceId, phoneIds));
            } else {
                accounts = new ArrayList<>();
            }
            if (ObjectUtil.isNotEmpty(accounts)) {
                List<String> accountApplist = accounts.stream().filter(account -> !account.getDeviceId().equals("-")).map(Account::getAppAccount).toList();
                appAccounts.addAll(accountApplist);
            }

            AtomicBoolean hasDisabledAccount = new AtomicBoolean(false);
            List<MobileNetworkAssociation> associationList = mobileNetworkAssRepository.list(
                    Wrappers.<MobileNetworkAssociation>lambdaQuery()
                            .eq(MobileNetworkAssociation::getNetworkId, mobileNetwork.getId())
                            .inSql(MobileNetworkAssociation::getNetworkId,
                                    "SELECT id FROM social_mobile_network WHERE operation_status = 'true' and deleted=0")
            );
            associations.forEach(association -> {
                MobileNetworkVO.PhoneInfo phone = PropertyUtils.copy(association, MobileNetworkVO.PhoneInfo.class);
                phone.setAssId(association.getId().toString());
                phone.setPhoneIp(association.getPhoneIp());
                phone.setPhoneId(association.getPhoneId());

                Long phoneId = Long.valueOf(association.getPhoneId());

                MobileDevice mobileDevice = deviceMap.get(phoneId);
                if (ObjectUtil.isNotEmpty(mobileDevice)) {
                    phone.setDeviceIdx(mobileDevice.getDeviceIdx());
                    phone.setDeviceNum(mobileDevice.getDeviceNo());
                    phone.setDeviceAliases(mobileDevice.getDeviceAliases());
                    phone.setConnIp(mobileDevice.getConnIp());
                    phone.setConnPort(mobileDevice.getConnPort());
                    phone.setDeviceStatus(mobileDevice.getDeviceStatus());
                }
                phones.add(phone);
            });

            associationList.forEach(association -> {
                Long phoneId = Long.valueOf(association.getPhoneId());
                List<Account> accountList = accountRepository.getService().list(new LambdaQueryWrapper<Account>().eq(Account::getDeviceId, phoneId));

                if (ObjectUtil.isNotEmpty(accountList)) {
                    boolean hasDisable = accountList.stream()
                            .anyMatch(account -> RiskLevel.DISABLE.toString().equals(account.getRiskLevel()));
                    if (hasDisable) {
                        hasDisabledAccount.set(true);
                    }
                }
            });

            // 一个代理可属于多个分组，这里返回全部分组
            List<ProxySuite> proxySuites = finalProxySuiteMap.get(mobileNetwork.getId());
            List<String> suiteIdList = new ArrayList<>();
            List<String> suiteNameList = new ArrayList<>();
            if (CollUtil.isNotEmpty(proxySuites)) {
                for (ProxySuite proxySuite : proxySuites) {
                    MobileSuite suite = finalSuiteMap.get(proxySuite.getSuiteId());
                    if (suite != null) {
                        suiteIdList.add(String.valueOf(suite.getId()));
                        suiteNameList.add(suite.getSuiteName());
                    }
                }
            }

            MobileNetworkVO.MobileNetworkVOBuilder builder = MobileNetworkVO.builder()
                    .id(String.valueOf(mobileNetwork.getId()))
                    .ip(mobileNetwork.getIp())
                    .area(mobileNetwork.getArea())
                    .phones(phones)
                    .agreement(mobileNetwork.getAgreement())
                    .isNearExpire(!ARREARAGE.equals(mobileNetwork.getNetworkStatus()) && !INVALID.equals(mobileNetwork.getNetworkStatus())
                            && ChronoUnit.MINUTES.between(now, mobileNetwork.getExpirationTime()) <= 21600)
                    .networkStatus(mobileNetwork.getNetworkStatus())
                    .networkStatusName(messageSource.getMessage(
                            mobileNetwork.getNetworkStatus().getContent(),
                            null,
                            mobileNetwork.getNetworkStatus().getContent(),
                            LocaleContextHolder.getLocale()))
                    .expirationTime(mobileNetwork.getExpirationTime())
                    .networkLink(mobileNetwork.getNetworkLink())
                    .operationStatus(Boolean.valueOf(mobileNetwork.getOperationStatus()))
                    .remark(mobileNetwork.getRemark())
                    .suiteId(suiteIdList)
                    .suiteName(suiteNameList)
                    .agreementName(mobileNetwork.getAgreement() != null ?
                            messageSource.getMessage(
                                    mobileNetwork.getAgreement().getContent(),
                                    null,
                                    mobileNetwork.getAgreement().getContent(),
                                    LocaleContextHolder.getLocale()) : "")
                    .createTime(mobileNetwork.getCreateTime());

            if (proxySplitLinkVO != null) {
                builder.proxyLinkIp(proxySplitLinkVO.getProxyLinkIp())
                        .proxyLinkPort(proxySplitLinkVO.getProxyLinkPort())
                        .username(proxySplitLinkVO.getUsername())
                        .password(proxySplitLinkVO.getPassword());
            }

            if (ProtocolTypeEnum.VMESS.equals(mobileNetwork.getAgreement())) {
                if (StrUtil.isNotBlank(mobileNetwork.getProxyAddr())) {
                    String proxyAddr = mobileNetwork.getProxyAddr();
                    String ipPort = proxyAddr.contains("://") ? proxyAddr.substring(proxyAddr.indexOf("://") + 3) : proxyAddr;
                    int lastColonIndex = ipPort.lastIndexOf(":");
                    if (lastColonIndex > 0) {
                        String ip = ipPort.substring(0, lastColonIndex);
                        String port = ipPort.substring(lastColonIndex + 1);
                        builder.proxyLinkIp(ip).proxyLinkPort(port);
                    }
                }
            }

            builder.appAccounts(appAccounts);
            builder.username(mobileNetwork.getUsername()).password(mobileNetwork.getPassword()).proxyLinkPort(mobileNetwork.getProxyLinkPort());
            MobileNetwork network = mobileNetworkRepository.getService().getOne(new LambdaQueryWrapper<MobileNetwork>()
                    .eq(MobileNetwork::getOperationStatus, "true")
                    .eq(MobileNetwork::getId, mobileNetwork.getId()));

            long count = 0;

            if (ObjectUtil.isNotEmpty(network)) {
                count = mobileNetworkAssRepository.getService().count(new LambdaQueryWrapper<MobileNetworkAssociation>()
                        .eq(MobileNetworkAssociation::getNetworkId, network.getId()));
            }

            if (hasDisabledAccount.get()) {
                builder.riskTips("已禁用").color("black");
            } else if (count == 0) {
                builder.riskTips("未使用").color("gray");
            } else if (count == 1) {
                builder.riskTips("无风险").color("green");
            } else if (count >= 2 && count <= 3) {
                builder.riskTips("低风险").color("yellow");
            } else if (count >= 4) {
                builder.riskTips("高风险").color("red");
            }
            builder.bandingCount(String.valueOf(count));

            long surplusDaysCount = ChronoUnit.DAYS.between(now, mobileNetwork.getExpirationTime());
            if (hasDisabledAccount.get()) {
                builder.surplusDaysColor("black");
            } else if (surplusDaysCount >= 30) {
                builder.surplusDaysColor("green");
            } else if (surplusDaysCount >= 7) {
                builder.surplusDaysColor("yellow");
            } else if (surplusDaysCount >= 2) {
                builder.surplusDaysColor("red");
            }
            builder.surplusDays(String.valueOf(surplusDaysCount));

            Object availableObj = redisUtil.hget(NETWORK_TEST_CACHE_KEY, String.valueOf(mobileNetwork.getId()));
            if (availableObj instanceof Boolean) {
                builder.available((Boolean) availableObj);
            }

            return builder.build();
        });
    }

    /**
     * 导出模板
     *
     * @param response 响应
     */
    @Override
    public void downloadTemp(HttpServletResponse response) {
//        // 查询所有网络配置数据
//        MobileNetwork network = mobileNetworkRepository.getOne(Wrappers.<MobileNetwork>lambdaQuery()
//                .orderByAsc(MobileNetwork::getExpirationTime));
//
//        List<NetworkExportDTO> exportList = ObjectUtil.isEmpty(networks) ?
//                Collections.emptyList() :
//                networks.stream()
//                        .map(network -> {
//                            List<MobileNetworkAssociation> nodeInfos = mobileNetworkAssRepository.getService().list(Wrappers.<MobileNetworkAssociation>lambdaQuery()
//                                    .eq(MobileNetworkAssociation::getNetworkId, network.getId()));
//                            StringBuilder sb = new StringBuilder();
//                            if (CollUtil.isNotEmpty(nodeInfos)) {
//                                nodeInfos.forEach(nodeInfo -> {
//                                    if (!sb.isEmpty()) {
//                                        sb.append(",").append(nodeInfo.getPhoneIp());
//                                    } else {
//                                        sb.append(nodeInfo.getPhoneIp());
//                                    }
//                                });
//                            }
        NetworkExportDTO dto = new NetworkExportDTO();
        dto.setIp("example: dp1.topip.juntree.com");
        dto.setArea("南京");
        dto.setNodeIp("172.25.11.2, 172.25.3.11");
        dto.setAgreement(ProtocolTypeEnum.SOCKS5.name());
        dto.setExpirationTime("2026-04-12 00:00:00");
        dto.setNetworkLink("socks5://dp1.topip.juntree.com:10152:hpwl41bt5ajs:3MG8L51wyo6lvgne");
        dto.setRemark("remark");
//                            return dto;
//                        })
//                        .toList();

        Locale locale = LocaleContextHolder.getLocale();
        // 获取国际化标题
        String sheetName = messageSource.getMessage("excel.sheet.network.config", null, "Network Configuration", locale);
        String fileName = messageSource.getMessage("network.config.data", null, "Network Configuration Data", locale);

        // 获取国际化头部
        List<List<String>> localizedHead = getLocalizedHead(NetworkExportDTO.class, locale, messageSource);

        writeTemplateExcelToResponse(response, List.of(dto), fileName + ".csv", localizedHead, sheetName,
                // "到期时间" 列(NetworkExportDTO 第 5 列,0-based 索引为 4)在 Excel 打开
                // 时易被识别为日期格式,模板专用输出强制把该列单元格标记为文本,
                // 方便用户直接粘贴或按字符串搜索。
                EXPIRATION_TIME_COLUMN_INDEX);
    }

    /** NetworkExportDTO 中"到期时间"列的 0-based 列索引(ip/area/nodeIp/agreement/expirationTime/...) */
    private static final int EXPIRATION_TIME_COLUMN_INDEX = 4;


    /**
     * 下载数据
     *
     * @param response 响应
     */
    @Override
    public void download(HttpServletResponse response, MobileNetworkDownloadDTO param) {
        // 获取当前请求的语言环境
        Locale locale = LocaleContextHolder.getLocale();

        // 查询所有网络配置数据
        List<MobileNetwork> networks = mobileNetworkRepository.list(Wrappers.lambdaQuery(MobileNetwork.class)
                .in(MobileNetwork::getId, param.getIds())
                .orderByAsc(MobileNetwork::getExpirationTime));

        List<NetworkExportDTO> exportList = ObjectUtil.isEmpty(networks) ?
                Collections.emptyList() :
                networks.stream().map(network -> {
                    // 查询关联的节点信息
                    List<MobileNetworkAssociation> nodeInfos = mobileNetworkAssRepository.getService().list(
                            Wrappers.<MobileNetworkAssociation>lambdaQuery()
                                    .eq(MobileNetworkAssociation::getNetworkId, network.getId())
                    );

                    // 构建节点IP字符串
                    StringBuilder sb = new StringBuilder();
                    if (CollUtil.isNotEmpty(nodeInfos)) {
                        nodeInfos.forEach(nodeInfo -> {
                            // 先判断单个节点IP是否为空
                            String phoneIp = nodeInfo.getPhoneIp();
                            if (StrUtil.isEmpty(phoneIp)) {
                                return; // 跳过空IP
                            }

                            if (!sb.isEmpty()) {
                                sb.append(",").append(phoneIp);
                            } else {
                                sb.append(phoneIp);
                            }
                        });
                    }

                    NetworkExportDTO dto = new NetworkExportDTO();
                    dto.setIp(network.getIp());
                    dto.setArea(network.getArea());
                    // 确保即使所有节点IP都为空，也返回空字符串而非null
                    dto.setNodeIp(sb.toString());
                    dto.setAgreement(String.valueOf(network.getAgreement()));
                    dto.setExpirationTime(network.getExpirationTime().format(
                            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
                    dto.setNetworkLink(network.getNetworkLink());
                    dto.setRemark(network.getRemark());
                    return dto;
                }).toList();

        // 获取国际化标题
        String sheetName = messageSource.getMessage("excel.sheet.network.config", null, "Network Configuration", locale);
        String fileName = messageSource.getMessage("network.config.info", null, "Network Configuration Info", locale);

        // 获取国际化头部
        List<List<String>> localizedHead = getLocalizedHead(NetworkExportDTO.class, locale, messageSource);

        writeExcelToResponse(response, exportList, fileName + ".csv", localizedHead, sheetName);
    }


    /**
     * 将数据写入 Excel 并输出到响应流
     *
     * @param response   HTTP 响应
     * @param exportList 要导出的数据列表
     * @param filename   文件名
     */
    private void writeExcelToResponse(HttpServletResponse response, List<NetworkExportDTO> exportList, String filename,
                                      List<List<String>> localizedHead, String sheetName) {
        try {
            // 设置响应头
            response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
            response.setCharacterEncoding("utf-8");

            // 设置文件名（支持中文）
            String encodedFilename = URLEncoder.encode(filename, StandardCharsets.UTF_8);
            response.setHeader("Content-Disposition", "attachment;filename=" + encodedFilename);

            // 使用 EasyExcel 写出 Excel 文件，支持国际化头部
            EasyExcel.write(response.getOutputStream(), NetworkExportDTO.class)
                    .head(localizedHead)
                    .registerWriteHandler(new LongestMatchColumnWidthStyleStrategy())
                    .sheet(sheetName)
                    .doWrite(exportList);

        } catch (IOException e) {
            String message = messageSource.getMessage("export.failed",
                    null, "导出失败，请联系管理员", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
    }

    /**
     * 重载方法，保留原有功能
     */
    private void writeExcelToResponse(HttpServletResponse response, List<NetworkExportDTO> exportList, String filename) {
        // 获取当前请求的语言环境
        Locale locale = LocaleContextHolder.getLocale();

        // 获取国际化标题
        String sheetName = messageSource.getMessage("excel.sheet.network.config", null, "Network Configuration", locale);

        // 获取国际化头部
        List<List<String>> localizedHead = getLocalizedHead(NetworkExportDTO.class, locale, messageSource);

        writeExcelToResponse(response, exportList, filename, localizedHead, sheetName);
    }

    /**
     * 模板专用写出:与 {@link #writeExcelToResponse} 区别在于,
     * 注册 {@link DateColumnAsTextHandler} 把"到期时间"列单元格格式设为文本,
     * 避免用户在 Excel 中输入/查看时,长串日期字符串被自动识别为日期格式。
     *
     * @param targetColumnIndex 需要设置为文本格式的列索引(0-based)
     */
    private void writeTemplateExcelToResponse(HttpServletResponse response, List<NetworkExportDTO> exportList, String filename,
                                              List<List<String>> localizedHead, String sheetName, int... targetColumnIndex) {
        try {
            // 设置响应头
            response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
            response.setCharacterEncoding("utf-8");

            // 设置文件名（支持中文）
            String encodedFilename = URLEncoder.encode(filename, StandardCharsets.UTF_8);
            response.setHeader("Content-Disposition", "attachment;filename=" + encodedFilename);

            // 使用 EasyExcel 写出 Excel 文件,注册日期列文本格式化 handler
            EasyExcel.write(response.getOutputStream(), NetworkExportDTO.class)
                    .head(localizedHead)
                    .registerWriteHandler(new LongestMatchColumnWidthStyleStrategy())
                    .registerWriteHandler(new DateColumnAsTextHandler(targetColumnIndex))
                    .sheet(sheetName)
                    .doWrite(exportList);

        } catch (IOException e) {
            String message = messageSource.getMessage("export.failed",
                    null, "导出失败，请联系管理员", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
    }

    /**
     * 把指定列单元格格式设为文本(Excel 内置 DataFormat = 49,对应"@"格式)。
     * <p>用于下载模板场景:字段虽然是 String,但值形如"2026-04-12 00:00:00",
     * Excel 打开 xlsx 后默认会识别为日期格式,导致用户输入/查看体验割裂。
     * 这里在写出时强制把目标列单元格格式标记为文本。
     * <p>基于 EasyExcel 3.x {@code AbstractCellWriteHandler}:
     * 重写 {@code afterCellDispose(CellWriteHandlerContext)},跳过表头行,
     * 对目标列单元格:先把 cell 的类型强制改为 {@code CELL_TYPE_STRING} + 重写字符串内容,
     * 再 clone 当前 style 后覆盖 DataFormat=49。这样 cell 内部就是"字符串 + 文本格式",
     * Excel 打开 xlsx 后不会再把"2026-04-12 00:00:00"误识别为日期。
     * <p>旧实现只 setDataFormat(49) 不改 cell 类型,EasyExcel 已经按"看起来像日期"
     * 把字符串解析成日期型写到 cell 里,Excel 仍按日期渲染 —— 这是 bug 根因。
     */
    private static final class DateColumnAsTextHandler extends AbstractCellWriteHandler {

        /** Excel 内置文本格式(对应单元格格式"@") */
        private static final short TEXT_FORMAT = (short) 49;

        private final int[] targetColumnIndex;

        private DateColumnAsTextHandler(int[] targetColumnIndex) {
            this.targetColumnIndex = targetColumnIndex == null ? new int[0] : targetColumnIndex;
        }

        @Override
        public void afterCellDispose(CellWriteHandlerContext context) {
            if (context == null || context.getCell() == null) return;
            if (Boolean.TRUE.equals(context.getHead())) return; // 表头默认就是文本,无需处理
            Cell cell = context.getCell();
            if (!isTargetColumn(cell.getColumnIndex())) return;

            // 关键步骤 1:取 cell 当前的"字符串形式"内容。
            // 不论 EasyExcel 内部把字符串按"日期型"还是"字符串型"写出,这里统一收口成字符串:
            //   - STRING → 原文;
            //   - NUMERIC(日期被 POI 存为 double)→ 按 yyyy-MM-dd HH:mm:ss 还原;
            //   - 其他类型 → 空串 / 兜底。
            String textValue;
            try {
                switch (cell.getCellType()) {
                    case STRING:
                        textValue = cell.getStringCellValue();
                        break;
                    case NUMERIC:
                        java.util.Date d = cell.getDateCellValue();
                        textValue = d == null ? "" : new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(d);
                        break;
                    case BOOLEAN:
                        textValue = String.valueOf(cell.getBooleanCellValue());
                        break;
                    case FORMULA:
                        textValue = cell.getCellFormula();
                        break;
                    case BLANK:
                    case ERROR:
                    default:
                        textValue = "";
                }
            } catch (Exception ex) {
                textValue = "";
            }

            // 关键步骤 2:强制把 cell 类型改为 STRING,并用字符串值重写。
            // 这一步是 Excel 不再把它当日期识别的关键 —— 即便 DateFormat 已设为 49,
            // 内部仍是 NUMERIC + 日期格式的话,Excel 仍按日期渲染。
            cell.setCellType(org.apache.poi.ss.usermodel.CellType.STRING);
            cell.setCellValue(textValue == null ? "" : textValue);

            // 关键步骤 3:克隆现有 style 后覆盖 DataFormat=49,保留列宽 / 字体等。
            Workbook workbook = cell.getSheet().getWorkbook();
            CellStyle newStyle = workbook.createCellStyle();
            CellStyle existing = cell.getCellStyle();
            if (existing != null) {
                newStyle.cloneStyleFrom(existing);
            }
            newStyle.setDataFormat(TEXT_FORMAT);
            cell.setCellStyle(newStyle);
        }

        private boolean isTargetColumn(int columnIndex) {
            for (int idx : targetColumnIndex) {
                if (idx == columnIndex) return true;
            }
            return false;
        }
    }

    /**
     * 获取国际化头部
     */
    private List<List<String>> getLocalizedHead(Class<?> headClass, Locale locale, MessageSource messageSource) {
        List<List<String>> headList = new ArrayList<>();

        // 定义字段与国际化键的映射关系
        Map<String, String> fieldKeyMap = new HashMap<>();
        fieldKeyMap.put("id", "excel.header.network.id");
        fieldKeyMap.put("ip", "excel.header.network.ip");
        fieldKeyMap.put("area", "excel.header.network.area");
        fieldKeyMap.put("nodeIp", "excel.header.network.node.ip");
        fieldKeyMap.put("agreement", "excel.header.network.agreement");
        fieldKeyMap.put("expirationTime", "excel.header.network.expiration.time");
        fieldKeyMap.put("networkLink", "excel.header.network.link");
        fieldKeyMap.put("networkStatus", "excel.header.network.status");
        fieldKeyMap.put("remark", "excel.header.remark");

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
     * 导入CSV
     *
     * @param file 文件
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public String importCsv(MultipartFile file) {
        log.info("开始上传网络配置文件");

        String originalFilename = file.getOriginalFilename();
        if (!StringUtils.hasText(originalFilename) || !originalFilename.matches("(?i).*\\.(csv|xls|xlsx)$")) {
            log.info("上传文件格式错误");
            String message = messageSource.getMessage("upload.file.format.error",
                    null, "上传文件格式错误", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        try {
            // 生成唯一文件名
            String extension = originalFilename.substring(originalFilename.lastIndexOf("."));
            String fileName = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss")) + extension;

            // 上传文件到MinIO
            minioClient.uploadFile(BUCKET_NAME, fileName, file.getInputStream());

            // MinIO文件路径
            String filePath = BUCKET_NAME + fileName;

            // 创建导入任务记录
            ImportDataTask task = ImportDataTask.builder()
                    .status(ImportDataTaskEnum.PENDING)
                    .businessType(BusinessTypeEnum.NETWORK_IMPORT)
                    .originalFileName(originalFilename)
                    .filePath(filePath)
                    .totalRecords(0)
                    .successRecords(0)
                    .failedRecords(0)
                    .build();

            importDataTaskRepository.save(task);
            log.info("网络配置文件上传到MinIO成功，任务ID: {}, 文件路径: {}", task.getId(), filePath);

            return String.valueOf(task.getId());

        } catch (IOException e) {
            log.error("上传文件到MinIO失败", e);
            String message = messageSource.getMessage("upload.file.failed",
                    null, "上传文件失败，请检查网络连接", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
    }

    /**
     * 异步处理导入任务
     *
     * @param taskId 任务ID
     */
    @Transactional(rollbackFor = Exception.class)
    public void processImportTask(String taskId) {
        log.info("开始处理网络配置导入任务: {}", taskId);

        ImportDataTask task = importDataTaskRepository.getById(taskId);
        if (ObjectUtil.isEmpty(task) || !ImportDataTaskEnum.PENDING.equals(task.getStatus())) {
            log.warn("任务状态异常或不存在: {}", taskId);
            return;
        }

        task.setStatus(ImportDataTaskEnum.PROCESSING);
        task.setBusinessType(BusinessTypeEnum.NETWORK_IMPORT);
        importDataTaskRepository.updateById(task);

        long startTime = System.currentTimeMillis();
        final long TIMEOUT_MILLIS = 5 * 60 * 1000;

        InputStream inputStream = null;
        try {
            String minioFileName = task.getFilePath().replace(BUCKET_NAME, "");
            inputStream = minioClient.getObject(BUCKET_NAME, minioFileName);

            List<NetworkExcelModel> dataList = EasyExcel.read(inputStream, NetworkExcelModel.class, null)
                    .headRowNumber(1)
                    .charset(Charset.forName("GBK"))
//                    .excelType(ExcelTypeEnum.CSV)
                    .sheet()
                    .doReadSync();

            if (dataList == null || dataList.isEmpty()) {
                task.setStatus(ImportDataTaskEnum.FAILED);
                task.setFailedReason("文件内容为空");
                importDataTaskRepository.updateById(task);
                return;
            }

            task.setTotalRecords(dataList.size());

//            Map<String, Long> nodeIpCountMap = dataList.stream()
//                    .map(NetworkExcelModel::getNodeIp)
//                    .filter(Objects::nonNull)
//                    .collect(Collectors.groupingBy(ip -> ip, Collectors.counting()));
//            Optional<Map.Entry<String, Long>> duplicateNodeIp = nodeIpCountMap.entrySet().stream()
//                    .filter(entry -> entry.getValue() > 1)
//                    .findFirst();

//            if (duplicateNodeIp.isPresent()) {
//                task.setStatus(ImportDataTaskEnum.FAILED);
//                task.setFailedReason("导入的文件中存在重复的节点ip：" + duplicateNodeIp.get().getKey());
//                importDataTaskRepository.updateById(task);
//                return;
//            }

            Map<String, Long> ipCountMap = dataList.stream()
                    .map(NetworkExcelModel::getIp)
                    .filter(Objects::nonNull)
                    .collect(Collectors.groupingBy(ip -> ip, Collectors.counting()));
            Optional<Map.Entry<String, Long>> duplicateIp = ipCountMap.entrySet().stream()
                    .filter(entry -> entry.getValue() > 1)
                    .findFirst();

            // DB 内 existingIps 已废弃：原按 host 字符串比对会漏掉同 host 不同端口/账号，
            // 重复检测改由 splitLink + isProtocolDuplicated 在循环内逐行处理。
            // 仅当导入文件中存在节点 IP 时才查已绑定关系；设备存在性校验改为循环内
            // 调用 mobileDeviceService.getDeviceByIp(nodeIp) 按需查询，不再一次性
            // selectNodes 拉 10000 条节点分页。
            boolean hasAnyNodeIp = dataList.stream()
                    .anyMatch(m -> StrUtil.isNotBlank(m.getNodeIp()));

            List<String> existDeviceIps = new ArrayList<>();
            if (hasAnyNodeIp) {
                List<MobileNetworkAssociation> networkAssociations = mobileNetworkAssRepository.getService().list();
                if (networkAssociations != null) {
                    existDeviceIps = networkAssociations.stream()
                            .map(MobileNetworkAssociation::getPhoneIp)
                            .map(String::valueOf)
                            .toList();
                }
            }

            ArrayList<MobileNetwork> mobileNetworks = new ArrayList<>();
            ArrayList<MobileNetworkAssociation> mobileNetworkAssociations = new ArrayList<>();
            List<List<String>> failedRecords = new ArrayList<>();
            // 批内去重键：按"完整协议"序列化（协议|host|port|user|pass）。
            // 原 processedIps 仅按 host 字符串比对，无法区分同 host 不同端口/账号，已废弃。
            Set<String> batchProtocolKeys = new HashSet<>();
            String batchNumber = UUID.randomUUID().toString();
            boolean hasValidationFailure = false;

            for (int i = 0; i < dataList.size(); i++) {
                long elapsedTime = System.currentTimeMillis() - startTime;
                if (elapsedTime > TIMEOUT_MILLIS) {
                    log.error("导入任务处理超时，任务ID: {}, 已处理: {}/{} 条，耗时: {}ms",
                            taskId, i, dataList.size(), elapsedTime);
                    task.setStatus(ImportDataTaskEnum.FAILED);
                    task.setFailedReason(String.format("任务处理超时（超过5分钟），已处理%d/%d条数据", i, dataList.size()));
                    importDataTaskRepository.updateById(task);
                    throw new BusinessException(messageSource.getMessage("import.task.timeout.exception", null, LocaleContextHolder.getLocale()));
                }

                NetworkExcelModel model = dataList.get(i);
                List<String> rowData = new ArrayList<>();
                rowData.add(model.getIp());
                rowData.add(model.getNodeIp() != null ? model.getNodeIp() : "");
                rowData.add(model.getArea() != null ? model.getArea() : "");
                rowData.add(model.getAgreement() != null ? model.getAgreement() : "");
                rowData.add(model.getExpirationTime() != null ? model.getExpirationTime().toString() : "");
                rowData.add(model.getNetworkLink() != null ? model.getNetworkLink() : "");
                rowData.add(model.getRemark() != null ? model.getRemark() : "");
                rowData.add("");
                // 本行节点 ip -> 设备 id 缓存：校验阶段已查过的设备复用给构建关联，避免重复查询
                Map<String, String> rowNodeIpDeviceIdMap = new HashMap<>();

                try {

                    if (StrUtil.isNotBlank(model.getIp()) && model.getIp().contains("example")) {
                        rowData.set(7, "第 " + (i + 2) + " 行 为示例数据，跳过");
                        failedRecords.add(rowData);
                        continue;
                    }
                    // 代理 host 非必填：填了则做格式校验（IPv4 或域名，见 IpUtil#isValidHost）。
                    // 重复校验挪到下方 splitLink 后按"完整协议"统一处理，不再单按 host 比对。
                    if (StrUtil.isNotBlank(model.getIp()) && !IpUtil.isValidHost(model.getIp())) {
                        rowData.set(7, "第 " + (i + 2) + " 行 ip/域名格式错误");
                        failedRecords.add(rowData);
                        hasValidationFailure = true;
                        continue;
                    }

                    if (StrUtil.isNotBlank(model.getNodeIp())) {
                        String[] nodeIpArray = model.getNodeIp().split(",");
                        boolean nodeIpValid = true;
                        for (String nodeIp : nodeIpArray) {
                            nodeIp = nodeIp.trim();
                            // 按节点 ip 单条查询设备，避免一次性 selectNodes 拉全量节点
                            MobileDevice device = mobileDeviceService.getDeviceByIp(nodeIp);
                            if (device == null) {
                                rowData.set(7, "第" + (i + 2) + " 行 节点 ip 不存在");
                                failedRecords.add(rowData);
                                hasValidationFailure = true;
                                nodeIpValid = false;
                                break;
                            }
                            if (existDeviceIps.contains(nodeIp)) {
                                rowData.set(7, "第" + (i + 2) + " 行 节点 ip 已被绑定: " + nodeIp);
                                failedRecords.add(rowData);
                                hasValidationFailure = true;
                                nodeIpValid = false;
                                break;
                            }
                            // 缓存本行 nodeIp -> deviceId 映射，后续构建关联复用，避免重复查库
                            rowNodeIpDeviceIdMap.put(nodeIp, String.valueOf(device.getId()));
                        }
                        if (!nodeIpValid) {
                            continue;
                        }
                    }

                    if (StrUtil.isBlank(model.getArea())) {
                        rowData.set(7, "第" + (i + 2) + " 行地区名称为空");
                        failedRecords.add(rowData);
                        hasValidationFailure = true;
                        continue;
                    }

                    if (model.getArea().length() > 20) {
                        rowData.set(7, "第" + (i + 2) + " 行地区名称不能超过20个字符");
                        failedRecords.add(rowData);
                        hasValidationFailure = true;
                        continue;
                    }

                    if (StrUtil.isBlank(model.getAgreement())) {
                        rowData.set(7, "第" + (i + 2) + " 行协议类型为空");
                        failedRecords.add(rowData);
                        hasValidationFailure = true;
                        continue;
                    }

                    String agreementUpper = model.getAgreement().toUpperCase();
                    boolean isValidProtocol = false;
                    for (ProtocolTypeEnum protocol : ProtocolTypeEnum.values()) {
                        if (protocol.getValue().equals(agreementUpper)) {
                            isValidProtocol = true;
                            break;
                        }
                    }
                    if (!isValidProtocol) {
                        rowData.set(7, "第" + (i + 2) + " 行协议类型无效，仅支持：HTTP、SOCKS5、VMESS");
                        failedRecords.add(rowData);
                        hasValidationFailure = true;
                        continue;
                    }

                    if (model.getAgreement().length() > 200) {
                        rowData.set(7, "第" + (i + 2) + " 行协议不能超过200个字符");
                        failedRecords.add(rowData);
                        hasValidationFailure = true;
                        continue;
                    }

                    if (ObjectUtil.isEmpty(model.getExpirationTime())) {
                        rowData.set(7, "第" + (i + 2) + " 行到期时间为空");
                        failedRecords.add(rowData);
                        hasValidationFailure = true;
                        continue;
                    }

                    if (StrUtil.isBlank(model.getNetworkLink())) {
                        rowData.set(7, "第" + (i + 2) + " 行网络链接为空");
                        failedRecords.add(rowData);
                        hasValidationFailure = true;
                        continue;
                    }

                    if (model.getNetworkLink().length() > 2000) {
                        rowData.set(7, "第" + (i + 2) + " 行网络链接不能超过2000个字符");
                        failedRecords.add(rowData);
                        hasValidationFailure = true;
                        continue;
                    }

                    ProxySplitLinkVO proxySplitLinkVO = parseNetworkLinkForWrite(model.getNetworkLink());

                    // 构造"完整协议"键：协议|host|port|user|pass 五元组
                    // 复用上方已有的 agreementUpper 局部变量（line ~1114），避免重名
                    String protocolKey = buildProtocolKey(proxySplitLinkVO, agreementUpper);

                    // 批内 + DB 双重"完整协议"去重，避免同 host 不同端口/账号的代理被误判重复
                    if (batchProtocolKeys.contains(protocolKey)) {
                        rowData.set(7, "第" + (i + 2) + " 行 完整协议重复(批内): host=" + (proxySplitLinkVO == null ? "" : proxySplitLinkVO.getProxyLinkIp()) + " port=" + (proxySplitLinkVO == null ? "" : proxySplitLinkVO.getProxyLinkPort()));
                        failedRecords.add(rowData);
                        hasValidationFailure = true;
                        continue;
                    }
                    if (proxySplitLinkVO != null
                            && StrUtil.isNotBlank(proxySplitLinkVO.getProxyLinkIp())
                            && StrUtil.isNotBlank(proxySplitLinkVO.getProxyLinkPort())
                            && isProtocolDuplicated(proxySplitLinkVO, agreementUpper, null)) {
                        rowData.set(7, "第" + (i + 2) + " 行 完整协议已存在(数据库): " + protocolKey);
                        failedRecords.add(rowData);
                        hasValidationFailure = true;
                        continue;
                    }

                    // host 非必填:为空时按 networkLink 拆出的 host 落库,避免空 host 入库；
                    // 重复检测由上方"完整协议"统一处理，此处不再按 host 字符串判重。
                    String resolvedIp = model.getIp();
                    if (StrUtil.isBlank(resolvedIp)
                            && proxySplitLinkVO != null
                            && StrUtil.isNotBlank(proxySplitLinkVO.getProxyLinkIp())) {
                        resolvedIp = proxySplitLinkVO.getProxyLinkIp();
                    }

                    // username/password 兜底写 ""，与 saveNetwork / updateNetwork 行为一致，
                    // 避免 NULL/empty 互不等价影响后续协议级去重。
                    String resolvedUsername = proxySplitLinkVO != null && StrUtil.isNotBlank(proxySplitLinkVO.getUsername()) ? proxySplitLinkVO.getUsername() : "";
                    String resolvedPassword = proxySplitLinkVO != null && StrUtil.isNotBlank(proxySplitLinkVO.getPassword()) ? proxySplitLinkVO.getPassword() : "";

                    MobileNetwork network = MobileNetwork.builder()
                            .id(IdUtil.getSnowflakeNextId())
                            .ip(resolvedIp)
                            .area(model.getArea())
                            .agreement(ProtocolTypeEnum.valueOf(model.getAgreement().toUpperCase()))
                            .nodeIp(model.getNodeIp())
                            .networkStatus(
                                    model.getExpirationTime().isBefore(LocalDateTime.now()) ?
                                            ARREARAGE :
                                            (StringUtils.hasText(model.getNodeIp()) ? BINDING : LEISURE))
                            .expirationTime(model.getExpirationTime())
                            .networkLink(model.getNetworkLink())
                            .batchNumber(batchNumber)
                            .remark(model.getRemark())
                            .proxyLinkIp(proxySplitLinkVO != null && StrUtil.isNotBlank(proxySplitLinkVO.getProxyLinkIp()) ? proxySplitLinkVO.getProxyLinkIp() : null)
                            .proxyLinkPort(proxySplitLinkVO != null && StrUtil.isNotBlank(proxySplitLinkVO.getProxyLinkPort()) ? proxySplitLinkVO.getProxyLinkPort() : null)
                            .username(resolvedUsername)
                            .password(resolvedPassword)
                            .build();

                    if (StrUtil.isNotBlank(model.getNodeIp())) {
                        String[] nodeIpArray = model.getNodeIp().split(",");
                        for (String nodeIp : nodeIpArray) {
                            nodeIp = nodeIp.trim();
                            // 复用校验阶段已查到的设备 id，避免重复查询
                            String deviceId = rowNodeIpDeviceIdMap.get(nodeIp);
                            if (deviceId != null) {
                                network.setNodeId(deviceId);
                                MobileNetworkAssociation association = MobileNetworkAssociation.builder()
                                        .networkId(network.getId())
                                        .phoneIp(nodeIp)
                                        .phoneId(deviceId)
                                        .build();
                                mobileNetworkAssociations.add(association);
                            }
                        }
                    }

                    network.setCreatorId(task.getCreatorId());
                    network.setUpdatorId(task.getCreatorId());
                    mobileNetworks.add(network);
                    batchProtocolKeys.add(protocolKey);

                } catch (Exception e) {
                    log.error("处理第 {} 行数据异常", i + 2, e);
                    rowData.set(7, "处理异常: " + e.getMessage());
                    failedRecords.add(rowData);
                    hasValidationFailure = true;
                }
            }

            if (!mobileNetworks.isEmpty()) {
                mobileNetworkRepository.getService().saveBatch(mobileNetworks);
                if (!mobileNetworkAssociations.isEmpty()) {
                    mobileNetworkAssRepository.getService().saveBatch(mobileNetworkAssociations);
                }
            }

            String reportFileName = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss")) + "_records.csv";

            String reportMinioName = "network-import/report/" + reportFileName;

            int actualFailedCount = failedRecords.size();

            java.io.ByteArrayOutputStream excelOut = new java.io.ByteArrayOutputStream();
            try {
                // 手写 RFC 4180 CSV(UTF-8 + BOM + CRLF)。原实现用 EasyExcel 默认写 xlsx,
                // 但文件名后缀是 .csv,下载端 Excel 会报"文件格式和扩展名不匹配"。
                writeFailedRecordsCsv(excelOut, generateReportHeader(), failedRecords);

                ByteArrayInputStream excelIn = new ByteArrayInputStream(excelOut.toByteArray());
                minioClient.uploadFile(BUCKET_NAME, reportMinioName, excelIn);

                if (hasValidationFailure) {
                    task.setStatus(ImportDataTaskEnum.FAILED);
                    task.setFailedReason("部分数据校验失败，请查看失败报告");
                } else {
                    task.setStatus(ImportDataTaskEnum.SUCCESS);
                }
                task.setSuccessRecords(mobileNetworks.size());
                task.setFailedRecords(actualFailedCount);
                task.setReportFilePath(BUCKET_NAME + "/" + reportMinioName);
                task.setReportFileName(reportFileName);
                importDataTaskRepository.updateById(task);


                log.info("网络配置导入任务处理完成，任务ID: {}, 状态: {}, 成功: {}, 失败: {}",
                        taskId, task.getStatus(), task.getSuccessRecords(), task.getFailedRecords());

            } finally {
                excelOut.close();
            }

        } catch (Exception e) {
            log.error("处理导入任务异常: {}", taskId, e);

            long elapsedTime = System.currentTimeMillis() - startTime;
            if (elapsedTime > TIMEOUT_MILLIS) {
                task.setStatus(ImportDataTaskEnum.FAILED);
                task.setFailedReason(String.format("任务处理超时（超过5分钟），耗时: %d秒", elapsedTime / 1000));
            } else {
                task.setStatus(ImportDataTaskEnum.FAILED);
                task.setFailedReason("处理异常: " + e.getMessage());
            }
            importDataTaskRepository.updateById(task);
        } finally {
            if (inputStream != null) {
                try {
                    inputStream.close();
                } catch (IOException e) {
                    log.error("关闭文件流失败", e);
                }
            }
        }
    }

    /**
     * 生成报告表头
     */
    private List<List<String>> generateReportHeader() {
        List<List<String>> head = new ArrayList<>();
        head.add(List.of("IP地址"));
        head.add(List.of("节点IP"));
        head.add(List.of("地区"));
        head.add(List.of("协议类型"));
        head.add(List.of("到期时间"));
        head.add(List.of("网络链接"));
        head.add(List.of("备注"));
        head.add(List.of("错误原因"));
        return head;
    }


    private void validateNetworkHost(String host) {
        if (StrUtil.isNotBlank(host) && !IpUtil.isValidHost(host)) {
            String message = messageSource.getMessage("network.ip.format.error", null,
                    "请输入有效的 IP 地址或域名", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
    }

    private ProxySplitLinkVO parseNetworkLinkForWrite(String link) {
        if (StrUtil.isBlank(link)) {
            return new ProxySplitLinkVO();
        }
        ProxySplitLinkVO parsed = splitLink(NetworkLinkDTO.builder().networkLink(link).build());
        if (link.startsWith("vmess://")) {
            return parsed == null ? new ProxySplitLinkVO() : parsed;
        }
        if (StrUtil.isBlank(parsed.getProxyLinkIp()) || StrUtil.isBlank(parsed.getProxyLinkPort())) {
            String message = messageSource.getMessage("network.link.format.error", null,
                    "网络链接格式错误，无法解析端口", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        validateNetworkHost(parsed.getProxyLinkIp());
        return parsed;
    }

    /**
     * 保存网络配置
     *
     * @param dto 参数
     */
    @Override
    public void saveNetwork(MobileNetworkSaveDTO dto) {
        validateNetworkHost(dto.getIp());
        validateNetworkHost(dto.getProxyLinkIp());
        // 解析 networkLink → 用于协议级去重 + 落库四元组（host/port/user/pass）。
        // 兼容 socks5:// / http:// / https:// 前缀（见 splitLink）。
        ProxySplitLinkVO parsed = parseNetworkLinkForWrite(dto.getNetworkLink());
        // DTO 显式传值优先于解析结果（前端可能手工拆分后单独传）
        if (StrUtil.isNotBlank(dto.getProxyLinkIp())) parsed.setProxyLinkIp(dto.getProxyLinkIp());
        if (StrUtil.isNotBlank(dto.getProxyLinkPort())) parsed.setProxyLinkPort(dto.getProxyLinkPort());
        if (StrUtil.isNotBlank(dto.getUsername())) parsed.setUsername(dto.getUsername());
        if (StrUtil.isNotBlank(dto.getPassword())) parsed.setPassword(dto.getPassword());

        // 完整协议去重（按"协议://host:port:user:pass"语义比对），不再仅按 ip 比对；
        // 避免同 host 不同端口/不同账号的代理被误判为同一条。
        if (isProtocolDuplicated(parsed, dto.getAgreement(), null)) {
            String message = messageSource.getMessage("proxy.protocol.exists",
                    null, "代理已存在(完整协议相同)，请修改后重试", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        if (dto.getExpirationTime().isBefore(LocalDateTime.now())) {
            String message = messageSource.getMessage("expiration.time.before.now",
                    null, "到期时间不能早于当前时间", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        MobileNetwork bean = BeanUtil.toBean(dto, MobileNetwork.class);
        // 把空 username/password 显式写 ""（避免 NULL/"" 互不等价影响后续协议级去重）
        if (StrUtil.isBlank(bean.getUsername())) bean.setUsername("");
        if (StrUtil.isBlank(bean.getPassword())) bean.setPassword("");
        // 校验节点ip是否重复
        if (CollUtil.isNotEmpty(dto.getPhones())) {
            List<String> phoneIds = dto.getPhones().stream().map(MobileNetworkSaveDTO.PhoneInfo::getPhoneId).toList();
            if (mobileNetworkAssRepository.getService().exists(new LambdaQueryWrapper<MobileNetworkAssociation>().in(MobileNetworkAssociation::getPhoneId, phoneIds))) {
                String message = messageSource.getMessage("node.ip.exists",
                        null, "节点ip已存在，请修改后重试", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }
            bean.setNetworkStatus(BINDING);
        }
        // 代理识别落库：解析结果回填到 bean（覆盖 BeanUtil 缺失/为空的字段）
        if (StrUtil.isNotBlank(parsed.getProxyLinkIp())) bean.setProxyLinkIp(parsed.getProxyLinkIp());
        if (StrUtil.isNotBlank(parsed.getProxyLinkPort())) bean.setProxyLinkPort(parsed.getProxyLinkPort());
        if (StrUtil.isNotBlank(parsed.getUsername())) bean.setUsername(parsed.getUsername());
        if (StrUtil.isNotBlank(parsed.getPassword())) bean.setPassword(parsed.getPassword());
        if (mobileNetworkRepository.save(bean) == 1) {
            List<MobileNetworkAssociation> associations = new ArrayList<>();
            dto.getPhones().forEach(node -> {
                associations.add(MobileNetworkAssociation.builder()
                        .networkId(bean.getId())
                        .phoneId(node.getPhoneId()).phoneIp(node.getPhoneIp())
                        .build());
            });
            mobileNetworkAssRepository.saveBatch(associations);

        }
    }

    /**
     * 删除网络配置
     *
     * @param dto 参数
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteNetwork(MobileNetworkDelDTO dto) {
        // 校验是否绑定了
        List<MobileNetwork> mobileNetworks = mobileNetworkRepository.getService().listByIds(dto.getIds());
        if (ObjectUtil.isEmpty(mobileNetworks)) {
            String message = messageSource.getMessage("network.config.not.exists",
                    null, "该网络配置不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        mobileNetworks.forEach(mobileNetwork -> {
            if (mobileNetwork.getNetworkStatus().equals(BINDING)) {
                String message = messageSource.getMessage("network.config.bound",
                        null, "该网络配置已绑定，请先解除绑定", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }
        });
        // 删除绑定关系
        List<MobileNetworkAssociation> networkAssociations = mobileNetworkAssRepository.list(new LambdaQueryWrapper<MobileNetworkAssociation>().in(MobileNetworkAssociation::getNetworkId, dto.getIds()));
        if (CollUtil.isNotEmpty(networkAssociations)) {
            // 清除 pending 待办记录
            networkAssociations.forEach(assoc ->
                    deletePendingProxy(assoc.getPhoneId(), String.valueOf(assoc.getNetworkId())));
            mobileNetworkAssRepository.delBatch(new LambdaQueryWrapper<MobileNetworkAssociation>().in(MobileNetworkAssociation::getNetworkId, dto.getIds()));
        }
        proxySuiteRepository.delBatch(new LambdaQueryWrapper<ProxySuite>().in(ProxySuite::getProxyId, dto.getIds()));
        userNetworkRepository.delBatch(new LambdaQueryWrapper<UserNetwork>().in(UserNetwork::getNetworkId, dto.getIds()));
        // Lite：VMess 在本机有一个 Xray 进程；从没绑定过的 VMess 配置直接删除时不会经过「解除绑定」里的清理，这里补上
        mobileNetworks.stream().filter(n -> ProtocolTypeEnum.VMESS.equals(n.getAgreement())).forEach(n -> {
            try { removeProtocol(n); } catch (Exception e) { log.warn("删除 VMess 配置时清理协议服务失败：{}", e.getMessage()); }
        });
        // 删除网络配置
        mobileNetworkRepository.delBatchByIds(dto.getIds());
    }

    /**
     * 根据id查询网络配置
     *
     * @param id 参数
     */
    @Override
    public MobileNetworkVO selectNetworkById(String id) {
        MobileNetwork mobileNetwork = mobileNetworkRepository.getById(id);
        if (ObjectUtils.isEmpty(mobileNetwork)) {
            String message = messageSource.getMessage("network.config.not.exists",
                    null, "该网络配置不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        MobileNetworkVO bean = BeanUtil.toBean(mobileNetwork, MobileNetworkVO.class);
        bean.setPhones(new ArrayList<>());
        List<MobileNetworkAssociation> associations = mobileNetworkAssRepository.getService().list(Wrappers.lambdaQuery(MobileNetworkAssociation.class)
                .eq(MobileNetworkAssociation::getNetworkId, mobileNetwork.getId()));
        associations.forEach(association -> {
            bean.getPhones().add(MobileNetworkVO.PhoneInfo.builder()
                    .assId(association.getId().toString()).phoneIp(association.getPhoneIp()).phoneId(association.getPhoneId())
                    .build());
        });
        return bean;
    }

    /**
     * 修改网络配置
     *
     * @param dto 参数
     */
    @Override
    public void updateNetwork(MobileNetworkUpdateDTO dto) {
        validateNetworkHost(dto.getIp());
        MobileNetwork mobileNetwork = mobileNetworkRepository.getById(dto.getId());
        if (ObjectUtils.isEmpty(mobileNetwork)) {
            String message = messageSource.getMessage("network.config.not.exists",
                    null, "该网络配置不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        // 解析新的 networkLink（兼容 socks5:// 前缀），用于协议级去重
        ProxySplitLinkVO parsed = parseNetworkLinkForWrite(dto.getNetworkLink());
        // MobileNetworkUpdateDTO 不携带 proxyLinkIp/Port/User/Pass 字段，
        // 完整协议四元组全部来自 networkLink 解析结果。

        // 完整协议去重（排除自身）
        Long excludeId = dto.getId() == null ? null : Long.valueOf(dto.getId());
        if (isProtocolDuplicated(parsed, dto.getAgreement(), excludeId)) {
            String message = messageSource.getMessage("proxy.protocol.exists",
                    null, "代理已存在(完整协议相同)，请修改后重试", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        if (Objects.nonNull(dto.getExpirationTime()) && dto.getExpirationTime().isBefore(LocalDateTime.now())) {
            String message = messageSource.getMessage("expiration.time.before.now",
                    null, "到期时间不能早于当前时间", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        MobileNetwork bean = BeanUtil.toBean(dto, MobileNetwork.class);
        // 更新接口只可能修改部分字段：先把原代理四元组带过来，避免 updateById 把 username/password
        // 覆盖成 ""（Lite 批量编辑只传 area/agreement/expirationTime，会把凭据清空导致启用代理认证失败）。
        bean.setProxyLinkIp(mobileNetwork.getProxyLinkIp());
        bean.setProxyLinkPort(mobileNetwork.getProxyLinkPort());
        bean.setUsername(mobileNetwork.getUsername() == null ? "" : mobileNetwork.getUsername());
        bean.setPassword(mobileNetwork.getPassword() == null ? "" : mobileNetwork.getPassword());
        bean.setNetworkStatus(LEISURE);
        // 传入新链接时用解析结果覆盖；链接未带凭据则保留原凭据
        if (StrUtil.isNotBlank(parsed.getProxyLinkIp())) bean.setProxyLinkIp(parsed.getProxyLinkIp());
        if (StrUtil.isNotBlank(parsed.getProxyLinkPort())) bean.setProxyLinkPort(parsed.getProxyLinkPort());
        if (StrUtil.isNotBlank(parsed.getUsername())) bean.setUsername(parsed.getUsername());
        if (StrUtil.isNotBlank(parsed.getPassword())) bean.setPassword(parsed.getPassword());
        if (mobileNetworkAssRepository.getService().exists(Wrappers.lambdaQuery(MobileNetworkAssociation.class)
                .eq(MobileNetworkAssociation::getNetworkId, mobileNetwork.getId()))) {
            bean.setNetworkStatus(BINDING);
        }
        mobileNetworkRepository.updateById(bean);
    }

    /**
     * 续费网络配置
     * <p>
     * 到期时间有两种口径：调用方显式指定时精确设置为该值；未指定时沿用历史语义（在原到期时间上加 6 个月），
     * 保证平台侧只传 id 的旧调用行为不变。显式指定的时间必须晚于当前时间，与新增/修改网络的口径一致。
     *
     * @param dto 参数
     */
    @Override
    public void renewNetwork(MobileNetworkRenewDTO dto) {
        MobileNetwork mobileNetwork = mobileNetworkRepository.getById(dto.getId());
        if (ObjectUtil.isEmpty(mobileNetwork)) {
            String message = messageSource.getMessage("network.config.not.exists",
                    null, "该网络配置不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        mobileNetwork.setExpirationTime(resolveRenewExpiration(mobileNetwork.getExpirationTime(), dto.getExpirationTime()));
        mobileNetwork.setNetworkStatus(LEISURE);
        if (mobileNetworkAssRepository.getService().exists(Wrappers.lambdaQuery(MobileNetworkAssociation.class)
                .eq(MobileNetworkAssociation::getNetworkId, mobileNetwork.getId()))) {
            mobileNetwork.setNetworkStatus(BINDING);
        }
        mobileNetworkRepository.updateById(mobileNetwork);
        // 续费成功立即关掉该代理的单卡，并让通知侧从批次成员中剔除
        try {
            cn.callfans.mobile.api.service.notice.param.NoticeReportParam param =
                    new cn.callfans.mobile.api.service.notice.param.NoticeReportParam();
            param.setEventId("n2-renew-" + mobileNetwork.getId() + "-" + System.currentTimeMillis());
            param.setNoticeType("N2");
            param.setPhase("resolve");
            param.setAggregationKey("N2:proxy:" + mobileNetwork.getId() + ":PROXY_ARREARAGE");
            param.setBizId(String.valueOf(mobileNetwork.getId()));
            noticeCenterServiceProvider.getObject().report(param);
        } catch (Exception e) {
            log.warn("代理续费后关闭 N2 通知失败, networkId={}", mobileNetwork.getId(), e);
        }
    }

    /**
     * 计算续费后的到期时间。
     * <p>
     * 显式指定：精确使用该值（不再叠加 6 个月），且必须晚于当前时间；
     * 未指定：在原到期时间上加 6 个月，原值为空时以当前时间为基准（历史数据到期时间缺失时不抛空指针）。
     *
     * @param currentExpiration 当前到期时间，可为 null
     * @param specified         调用方指定的到期时间，可为 null
     * @return 续费后的到期时间
     */
    private LocalDateTime resolveRenewExpiration(LocalDateTime currentExpiration, LocalDateTime specified) {
        LocalDateTime now = LocalDateTime.now();
        if (specified == null) {
            LocalDateTime base = currentExpiration == null ? now : currentExpiration;
            return base.plusMonths(6);
        }
        if (specified.isBefore(now)) {
            String message = messageSource.getMessage("expiration.time.before.now",
                    null, "到期时间不能早于当前时间", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        return specified;
    }

    /**
     * 查询网络协议
     *
     * @return 结果
     */
    @Override
    public List<String> selectNetworkAgreement() {
        List<MobileNetwork> mobileNetworks = mobileNetworkRepository.list();
        if (ObjectUtil.isEmpty(mobileNetworks)) {
            return Collections.emptyList();
        }
        // 过滤出协议字段
        return mobileNetworks.stream()
                .map(MobileNetwork::getAgreement)
                .filter(Objects::nonNull)
                .map(ProtocolTypeEnum::name)
                .map(String::toUpperCase)
                .distinct()
                .toList();
    }

    /**
     * 绑定网络
     *
     * @param dto 参数
     */
    @Override
    public void bindNetwork(MobileNetworkBindDTO dto) {
        MobileNetwork mobileNetwork = mobileNetworkRepository.getById(dto.getId());
        if (ObjectUtil.isEmpty(mobileNetwork)) {
            String message = messageSource.getMessage("network.config.not.exists",
                    null, "该网络配置不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        // 提取所有 phoneId 用于删除旧的绑定关系
        List<String> phoneIds = dto.getPhones().stream()
                .map(MobileNetworkBindDTO.PhoneInfo::getPhoneId)
                .toList();

        // 删除这些设备上次的绑定关系
        if (!phoneIds.isEmpty()) {
            mobileNetworkAssRepository.delBatch(
                    new LambdaQueryWrapper<MobileNetworkAssociation>()
                            .in(MobileNetworkAssociation::getPhoneId, phoneIds)
            );
        }

        // 创建新的绑定关系
        List<MobileNetworkAssociation> associations = new ArrayList<>();
        dto.getPhones().forEach(node -> {
            associations.add(MobileNetworkAssociation.builder()
                    .networkId(mobileNetwork.getId())
                    .phoneId(node.getPhoneId()).phoneIp(node.getPhoneIp())
                    .build());
        });
        if (!associations.isEmpty() && mobileNetworkAssRepository.saveBatch(associations)
                && !ARREARAGE.equals(mobileNetwork.getNetworkStatus())) {
            ChainWrappers.lambdaUpdateChain(mobileNetworkRepository.getMapper())
                    .set(MobileNetwork::getNetworkStatus, BINDING)
                    .eq(MobileNetwork::getId, mobileNetwork.getId()).update();
        }
    }

    /**
     * 解绑网络
     *
     * @param dto 参数
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void unbindNetwork(MobileNetworkUnbindDTO dto) {
        MobileNetwork mobileNetwork = mobileNetworkRepository.getById(dto.getId());
        if (ObjectUtil.isEmpty(mobileNetwork)) {
            String message = messageSource.getMessage("network.config.not.exists",
                    null, "该网络配置不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        if (ObjectUtil.isEmpty(dto.getAssIds())) {
            return;
        }

        // 获取要解绑的关联记录
        List<MobileNetworkAssociation> mobileNetworkAssociations = mobileNetworkAssRepository.getService()
                .list(new LambdaQueryWrapper<MobileNetworkAssociation>().in(MobileNetworkAssociation::getId, dto.getAssIds()));

        int successCount = 0;
        List<String> skippedOffline = new ArrayList<>();
        List<String> failedDisable = new ArrayList<>();
        String networkIdStr = String.valueOf(mobileNetwork.getId());

        // 解绑时要确认"设备上不该再有这组代理"，需要知道原来指向哪
        ProxySplitLinkVO staleProxy = resolveStaleProxy(mobileNetwork);
        String staleProxyHost = staleProxy == null ? null : staleProxy.getProxyLinkIp();
        Integer staleProxyPort = staleProxy == null || StrUtil.isBlank(staleProxy.getProxyLinkPort())
                ? null : Integer.valueOf(staleProxy.getProxyLinkPort());

        for (MobileNetworkAssociation mobileNetworkAssociation : mobileNetworkAssociations) {
            String phoneId = mobileNetworkAssociation.getPhoneId();
            String deviceIp = mobileNetworkAssociation.getPhoneIp();
            // 清除 pending 下发待办（无论设备是否在线，解绑即清）
            deletePendingProxy(phoneId, networkIdStr);

            // 查 chipCode
            String chipCode = mobileNetworkAssRepository.getChipCodeByDeviceId(phoneId);
            // 云机走云平台接口，不依赖设备 IP（平台内网 IP 会随容器重建变化）
            boolean cloudPhone = isCloudPhone(chipCode);

            // IP 校验：空或格式不正确 → 删绑定 + 收集失败（云机除外）
            if (!cloudPhone && (StrUtil.isBlank(deviceIp) || !IpUtil.isValidIp(deviceIp))) {
                mobileNetworkAssRepository.delBatchByIds(Collections.singletonList(mobileNetworkAssociation.getId()));
                failedDisable.add(phoneId);
                continue;
            }

            // 查设备主表
            MobileDevice device = resolveProxyDevice(phoneId, deviceIp, cloudPhone);

            if (ObjectUtil.isEmpty(device)) {
                // 设备不存在 → 直接删绑定
                mobileNetworkAssRepository.delBatchByIds(Collections.singletonList(mobileNetworkAssociation.getId()));
                continue;
            }

            if (DeviceStateEnum.OFFLINE.toString().equals(device.getDeviceStatus())) {
                // 设备离线 → 删 DB 绑定 + 写 pending disable（待开机后补停）
                mobileNetworkAssRepository.delBatchByIds(Collections.singletonList(mobileNetworkAssociation.getId()));
                if (Boolean.TRUE.toString().equals(mobileNetwork.getOperationStatus()) && StrUtil.isNotBlank(chipCode)) {
                    writePendingDisableProxy(phoneId, networkIdStr, deviceIp, chipCode);
                }
                skippedOffline.add(phoneId);
                log.info("设备 {} 离线，已写入代理停用待办", phoneId);
                continue;
            }

            // 设备在线 → 删绑定 + 停用代理
            mobileNetworkAssRepository.delBatchByIds(Collections.singletonList(mobileNetworkAssociation.getId()));

            if (StrUtil.isBlank(chipCode)) {
                // chipCode 为空，无法停用代理，仅删绑定
                successCount++;
                continue;
            }

            try {
                // 不再以 operation_status 作为是否停用的前提。
                // 启用校验失败时 operation_status 会保持 false，但代理可能已经写进设备了；
                // 按状态跳过停用就会在设备上留下孤儿代理（线上已实测发生）。
                // 停用本身是幂等的，多打一次 adb 换"不留脏配置"值得。
                if (isAdbDevice(chipCode)) {
                    disableAiboxProxyWithVerify(deviceIp, staleProxyHost, staleProxyPort);
                } else if (isCloudFuture(chipCode)) {
                    stopCloudPhoneProxy(device);
                } else if (cloudPhone) {
                    stopProxyWithCloudPhone(phoneId);
                } else {
                    log.info("设备 {} 芯片类型 {} 不支持代理停用", phoneId, chipCode);
                }
                // 停用成功 → 清 pending 下发待办（防补发幽灵）
                deletePendingProxy(phoneId, networkIdStr);
                successCount++;
            } catch (Exception e) {
                log.error("设备 {} 停用代理失败，写入待办等待重试: {}", phoneId, e.getMessage());
                writePendingDisableProxy(phoneId, networkIdStr, deviceIp, chipCode);
                failedDisable.add(phoneId);
            }
        }

        // 循环结束后：统一清理协议 + 更新网络状态
        removeProtocol(mobileNetwork);
        updateNetworkStatusAfterUnbind(mobileNetwork);

        log.info("解绑网络完成: 成功 {} 台, 离线待补停 {} 台, 失败 {} 台, networkId={}",
                successCount, skippedOffline.size(), failedDisable.size(), networkIdStr);
    }

    /**
     * 停用云端未来代理
     *
     * @param device 设备
     */
    private void stopCloudPhoneProxy(MobileDevice device) {
        String proxyUrl = "http://" + device.getDeviceIp() + ":18081/app/proxy";
        CloudFutureResp<T> tCloudFutureResp = cloudFutureClient.cancelProxy(cloudAddress, cloudPortValue, device.getDeviceCode(), proxyUrl);
        if (tCloudFutureResp == null || tCloudFutureResp.getStatus_code() != 0) {
            log.error("云端未来停用代理失败, deviceCode={}", device.getDeviceCode());
            String message = messageSource.getMessage("proxy.disable.failed",
                    null, "停用代理失败", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
    }

    /**
     * 解绑后更新网络状态（循环外调一次）。
     * <p>
     * 统计剩余关联数，0 则关闭代理 + 置空闲。
     */
    private void updateNetworkStatusAfterUnbind(MobileNetwork mobileNetwork) {
        long remainingCount = mobileNetworkAssRepository.getService()
                .count(new LambdaQueryWrapper<MobileNetworkAssociation>()
                        .eq(MobileNetworkAssociation::getNetworkId, mobileNetwork.getId()));

        if (remainingCount == 0) {
            mobileNetwork.setOperationStatus(Boolean.FALSE.toString());

            if (!ARREARAGE.equals(mobileNetwork.getNetworkStatus()) &&
                    !INVALID.equals(mobileNetwork.getNetworkStatus())) {
                mobileNetwork.setNetworkStatus(LEISURE);
            }
        }

        mobileNetworkRepository.updateById(mobileNetwork);
    }

    /**
     * 查询节点
     *
     * @return 结果
     */
    @Override
    public Page<MobileNetworkNodeVO> selectNodes(MobileNetworkNodeDTO dto) {
        Long userId;
        try {
            LoginUser loginUser = SecurityUtils.getLoginUser();
            userId = loginUser.getUserId();
        } catch (Exception e) {
            userId = Long.valueOf(dto.getUserId());
        }

        SelectDeviceByUserIdParam copy = PropertyUtils.copy(dto, SelectDeviceByUserIdParam.class);
        copy.setUserId(userId.toString()).setIsAdmin(SecurityUtils.isAdmin(userId));
        copy.setDeviceIp(dto.getPhoneIp());
        Page<PageDeviceByUserIdDTO> pageDeviceByUserIdDTOPage = mobileDeviceService.selectMobileByUserId(copy);

        List<MobileNetworkNodeVO> voList = new ArrayList<>();
        long totalNum = 0;

        if (pageDeviceByUserIdDTOPage != null && CollUtil.isNotEmpty(pageDeviceByUserIdDTOPage.getRecords())) {
            voList = pageDeviceByUserIdDTOPage.getRecords().stream()
                    .map(device -> PropertyUtils.toBean(device, MobileNetworkNodeVO.class))
                    .collect(Collectors.toCollection(ArrayList::new));
            totalNum = pageDeviceByUserIdDTOPage.getTotal();
        }

        List<MobileNetworkAssociation> bindIpInfos = mobileNetworkAssRepository.list(Wrappers.lambdaQuery(MobileNetworkAssociation.class).eq(
                MobileNetworkAssociation::getNetworkId, dto.getNetworkId()
        ));

        if (CollUtil.isNotEmpty(bindIpInfos)) {
            List<String> bindIps = bindIpInfos.stream().map(MobileNetworkAssociation::getPhoneIp).toList();
            voList.removeIf(vo -> bindIps.contains(vo.getDeviceIp()));
            if (CollUtil.isNotEmpty(bindIpInfos)) {
                totalNum -= bindIps.size();
            }
        }

        Page<MobileNetworkNodeVO> result = new Page<>();
        result.setRecords(new ArrayList<>(voList));
        result.setTotal(totalNum);
        result.setRecords(result.getRecords().stream().distinct().collect(Collectors.toCollection(ArrayList::new)));

        List<MobileNetworkAssociation> mobileNetworks = mobileNetworkAssRepository.list(
                Wrappers.lambdaQuery(MobileNetworkAssociation.class).ne(StrUtil.isNotBlank(dto.getNetworkId()), MobileNetworkAssociation::getNetworkId, dto.getNetworkId())
        );
        if (ObjectUtil.isEmpty(mobileNetworks)) {
            return result;
        }

        Set<String> boundIps = mobileNetworks.stream()
                .map(MobileNetworkAssociation::getPhoneIp)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        result.getRecords().forEach(vo -> {
            if (boundIps.contains(vo.getDeviceIp())) {
                vo.setDisabled(true);
            } else {
                vo.setDisabled(false);
            }
        });
        return result;
    }

    /**
     * 更新代理配置
     *
     * @param dto 网络id
     */
    @Override
    public void updateProxy(MobileNetworkProxyDTO dto) {

        if (Boolean.FALSE.equals(dto.getOperationStatus())) {
            String message = messageSource.getMessage("proxy.disabled",
                    null, "请选择要开启的代理", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        MobileNetwork mobileNetwork = mobileNetworkRepository.getService().getById(dto.getNetworkId());
        if (ObjectUtil.isEmpty(mobileNetwork)) {
            String message = messageSource.getMessage("network.config.not.exists",
                    null, "该网络配置不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        if (LEISURE.equals(mobileNetwork.getNetworkStatus())) {
            String message = messageSource.getMessage("network.not.bound",
                    null, "该网络暂未绑定节点，请绑定后重试", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        if (INVALID.equals(mobileNetwork.getNetworkStatus())) {
            String message = messageSource.getMessage("network.invalid",
                    null, "该网络已失效，请更换后重试", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        if (ARREARAGE.equals(mobileNetwork.getNetworkStatus())) {
            String message = messageSource.getMessage("network.arrearage",
                    null, "该网络已欠费，请续费后重试", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        if (!BINDING.equals(mobileNetwork.getNetworkStatus())) {
            String message = messageSource.getMessage("node.not.bound",
                    null, "该节点未绑定,请绑定后重试", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }


        List<MobileNetworkAssociation> mobileNetworkAssociations = mobileNetworkAssRepository.getService().list(new LambdaQueryWrapper<MobileNetworkAssociation>().eq(MobileNetworkAssociation::getNetworkId, mobileNetwork.getId()));
        if (ObjectUtil.isEmpty(mobileNetworkAssociations)) {
            String message = messageSource.getMessage("network.not.bound",
                    null, "该网络暂未绑定节点，请绑定后重试", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        String protocol = String.valueOf(mobileNetwork.getAgreement()).toUpperCase();
        String networkLink = mobileNetwork.getNetworkLink();

        // 提取host和端口
        String host = "";
        int port = 0;
        // 提取用户名和密码（仅在格式1中存在）
        String user = "";
        String pass = "";

        if (ProtocolTypeEnum.VMESS.toString().equals(protocol)) {
            // 校验链接是否是vmess://开头的
            if (!networkLink.startsWith("vmess://")) {
                String message = messageSource.getMessage("network.link.invalid",
                        null, "网络链接必须是vmess://开头", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }

            // 转换协议
            VmessResponse<T> parse = protocolClient.parse(address, portValue, networkLink);
            if (ObjectUtil.isEmpty(parse)) {
                log.error("转换vmess协议失败");
                return;
            }

            // 添加vmess
            ProtocolAddDTO protocolAddDTO = new ProtocolAddDTO();
            protocolAddDTO.setOutboundAddr(networkLink);
            VmessAddResponse<T> addResponse = protocolClient.add(address, portValue, protocolAddDTO);
            if ("failed".equals(addResponse.getState())) {

                // 查询是否有相同的vmess协议，直接使用转换后的socks5代理
                List<MobileNetwork> mobileNetworkList = mobileNetworkRepository.list(new LambdaQueryWrapper<MobileNetwork>().eq(MobileNetwork::getNetworkLink, networkLink));
                if (CollUtil.isNotEmpty(mobileNetworkList)) {
                    String inboundTag = "";
                    String outboundTag = "";
                    String proxyAddr = "";
                    for (MobileNetwork network : mobileNetworkList) {
                        if (ObjectUtil.isNotEmpty(network.getInboundTag()) && ObjectUtil.isNotEmpty(network.getOutboundTag()) && ObjectUtil.isNotEmpty(network.getProxyAddr())) {
                            // socks5://172.25.1.211:35721
                            host = network.getProxyAddr().substring(network.getProxyAddr().indexOf("://") + 3).split(":")[0];
                            port = Integer.parseInt(network.getProxyAddr().substring(network.getProxyAddr().lastIndexOf(":") + 1));
                            networkLink = host + ":" + port;
                            protocol = I18nUtils.getMessage(ProtocolTypeEnum.SOCKS5.getContent()).toLowerCase();
                            inboundTag = network.getInboundTag();
                            outboundTag = network.getOutboundTag();
                            proxyAddr = network.getProxyAddr();
                            break;
                        }
                    }
                    mobileNetwork.setInboundTag(inboundTag);
                    mobileNetwork.setOutboundTag(outboundTag);
                    mobileNetwork.setProxyAddr(proxyAddr);

                    mobileNetworkRepository.updateById(mobileNetwork);
                } else {
                    // 解除vmess
                    ProtocolDelDTO protocolDelDTO = new ProtocolDelDTO();
                    protocolDelDTO.setInboundTag(mobileNetwork.getInboundTag());
                    protocolDelDTO.setOutboundTag(mobileNetwork.getOutboundTag());
                    VmessDelResponse<T> remove = protocolClient.remove(address, portValue, protocolDelDTO);
                    if (ObjectUtil.isEmpty(remove) && !"success".equals(remove.getState())) {
                        log.error("解除vmess失败");
                        return;
                    }
                    addResponse = protocolClient.add(address, portValue, protocolAddDTO);

                    networkLink = addResponse.getInboundAddr() + ":" + addResponse.getInboundPort();
                    protocol = ProtocolTypeEnum.SOCKS5.name();

                    updateMobileNetwork(addResponse, mobileNetwork);
                }
            } else {
                networkLink = addResponse.getInboundAddr() + ":" + addResponse.getInboundPort();
                protocol = ProtocolTypeEnum.SOCKS5.name();

                updateMobileNetwork(addResponse, mobileNetwork);
            }

        }
        // 解析网络链接，兼容三种格式：
        // 格式0: protocol://host:port:user:pass
        //         (如：socks5://dp1.topip.juntree.com:10152:u:p)
        // 格式1: host:port:user:pass (如：static-gaoji.ip3366.net:28640:v2cB4NpJBT_3:z68TsHL9)
        // 格式2: ip:port (如：172.25.0.71:10801)
        //
        // 平台允许 socks5:// / http:// / https:// 前缀入库，下发时必须剥离前缀再切分，
        // 否则 parts[0] 会拿到协议名（如 "socks5"）而误把"协议"当 host。
        // 落库的四元组兜底：Lite/表单允许把 host/port/user/pass 分字段保存，
        // networkLink 可能只有 host:port（甚至只有协议链接），不能只看链接解析结果。
        String storedHost = StrUtil.isNotBlank(mobileNetwork.getProxyLinkIp())
                ? mobileNetwork.getProxyLinkIp() : mobileNetwork.getIp();
        String storedPort = mobileNetwork.getProxyLinkPort();
        String storedUser = mobileNetwork.getUsername();
        String storedPass = mobileNetwork.getPassword();

        String linkForParse = networkLink == null ? "" : networkLink;
        int schemeIdx = linkForParse.indexOf("://");
        if (schemeIdx >= 0) {
            linkForParse = linkForParse.substring(schemeIdx + 3);
        }
        while (linkForParse.startsWith("/")) {
            linkForParse = linkForParse.substring(1);
        }
        String[] parts = linkForParse.split(":", -1);

        if (parts.length >= 2 && StrUtil.isNotBlank(parts[0]) && StrUtil.isNotBlank(parts[1])) {
            host = parts[0];

            // 尝试解析端口
            String portStr = parts[1];
            try {
                // 检查端口部分是否为纯数字
                port = Integer.parseInt(portStr);
            } catch (NumberFormatException e) {
                // 如果parts[1]不是纯数字，说明可能是格式1，需要重新解析
                Pattern pattern = Pattern.compile(":([0-9]+):");
                Matcher matcher = pattern.matcher(linkForParse);
                String actualPort = "";
                if (matcher.find()) {
                    actualPort = matcher.group(1);
                    if (actualPort != null && !actualPort.isEmpty()) {
                        try {
                            port = Integer.parseInt(actualPort);
                        } catch (NumberFormatException ex) {
                            String message = messageSource.getMessage("port.number.format.error",
                                    null, "端口号格式错误", LocaleContextHolder.getLocale());
                            throw new BusinessException(message);
                        }
                    }
                } else {
                    String message = messageSource.getMessage("network.link.format.error",
                            null, "网络链接格式错误，无法解析端口", LocaleContextHolder.getLocale());
                    throw new BusinessException(message);
                }
            }
        } else if (StrUtil.isNotBlank(storedHost) && StrUtil.isNotBlank(storedPort)) {
            // 链接为空/不完整时，用落库的代理四元组兜底（兼容分开录入或仅保存链接识别结果的场景）
            host = storedHost.trim();
            try {
                port = Integer.parseInt(storedPort.trim());
            } catch (NumberFormatException ex) {
                String message = messageSource.getMessage("port.number.format.error",
                        null, "端口号格式错误", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }
        } else {
            String message = messageSource.getMessage("network.link.format.error",
                    null, "网络链接格式错误，缺少主机或端口信息", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }


        if (parts.length >= 4 && port != 0) {
            // 检查是否为格式1（host:port:user:pass）
            // 验证端口是否在预期位置（parts[1]应该是端口）
            try {
                Integer.parseInt(parts[1]);
                user = parts[2];
                pass = parts[3];
            } catch (NumberFormatException e) {
                String message = messageSource.getMessage("network.link.format.invalid",
                        null, "网络链接格式错误，无法解析用户名和密码", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }
        }
        // 链接里没带凭据（如仅 host:port）时回退到落库的用户名/密码
        if (StrUtil.isBlank(user) && StrUtil.isNotBlank(storedUser)) {
            user = storedUser;
        }
        if (StrUtil.isBlank(pass) && StrUtil.isNotBlank(storedPass)) {
            pass = storedPass;
        }

        // 容错模式：逐台下发，单台失败不中断整批；OFFLINE/失败设备写 pending 待开机后补发
        int successCount = 0;
        List<String> skippedDevices = new ArrayList<>();
        List<String> failedDevices = new ArrayList<>();
        // 失败原因，用于把真实原因透出到前端，而不是只回一句"更新代理配置失败"
        Map<String, String> failReasons = new LinkedHashMap<>();
        String networkIdStr = String.valueOf(mobileNetwork.getId());

        // 先把这批设备的芯片类型查出来（下面循环里也要用，提前查一次顺带避免重复查库）
        Map<String, String> chipCodeByPhoneId = new LinkedHashMap<>();
        boolean allCloudPhone = !mobileNetworkAssociations.isEmpty();
        for (MobileNetworkAssociation association : mobileNetworkAssociations) {
            String chipCode = mobileNetworkAssRepository.getChipCodeByDeviceId(association.getPhoneId());
            chipCodeByPhoneId.put(association.getPhoneId(), chipCode);
            if (!isCloudPhone(chipCode)) {
                allCloudPhone = false;
            }
        }

        // 平台侧先经该代理取一次出口 IP：既是设备侧出口的比对基准，也是代理存活性的第一道判据
        String expectProxyExitIp = null;
        if (allCloudPhone) {
            // 云机不走这条路：云机跑在云平台容器里，它的出网路径跟本服务容器不是一回事，
            // 用本服务容器的出口去判云机代理的存活，判的是「本服务到代理通不通」，
            // 不是「云机到代理通不通」，会把本来能用的代理误判成死代理。
            // 云机代理的可用性由云平台的预探测负责（phone/proxy/start 内部会从板卡侧探测）。
            log.info("本批全是云机，跳过平台侧代理出口 IP 预检（云机代理可用性由云平台预探测负责）");
        } else {
            expectProxyExitIp = resolveProxyExitIp(host, port, user, pass);

            // 预检：平台侧经该代理都出不了网，说明代理本身是死的。
            // 这时候继续下发只会把死代理铺满设备，而设备配置和引擎状态全会显示正常 —— 最难发现的那种假成功。
            if (expectProxyExitIp == null && proxyPrecheckRequired) {
                throw new BusinessException("代理不可用：平台经该代理（" + host + ":" + port + "）无法访问外网，"
                        + "请先在代理池测试该代理，确认可用后再启用。已中止下发，未改动任何设备");
            }
        }

        for (MobileNetworkAssociation mobileNetworkAssociation : mobileNetworkAssociations) {
            String phoneId = mobileNetworkAssociation.getPhoneId();
            String deviceIp = mobileNetworkAssociation.getPhoneIp();

            // 前置校验：chipCode / 设备存在性 / IP 格式 —— 失败收集不中断
            String chipCode = chipCodeByPhoneId.get(phoneId);
            if (StrUtil.isBlank(chipCode)) {
                log.warn("代理下发跳过：设备 {} 的 ARM 不存在", phoneId);
                failedDevices.add(phoneId);
                failReasons.put(phoneId, "设备缺少 ARM 芯片编码");
                continue;
            }

            // 云机按设备编号查（平台内网 IP 会随容器重建变化），其它设备按 IP 查
            boolean cloudPhone = isCloudPhone(chipCode);
            MobileDevice device = resolveProxyDevice(phoneId, deviceIp, cloudPhone);
            if (ObjectUtil.isEmpty(device)) {
                log.warn("代理下发跳过：设备 {} 不存在（IP={}）", phoneId, deviceIp);
                failedDevices.add(phoneId);
                failReasons.put(phoneId, "设备不存在（IP=" + deviceIp + "）");
                continue;
            }

            // 设备离线 → 写 pending 记录，等开机后补发
            if (DeviceStateEnum.OFFLINE.toString().equals(device.getDeviceStatus())) {
                log.info("设备 {} 已离线，写入代理待办记录", phoneId);
                writePendingProxy(phoneId, networkIdStr, host, port, user, pass, protocol, chipCode);
                skippedDevices.add(phoneId);
                continue;
            }

            // 云机走云平台接口，不依赖设备 IP；其它设备必须 IP 格式正确
            if (!cloudPhone && (StrUtil.isBlank(deviceIp) || !IpUtil.isValidIp(deviceIp))) {
                log.warn("代理下发跳过：设备 {} 的 IP 格式不正确", phoneId);
                failedDevices.add(phoneId);
                failReasons.put(phoneId, "设备 IP 格式不正确（" + deviceIp + "）");
                continue;
            }

            try {
                if (isAdbDevice(chipCode)) {
                    // AIBOX_L02 等 ADB 设备：dump 回读 + 出口 IP 校验，不通过则自动重试一次，
                    // 仍不通过才算失败。退出码 0 不能作为成功依据（dg 参数不认识时同样返回 Success）。
                    provisionAiboxProxyWithVerify(deviceIp, protocol, host, port, user, pass, expectProxyExitIp);
                } else if (isCloudFuture(chipCode)) {
                    configureProxyWithCloudFuture(device, deviceIp, host, port, user, pass);
                } else if (cloudPhone) {
                    configureProxyWithCloudPhone(phoneId, protocol, host, port, user, pass);
                } else {
                    log.info("设备 {} 芯片类型 {} 不支持代理", phoneId, chipCode);
                    failedDevices.add(phoneId);
                    failReasons.put(phoneId, "芯片类型 " + chipCode + " 不支持代理下发");
                    continue;
                }
                // 校验通过 → 删除 pending 记录（防重复）
                deletePendingProxy(phoneId, networkIdStr);
                successCount++;
            } catch (Exception e) {
                log.error("设备 {} 配置代理失败，写入待办记录等待重试: {}", phoneId, e.getMessage());
                writePendingProxy(phoneId, networkIdStr, host, port, user, pass, protocol, chipCode);
                failedDevices.add(phoneId);
                failReasons.put(phoneId, e.getMessage());
            }
        }

        log.info("代理下发完成：成功 {} 台，离线待补发 {} 台，失败 {} 台",
                successCount, skippedDevices.size(), failedDevices.size());

        // 有设备未通过校验时不得把网络置为"已启用"：否则调度层会按 operation_status=true
        // 把流量已经裸奔的设备派出去，这是账号被封的直接来源。
        if (!failedDevices.isEmpty()) {
            throw new BusinessException(buildProxyFailMessage(successCount, skippedDevices.size(), failedDevices, failReasons));
        }

        MobileNetwork network = BeanUtil.copyProperties(mobileNetwork, MobileNetwork.class);
        network.setOperationStatus(dto.getOperationStatus().toString());
        mobileNetworkRepository.updateById(network);
    }

    /**
     * 汇总代理下发失败信息，透出到前端。
     *
     * @param successCount  校验通过的设备数
     * @param skippedCount  离线待补发设备数
     * @param failedDevices 失败设备
     * @param failReasons   失败原因
     * @return 失败信息
     */
    private String buildProxyFailMessage(int successCount, int skippedCount,
                                         List<String> failedDevices, Map<String, String> failReasons) {
        String detail = failedDevices.stream()
                .limit(5)
                .map(id -> id + "（" + StrUtil.blankToDefault(failReasons.get(id), "未知原因") + "）")
                .collect(Collectors.joining("；"));
        String suffix = failedDevices.size() > 5 ? "等 " + failedDevices.size() + " 台" : "";
        return "代理下发未全部生效：成功 " + successCount + " 台，失败 " + failedDevices.size() + " 台"
                + (skippedCount > 0 ? "，离线待补发 " + skippedCount + " 台" : "")
                + "。失败明细：" + detail + suffix;
    }

    /**
     * 向 AIBOX 设备下发代理并校验真实生效。
     * <p>
     * 流程：采样基线（dump + 出口 IP）→ 下发 → dump 回读 + 出口比对 → 未通过则等待后重试一次
     * → 仍不通过抛异常（调用方会写 pending 待补发）。
     * <p>
     * 重试一次是必要的历史行为固化：线上原先靠人工"再点一次启用"才能刷上去，这里把它自动化。
     *
     * @param deviceIp          设备 IP
     * @param protocol          协议
     * @param host              代理地址
     * @param port              代理端口
     * @param user              用户名
     * @param pass              密码
     * @param expectProxyExitIp 平台经该代理测得的出口 IP（可为 null）
     */
    private void provisionAiboxProxyWithVerify(String deviceIp, String protocol, String host, int port,
                                              String user, String pass, String expectProxyExitIp) {
        AiboxProxyVerifier.Baseline baseline = aiboxProxyVerifier.sampleBefore(deviceIp);
        AiboxProxyVerifier.Result result = null;
        for (int attempt = 1; attempt <= 2; attempt++) {
            // 下发本身抛错也要继续走校验：校验给出的原因比"命令失败"更准，
            // 而且重试必须覆盖"下发报错"和"下发成功但没生效"两种情况。
            String pushError = null;
            try {
                configureProxyWithAdb(deviceIp, protocol, host, port, user, pass);
            } catch (Exception e) {
                pushError = e.getMessage();
                log.warn("AIBOX 代理下发报错, deviceIp={}, attempt={}/2, error={}", deviceIp, attempt, pushError);
            }
            result = aiboxProxyVerifier.verify(deviceIp, protocol, host, port, user, pass,
                    baseline == null ? null : baseline.getSnapshot(),
                    baseline == null ? null : baseline.getExitIp(),
                    expectProxyExitIp);
            if (result.isPass()) {
                log.info("AIBOX 代理校验通过, deviceIp={}, attempt={}/2, status={}, reason={}",
                        deviceIp, attempt, result.getStatus(), result.getReason());
                return;
            }
            if (pushError != null) {
                result.setReason(result.getReason() + "（下发命令报错：" + pushError + "）");
            }
            log.warn("AIBOX 代理校验未通过, deviceIp={}, attempt={}/2, status={}, reason={}",
                    deviceIp, attempt, result.getStatus(), result.getReason());
            if (attempt == 1) {
                // 给 dg 引擎重新加载 / 代理链路建连留出时间，再进行第二次下发
                try {
                    TimeUnit.MILLISECONDS.sleep(1500);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new BusinessException("代理校验重试等待被中断");
                }
            }
        }
        throw new BusinessException("代理下发后校验未通过：" + result.getReason());
    }

    /**
     * 解析网络当前指向的代理地址，用于停用后回读校验「这组代理是否已经消失」。
     *
     * @param network 网络配置
     * @return 代理信息；解析失败返回 null（此时停用后跳过回读校验）
     */
    private ProxySplitLinkVO resolveStaleProxy(MobileNetwork network) {
        try {
            return splitLink(NetworkLinkDTO.builder()
                    .networkLink(network.getNetworkLink())
                    .agreement(network.getAgreement() != null ? network.getAgreement().name() : null)
                    .proxyLinkIp(StrUtil.isNotBlank(network.getProxyLinkIp()) ? network.getProxyLinkIp() : network.getIp())
                    .proxyLinkPort(network.getProxyLinkPort())
                    .username(network.getUsername())
                    .password(network.getPassword())
                    .build());
        } catch (Exception e) {
            log.warn("解析代理地址失败, networkId={}: {}", network.getId(), e.getMessage());
            return null;
        }
    }

    /**
     * 停用 AIBOX 设备上的代理并校验真实生效。
     * <p>
     * 和下发一样，停用也不能只看 adb 退出码：dg 对不认识的参数静默忽略，
     * 命令成功返回但配置没变的情况确实存在。这里 dump 回读一次，
     * 确认设备已不再指向被解绑的那个代理；不通过则重试一次，仍不通过抛异常由调用方写 pending。
     * <p>
     * dump 读不到时按 UNKNOWN 放行并告警：停用命令本身已经成功，此时再拦只会留下
     * 无意义的 pending 记录；宁可留日志人工核。
     *
     * @param deviceIp  设备 IP
     * @param staleHost 期望消失的代理地址（可为 null）
     * @param stalePort 期望消失的代理端口（可为 null）
     */
    private void disableAiboxProxyWithVerify(String deviceIp, String staleHost, Integer stalePort) {
        AiboxProxyVerifier.Result result = null;
        for (int attempt = 1; attempt <= 2; attempt++) {
            disableProxyWithAdb(deviceIp);
            result = aiboxProxyVerifier.verifyDisabled(deviceIp, staleHost, stalePort);
            if (result.isPass()) {
                log.info("AIBOX 代理停用校验通过, deviceIp={}, attempt={}/2, reason={}",
                        deviceIp, attempt, result.getReason());
                return;
            }
            if (result.getStatus() == AiboxProxyVerifier.Status.UNKNOWN) {
                log.warn("AIBOX 代理停用后无法回读校验, deviceIp={}, reason={}",
                        deviceIp, result.getReason());
                return;
            }
            log.warn("AIBOX 代理停用校验未通过, deviceIp={}, attempt={}/2, reason={}",
                    deviceIp, attempt, result.getReason());
            if (attempt == 1) {
                try {
                    TimeUnit.MILLISECONDS.sleep(1500);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new BusinessException("代理停用校验重试等待被中断");
                }
            }
        }
        throw new BusinessException("代理停用后校验未通过：" + result.getReason());
    }

    /**
     * 平台侧经指定代理取出口 IP，作为设备侧出口的比对基准。
     *
     * @param host 代理地址
     * @param port 代理端口
     * @param user 用户名
     * @param pass 密码
     * @return 出口 IP；取不到返回 null
     */
    private String resolveProxyExitIp(String host, int port, String user, String pass) {
        String exitIp = fetchExitIp(host, port, user, pass);
        if (exitIp != null) {
            return exitIp;
        }
        // 直连测不通时，若路由功能已启用则临时加路由经网关重试（与 testProxyConnection 同口径）。
        // 少了这一步会把"平台侧路由不通"误判成"代理不可用"，进而把正常网络拦在门外。
        if (routeManager.isEnabled()) {
            List<String> routedIps = routeManager.addRoute(host);
            try {
                exitIp = fetchExitIp(host, port, user, pass);
            } finally {
                routeManager.removeRoute(routedIps);
            }
        }
        if (exitIp == null) {
            log.warn("平台侧经代理取不到出口 IP, host={}, port={}", host, port);
        }
        return exitIp;
    }

    /**
     * 经指定代理访问出口 IP 接口，取出口 IP。
     *
     * @param host 代理地址
     * @param port 代理端口
     * @param user 用户名
     * @param pass 密码
     * @return 出口 IP；失败返回 null
     */
    private String fetchExitIp(String host, int port, String user, String pass) {
        try {
            Map<String, Object> response = StrUtil.isNotBlank(user) && StrUtil.isNotBlank(pass)
                    ? proxyClient.testProxyWithAuth(host, port, user, pass, PROXY_TEST_URL)
                    : proxyClient.testProxy(host, port, PROXY_TEST_URL);
            if (ObjectUtil.isEmpty(response) || response.get("ip") == null) {
                return null;
            }
            return String.valueOf(response.get("ip"));
        } catch (Exception e) {
            log.warn("经代理取出口 IP 异常, host={}, port={}: {}", host, port, e.getMessage());
            return null;
        }
    }

    private void updateMobileNetwork(VmessAddResponse<T> addResponse, MobileNetwork mobileNetwork) {
        mobileNetwork.setInboundTag(addResponse.getInboundTag());
        VmessAddResponse.OutboundDetail outboundDetail = addResponse.getOutboundDetail();
        mobileNetwork.setOutboundTag(outboundDetail.getTag());
        mobileNetwork.setProxyAddr(addResponse.getProxyAddr());

        mobileNetworkRepository.updateById(mobileNetwork);
    }

    /**
     * 云端未来代理配置
     *
     * @param device   设备
     * @param deviceIp 设备IP
     * @param host     代理ip
     * @param port     代理端口
     * @param user     代理用户名
     * @param pass     代理密码
     */
    private void configureProxyWithCloudFuture(MobileDevice device, String deviceIp, String host, int port, String user, String pass) {
        // 获取设备 sn
        String deviceSn = device.getDeviceCode();
        // 5、设置代理 - 构建完整的 proxyUrl，使用 URL 编码的& (%26) 避免被 Forest 二次编码
        StringBuilder proxyParams = new StringBuilder();
        proxyParams.append("host=").append(URLEncoder.encode(host, StandardCharsets.UTF_8));
        proxyParams.append("%26port=").append(port);  // 使用%26代替&
        if (StrUtil.isNotBlank(user) && StrUtil.isNotBlank(pass)) {
            proxyParams.append("%26user=").append(URLEncoder.encode(user, StandardCharsets.UTF_8));
            proxyParams.append("%26pass=").append(URLEncoder.encode(pass, StandardCharsets.UTF_8));
        }

        // 构建完整的 proxyUrl
        String proxyUrl = "http://" + deviceIp + ":18081/app/proxy?" + proxyParams.toString();

        CloudFutureResp<T> proxy = cloudFutureClient.setProxy(cloudAddress, cloudPortValue, deviceSn, proxyUrl, host, port, user, pass);
        if (proxy == null || !proxy.getStatus_code().equals(0)) {
            String message = messageSource.getMessage("proxy.config.update.failed",
                    null, "更新代理配置失败", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
    }

    /**
     * 云机开启代理。
     * <p>
     * 云机跑在云平台容器里，代理统一走云 IaaS 开放平台的 {@code phone/proxy/start}。
     * 平台侧是异步任务（受理后会重启云机），{@code CloudPhoneProxyService} 会等任务的终态，
     * 终态失败时这里按失败抛出，并把平台给的真实失败原因带回去
     * （比如「验证云机系统 DNS 解析失败」）。
     *
     * @param phoneId  设备编号
     * @param protocol 协议（SOCKS5 / HTTP；vmess 链路在设备侧是转出来的 socks5 入口）
     * @param host     代理主机
     * @param port     代理端口
     * @param user     代理用户名
     * @param pass     代理密码
     */
    private void configureProxyWithCloudPhone(String phoneId, String protocol, String host, int port,
                                              String user, String pass) {
        List<CloudProxyResultVO> results = cloudPhoneProxyService.startProxy(
                Collections.singletonList(phoneId), toCloudProxyProtocol(protocol), host, port, user, pass);
        CloudProxyResultVO result = CollUtil.isEmpty(results) ? null : results.get(0);
        if (result == null || !Boolean.TRUE.equals(result.getSuccess())) {
            String reason = result == null ? "平台没有返回受理结果"
                    : StrUtil.blankToDefault(result.getRemark(), "平台没有给出失败原因");
            log.error("云机 {} 开启代理失败：{}", phoneId, reason);
            String message = messageSource.getMessage("proxy.config.update.failed",
                    null, "更新代理配置失败", LocaleContextHolder.getLocale());
            throw new BusinessException(message + "：" + reason);
        }
        log.info("云机 {} 开启代理完成，平台任务编号：{}，状态：{}", phoneId, result.getTaskId(), result.getStatus());
    }

    /**
     * 云机关闭代理。
     * <p>
     * 走云 IaaS 开放平台的 {@code phone/proxy/stop}：平台会停启容器并按真实直连出口
     * 重置 GPS、时区、语言与 SIM。
     *
     * @param phoneId 设备编号
     */
    private void stopProxyWithCloudPhone(String phoneId) {
        List<CloudProxyResultVO> results = cloudPhoneProxyService.stopProxy(Collections.singletonList(phoneId));
        CloudProxyResultVO result = CollUtil.isEmpty(results) ? null : results.get(0);
        if (result == null || !Boolean.TRUE.equals(result.getSuccess())) {
            String reason = result == null ? "平台没有返回受理结果" : result.getRemark();
            log.error("云机 {} 关闭代理失败：{}", phoneId, reason);
            String message = messageSource.getMessage("proxy.disable.failed",
                    null, "停用代理失败", LocaleContextHolder.getLocale());
            throw new BusinessException(message + "：" + reason);
        }
        log.info("云机 {} 关闭代理完成，平台任务编号：{}，状态：{}", phoneId, result.getTaskId(), result.getStatus());
    }

    /**
     * 把协议名换算成云机代理能用的协议。
     * <p>
     * vmess 链路在设备侧拿到的是协议服务转出来的 socks5 入口，所以对云机一律按 SOCKS5 下发。
     *
     * @param protocol 协议名
     * @return 协议名
     */
    private String toCloudProxyProtocol(String protocol) {
        if (StrUtil.isBlank(protocol)) {
            return protocol;
        }
        if ("VMESS".equalsIgnoreCase(protocol.trim())) {
            return "SOCKS5";
        }
        return protocol;
    }

    /**
     * 查设备：云机按设备编号查，其它设备按 IP 查。
     * <p>
     * 云机在平台容器里，{@code device_ip} 是平台内网地址，容器重建后会变，
     * 按 IP 查会查不到设备，所以云机一律按设备编号查。
     *
     * @param phoneId    设备编号
     * @param deviceIp   设备 IP
     * @param cloudPhone 是否云机
     * @return 设备；查不到返回 null
     */
    private MobileDevice resolveProxyDevice(String phoneId, String deviceIp, boolean cloudPhone) {
        if (cloudPhone) {
            List<MobileDevice> devices = mobileDeviceService.listByDeviceIds(Collections.singletonList(phoneId));
            return CollUtil.isEmpty(devices) ? null : devices.get(0);
        }
        return mobileDeviceService.getDeviceByIp(deviceIp);
    }

    // ==================== 代理延迟下发 pending 机制 ====================

    /**
     * 写入代理待办记录到 Redis Hash（TTL 7 天）。
     * <p>
     * 设备 OFFLINE 或下发失败时调用，记录代理快照，等待设备开机后补发。
     *
     * @param phoneId  设备 ID
     * @param networkId 代理 ID
     * @param host     代理地址
     * @param port     代理端口
     * @param user     用户名
     * @param pass     密码
     * @param protocol 协议类型
     * @param chipCode 芯片编码
     */
    private void writePendingProxy(String phoneId, String networkId, String host, int port,
                                   String user, String pass, String protocol, String chipCode) {
        try {
            String key = RedisKeyUtils.PROXY_PENDING_DEVICE + phoneId;
            Map<String, Object> snapshot = new HashMap<>();
            snapshot.put("networkId", networkId);
            snapshot.put("host", host);
            snapshot.put("port", port);
            snapshot.put("user", user);
            snapshot.put("pass", pass);
            snapshot.put("protocol", protocol);
            snapshot.put("chipCode", chipCode);
            snapshot.put("createdAt", System.currentTimeMillis());
            redisUtil.hset(key, networkId, snapshot, 7 * 24 * 3600);
        } catch (Exception e) {
            log.warn("写入代理待办记录失败，设备 {}: {}", phoneId, e.getMessage());
        }
    }

    /**
     * 删除指定设备的指定代理待办记录。
     *
     * @param phoneId  设备 ID
     * @param networkId 代理 ID
     */
    private void deletePendingProxy(String phoneId, String networkId) {
        try {
            redisUtil.hdel(RedisKeyUtils.PROXY_PENDING_DEVICE + phoneId, networkId);
        } catch (Exception e) {
            log.warn("删除代理待办记录失败，设备 {}: {}", phoneId, e.getMessage());
        }
    }

    /**
     * 尝试补发待办代理配置（供设备开机事件与健康过滤懒检查调用）。
     * <p>
     * 查询 Redis pending 记录，存在则异步下发，成功后删除记录。
     * 补发前回查 DB 确认代理仍处于启用状态，避免给已停用/删除的代理做无效下发。
     *
     * @param phoneId 设备 ID
     */
    @Override
    public boolean tryProvisionPendingProxy(String phoneId) {
        String key = RedisKeyUtils.PROXY_PENDING_DEVICE + phoneId;
        try {
            if (!redisUtil.hasKey(key)) {
                return true;
            }
            Map<Object, Object> pendingMap = redisUtil.hmget(key);
            if (pendingMap == null || pendingMap.isEmpty()) {
                return true;
            }

            boolean allSuccess = true;
            // 同一代理的出口 IP 只探一次：补发一台设备时没必要重复打代理
            Map<String, String> exitIpCache = new HashMap<>();
            for (Map.Entry<Object, Object> entry : pendingMap.entrySet()) {
                String networkId = String.valueOf(entry.getKey());
                try {
                    // 回查 DB：代理是否仍启用
                    MobileNetwork network = mobileNetworkRepository.getById(networkId);
                    if (network == null || !Boolean.TRUE.toString().equals(network.getOperationStatus())) {
                        log.info("代理 {} 已停用或删除，清除设备 {} 的待办记录", networkId, phoneId);
                        deletePendingProxy(phoneId, networkId);
                        continue;
                    }

                    // 回查设备状态
                    MobileNetworkAssociation assoc = mobileNetworkAssRepository.getService().getOne(
                            new LambdaQueryWrapper<MobileNetworkAssociation>()
                                    .eq(MobileNetworkAssociation::getPhoneId, phoneId)
                                    .eq(MobileNetworkAssociation::getNetworkId, networkId));
                    if (assoc == null) {
                        deletePendingProxy(phoneId, networkId);
                        continue;
                    }

                    // 设备在线，补发代理
                    String chipCode = mobileNetworkAssRepository.getChipCodeByDeviceId(phoneId);
                    if (StrUtil.isBlank(chipCode)) {
                        deletePendingProxy(phoneId, networkId);
                        continue;
                    }

                    // 回查设备状态（云机按设备编号查，平台内网 IP 会随容器重建变化）
                    MobileDevice device = resolveProxyDevice(phoneId, assoc.getPhoneIp(), isCloudPhone(chipCode));
                    if (device == null || DeviceStateEnum.OFFLINE.toString().equals(device.getDeviceStatus())) {
                        // 设备仍离线，保留 pending 等下次触发
                        log.info("设备 {} 待办代理 {} 暂不补发：{}", phoneId, networkId,
                                device == null ? "按 IP " + assoc.getPhoneIp() + " 查不到设备" : "设备状态=OFFLINE");
                        allSuccess = false;
                        continue;
                    }

                    // 解析当前代理参数（从 DB 重新解析，避免用快照过期数据）
                    ProxySplitLinkVO proxyInfo = splitLink(NetworkLinkDTO.builder()
                            .networkLink(network.getNetworkLink())
                            .agreement(network.getAgreement() != null ? network.getAgreement().name() : null)
                            .proxyLinkIp(StrUtil.isNotBlank(network.getProxyLinkIp()) ? network.getProxyLinkIp() : network.getIp())
                            .proxyLinkPort(network.getProxyLinkPort())
                            .username(network.getUsername())
                            .password(network.getPassword())
                            .build());
                    if (proxyInfo == null) {
                        log.warn("代理 {} 链接解析失败，清除设备 {} 待办", networkId, phoneId);
                        deletePendingProxy(phoneId, networkId);
                        continue;
                    }

                    if (isAdbDevice(chipCode)) {
                        // 补发同样要过校验，否则"假成功"只是从首次下发转移到了补发路径。
                        // 出口基准必须一起带进来：不带的话设备侧 curl 失败会被判成"代理不可用"，
                        // 而实际可能只是 shell 拿不到出口。
                        String pendingExpectIp = exitIpCache.computeIfAbsent(networkId, k -> resolveProxyExitIp(
                                proxyInfo.getProxyLinkIp(), Integer.parseInt(proxyInfo.getProxyLinkPort()),
                                proxyInfo.getUsername(), proxyInfo.getPassword()));
                        provisionAiboxProxyWithVerify(assoc.getPhoneIp(), network.getAgreement().name(),
                                proxyInfo.getProxyLinkIp(), Integer.parseInt(proxyInfo.getProxyLinkPort()),
                                proxyInfo.getUsername(), proxyInfo.getPassword(), pendingExpectIp);
                    } else if (isCloudFuture(chipCode)) {
                        configureProxyWithCloudFuture(device, assoc.getPhoneIp(),
                                proxyInfo.getProxyLinkIp(), Integer.parseInt(proxyInfo.getProxyLinkPort()),
                                proxyInfo.getUsername(), proxyInfo.getPassword());
                    } else if (isCloudPhone(chipCode)) {
                        configureProxyWithCloudPhone(phoneId, network.getAgreement().name(),
                                proxyInfo.getProxyLinkIp(), Integer.parseInt(proxyInfo.getProxyLinkPort()),
                                proxyInfo.getUsername(), proxyInfo.getPassword());
                    } else {
                        deletePendingProxy(phoneId, networkId);
                        continue;
                    }

                    // 补发成功，清除待办
                    deletePendingProxy(phoneId, networkId);
                    log.info("设备 {} 待办代理 {} 补发成功", phoneId, networkId);
                } catch (Exception e) {
                    log.warn("设备 {} 待办代理 {} 补发失败: {}", phoneId, networkId, e.getMessage());
                    // 保留 pending，等下次触发
                    allSuccess = false;
                }
            }
            return allSuccess;
        } catch (Exception e) {
            log.warn("查询代理待办记录异常，设备 {}: {}", phoneId, e.getMessage());
            return false;
        }
    }

    // ==================== 代理延迟停用 pending disable 机制 ====================

    /**
     * 写入代理停用待办记录到 Redis Hash（TTL 7 天）。
     * <p>
     * 设备 OFFLINE 或停用失败时调用，等待设备开机后补停代理。
     *
     * @param phoneId   设备 ID
     * @param networkId 代理 ID
     * @param deviceIp  设备 IP
     * @param chipCode  芯片编码
     */
    private void writePendingDisableProxy(String phoneId, String networkId, String deviceIp, String chipCode) {
        try {
            String key = RedisKeyUtils.PROXY_PENDING_DISABLE_DEVICE + phoneId;
            Map<String, Object> snapshot = new HashMap<>();
            snapshot.put("networkId", networkId);
            snapshot.put("deviceIp", deviceIp);
            snapshot.put("chipCode", chipCode);
            snapshot.put("createdAt", System.currentTimeMillis());
            redisUtil.hset(key, networkId, snapshot, 7 * 24 * 3600);
        } catch (Exception e) {
            log.warn("写入代理停用待办记录失败，设备 {}: {}", phoneId, e.getMessage());
        }
    }

    /**
     * 删除指定设备的指定代理停用待办记录。
     *
     * @param phoneId   设备 ID
     * @param networkId 代理 ID
     */
    private void deletePendingDisableProxy(String phoneId, String networkId) {
        try {
            redisUtil.hdel(RedisKeyUtils.PROXY_PENDING_DISABLE_DEVICE + phoneId, networkId);
        } catch (Exception e) {
            log.warn("删除代理停用待办记录失败，设备 {}: {}", phoneId, e.getMessage());
        }
    }

    /**
     * 尝试补停待办代理停用（供设备开机事件调用，与 tryProvisionPendingProxy 对称）。
     * <p>
     * 查询 Redis pending disable 记录，回查 DB 确认代理仍启用且设备在线，则停用代理。
     *
     * @param phoneId 设备 ID
     * @return true 表示无待办或补停成功；false 表示有待办但补停失败
     */
    @Override
    public boolean tryDisablePendingProxy(String phoneId) {
        String key = RedisKeyUtils.PROXY_PENDING_DISABLE_DEVICE + phoneId;
        try {
            if (!redisUtil.hasKey(key)) {
                return true;
            }
            Map<Object, Object> pendingMap = redisUtil.hmget(key);
            if (pendingMap == null || pendingMap.isEmpty()) {
                return true;
            }

            boolean allSuccess = true;
            for (Map.Entry<Object, Object> entry : pendingMap.entrySet()) {
                String networkId = String.valueOf(entry.getKey());
                try {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> snapshot = (Map<String, Object>) entry.getValue();
                    String deviceIp = String.valueOf(snapshot.get("deviceIp"));
                    String chipCode = String.valueOf(snapshot.get("chipCode"));

                    // 回查 DB：网络已删除 → 清待办；operationStatus=TRUE → 用户已重新启用，无需补停
                    MobileNetwork network = mobileNetworkRepository.getById(networkId);
                    if (network == null || Boolean.TRUE.toString().equals(network.getOperationStatus())) {
                        log.info("代理 {} 已删除或已重新启用，清除设备 {} 的停用待办", networkId, phoneId);
                        deletePendingDisableProxy(phoneId, networkId);
                        continue;
                    }

                    // 回查设备状态（云机按设备编号查，平台内网 IP 会随容器重建变化）
                    MobileDevice device = resolveProxyDevice(phoneId, deviceIp, isCloudPhone(chipCode));
                    if (device == null || DeviceStateEnum.OFFLINE.toString().equals(device.getDeviceStatus())) {
                        allSuccess = false;
                        continue;
                    }

                    // 设备在线，补停代理（同样要回读校验，不能只看退出码）
                    if (isAdbDevice(chipCode)) {
                        ProxySplitLinkVO staleProxyForDisable = resolveStaleProxy(network);
                        disableAiboxProxyWithVerify(deviceIp,
                                staleProxyForDisable == null ? null : staleProxyForDisable.getProxyLinkIp(),
                                staleProxyForDisable == null || StrUtil.isBlank(staleProxyForDisable.getProxyLinkPort())
                                        ? null : Integer.valueOf(staleProxyForDisable.getProxyLinkPort()));
                    } else if (isCloudFuture(chipCode)) {
                        stopCloudPhoneProxy(device);
                    } else if (isCloudPhone(chipCode)) {
                        stopProxyWithCloudPhone(phoneId);
                    } else {
                        deletePendingDisableProxy(phoneId, networkId);
                        continue;
                    }

                    deletePendingDisableProxy(phoneId, networkId);
                    log.info("设备 {} 待办代理停用 {} 补停成功", phoneId, networkId);
                } catch (Exception e) {
                    log.warn("设备 {} 待办代理停用 {} 补停失败: {}", phoneId, networkId, e.getMessage());
                    allSuccess = false;
                }
            }
            return allSuccess;
        } catch (Exception e) {
            log.warn("查询代理停用待办记录异常，设备 {}: {}", phoneId, e.getMessage());
            return false;
        }
    }

    // ==================== ADB 连接健壮性 ====================

    /**
     * ADB 连接（含端口探测 + 超时 + 重试）。
     * <p>
     * 先 TCP probe 5555 端口，端口不通直接抛异常避免无效等待；
     * 端口通则 adb connect，10s 超时 + 2 次重试覆盖 adbd 启动抖动。
     *
     * @param deviceIp 设备 IP
     */
    private void connectAdbWithRetry(String deviceIp) {
        // TCP probe 5555 端口
        try (java.net.Socket socket = new java.net.Socket()) {
            socket.connect(new java.net.InetSocketAddress(deviceIp, 5555), 3000);
        } catch (Exception e) {
            String message = messageSource.getMessage("execute.command.failed",
                    new Object[]{"ADB端口不通: " + e.getMessage()},
                    "ADB端口不通: " + e.getMessage(), LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        // adb connect（10s 超时 + 2 次重试）
        String connectCommand = "adb connect " + deviceIp + ":5555";
        for (int attempt = 0; attempt <= 2; attempt++) {
            try {
                Process connectProcess = Runtime.getRuntime().exec(connectCommand);
                if (!connectProcess.waitFor(10, TimeUnit.SECONDS)) {
                    connectProcess.destroyForcibly();
                    log.warn("adb connect 超时, attempt={}/3", attempt + 1);
                } else if (connectProcess.exitValue() == 0) {
                    log.info("执行connect指令成功,指令:{}", connectCommand);
                    return;
                } else {
                    log.warn("adb connect 退出码 {}, attempt={}/3", connectProcess.exitValue(), attempt + 1);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new BusinessException("adb connect 被中断: " + deviceIp);
            } catch (IOException e) {
                log.warn("adb connect IO异常, attempt={}/3: {}", attempt + 1, e.getMessage());
            }
            if (attempt < 2) {
                try {
                    TimeUnit.SECONDS.sleep(2);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new BusinessException("adb connect 重试等待被中断");
                }
            }
        }
        String message = messageSource.getMessage("execute.command.failed",
                new Object[]{"adb connect " + deviceIp + " 失败，已重试 3 次"},
                "adb connect " + deviceIp + " 失败，已重试 3 次", LocaleContextHolder.getLocale());
        throw new BusinessException(message);
    }

    /**
     * 通过HTTP接口配置代理(云端未来设备)
     *
     * @param deviceIp 手机设备IP地址
     * @param protocol 协议类型
     * @param host     服务器地址
     * @param port     端口号
     * @param user     认证用户名
     * @param pass     认证密码
     */
    private void configureProxyWithHttp(String deviceIp, String protocol, String host, Integer port, String user, String pass) throws IOException, InterruptedException {
        // 构建代理配置参数
        StringBuilder params = new StringBuilder();
        params.append("protocol=").append(protocol.toLowerCase());
        params.append("&host=").append(URLEncoder.encode(host, StandardCharsets.UTF_8));
        params.append("&port=").append(port);

        if (StrUtil.isNotBlank(user)) {
            params.append("&user=").append(URLEncoder.encode(user, StandardCharsets.UTF_8));
        }

        if (StrUtil.isNotBlank(pass)) {
            params.append("&pass=").append(URLEncoder.encode(pass, StandardCharsets.UTF_8));
        }

        String url = "http://" + deviceIp + ":18081/app/proxy?" + params.toString();
        log.info("调用代理更新接口: {}", url);

        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(30))
                .GET()
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

        if (response.statusCode() != 200) {
            log.warn("代理配置更新失败，HTTP状态码: {}", response.statusCode());
            String message = messageSource.getMessage("proxy.config.update.failed",
                    new Object[]{"HTTP状态码：" + response.statusCode()},
                    "代理配置更新失败，HTTP状态码：" + response.statusCode(), LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }


        String responseBody = response.body();
        // 使用JSON解析方式判断状态码
        try {
            JsonObject jsonObject = JsonParser.parseString(responseBody).getAsJsonObject();
            int statusCode = jsonObject.get("status_code").getAsInt();
            if (statusCode == 0) {
                log.info("代理配置更新成功");
            } else {
                log.warn("代理配置更新失败，响应内容: {}", responseBody);
                String message = messageSource.getMessage("proxy.config.update.failed",
                        new Object[]{"响应内容：" + responseBody},
                        "代理配置更新失败，响应内容：" + responseBody, LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }
        } catch (Exception e) {
            log.warn("解析响应内容失败，响应内容: {}", responseBody);
            String message = messageSource.getMessage("proxy.config.update.failed",
                    new Object[]{"响应内容：" + responseBody},
                    "代理配置更新失败，响应内容：" + responseBody, LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

    }


    /** callfans.lite.proxy.preflight：warn（默认，和 standard 一样直接下发，只告警）/ block（预检不通过就不写入设备） */
    @Value("${callfans.lite.proxy.preflight:warn}")
    private String preflightMode;
    private boolean preflightBlock;
    @jakarta.annotation.PostConstruct
    void initPreflight() { preflightBlock = "block".equalsIgnoreCase(preflightMode); }

    /** 规整成 dg 认识的协议名；VMess 转出来的入口是 socks5 */
    static String normalizeDgProtocol(String protocol) {
        String p = protocol == null ? "" : protocol.trim().toLowerCase();
        if (p.startsWith("protocol.")) p = p.substring("protocol.".length());
        return switch (p) { case "socks4", "socks5", "http", "https" -> p; default -> "socks5"; };
    }

    private static final java.util.regex.Pattern PROXY_HOST_OK = java.util.regex.Pattern.compile("^[A-Za-z0-9.\\-]{1,253}$");

    /**
     * 下发代理前的预检（仅 SOCKS5）：在设备上向代理发 SOCKS5 问候（05 01 02），必须收到 05 开头的应答才算可用。
     * 不可用就抛异常、不写入 dg 配置——设备保持原来的网络；调用方会把它记成「待补发」，之后每分钟重试，代理可用时才真正下发。
     */
    private void preflightSocks5(String deviceIp, String protocol, String host, Integer port) {
        if (protocol == null || !protocol.toUpperCase().startsWith("SOCKS")) return;
        if (host == null || !PROXY_HOST_OK.matcher(host).matches() || port == null || port < 1 || port > 65535) {
            throw new BusinessException("代理地址或端口不合法，未下发");
        }
        try {
            // 注意：不能写成 `printf … | nc`——nc 读到输入结束就会退出，代理有延迟（跨境、经转发）时应答还没到就断开，会误判成「无应答」。
            // 所以用 (printf; sleep 3) 让输入保持打开 3 秒，nc 总等待 6 秒。
            String probe = "(printf '\\005\\001\\002'; sleep 3) | toybox nc -w 6 " + host + " " + port + " | od -An -tx1";
            Process p = new ProcessBuilder("adb", "-s", deviceIp + ":5555", "shell", probe).redirectErrorStream(true).start();
            String out = new String(p.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).trim();
            if (!p.waitFor(20, TimeUnit.SECONDS)) { p.destroyForcibly(); throw new BusinessException("代理探测超时，未下发"); }
            if (!out.startsWith("05")) {
                if (!preflightBlock) {
                    // 与 standard 一致：不拦截，照常用 adb 下发 dg 配置；只是把风险写进日志
                    log.warn("代理预检未通过：设备 {} 向 {}:{} 发 SOCKS5 问候没有收到应答。按配置（callfans.lite.proxy.preflight=warn）仍会下发；"
                            + "dg 的代理是强制全局的，代理不可达时设备会整机断网，可用 `adb -s {}:5555 shell dg config -r proxy` 撤销", deviceIp, host, port, deviceIp);
                    return;
                }
                log.warn("代理预检失败：设备 {} 向 {}:{} 发 SOCKS5 问候没有收到应答，未下发（设备保持原网络）", deviceIp, host, port);
                throw new BusinessException("代理服务器 " + host + ":" + port + " 对设备没有任何应答（常见原因：需要把设备出口 IP 加入代理商白名单、套餐过期或端口不是 SOCKS5），"
                        + "为避免设备断网，未下发。代理可用后会自动补发。");
            }
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException("代理预检异常：" + e.getMessage());
        }
    }

    /**
     * 通过ADB命令配置代理(百度盒子)
     *
     * @param deviceIp 手机设备IP地址
     * @param protocol 协议类型
     * @param host     服务器地址
     * @param port     端口号
     * @param user     认证用户名
     * @param pass     认证密码
     */
    private void configureProxyWithAdb(String deviceIp, String protocol, String host, Integer port, String user, String pass) {
        try {

            // ADB 连接（含端口探测 + 超时 + 重试）
            connectAdbWithRetry(deviceIp);

            // 写给 dg 的协议名必须是它认识的（socks4/socks5/http/https…）。曾经 VMess 路径传进来的是多语言 key「protocol.socks5」，
            // 设备直接报 unknown proxy protocol，代理就没开起来。这里统一规整：去掉 "protocol." 前缀、转小写，认不出的按 socks5。
            protocol = normalizeDgProtocol(protocol);

            // 预检：dg 的代理是强制全局的（代理不通设备就整机断网），所以写入前先在设备上用 nc 探测代理会不会回应 SOCKS5 问候
            preflightSocks5(deviceIp, protocol, host, port);

            // 构建adb命令
            List<String> cmdParts = new ArrayList<>();
            cmdParts.add("adb");
            cmdParts.add("-s");
            cmdParts.add(deviceIp + ":5555");
            cmdParts.add("shell");
            StringBuilder commandBuilder = new StringBuilder();
            commandBuilder.append("dg config -r proxy -a proxy.enabled=true")
                    .append(" -a proxy.protocol=").append(protocol.toLowerCase())
                    .append(" -a proxy.host=").append(host)
                    .append(" -a proxy.port=").append(port);
            if (StrUtil.isNotBlank(user)) {
                // dg dump 里的鉴权字段叫 auth，历史实现只写了 user。dg 对不认识的参数静默忽略，
                // 因此两个键都下发一次，由下发后的 dump 校验确认哪个真正生效。
                commandBuilder.append(" -a proxy.auth=").append(user);
                commandBuilder.append(" -a proxy.user=").append(user);
            }
            if (StrUtil.isNotBlank(pass)) {
                commandBuilder.append(" -a proxy.pass=").append(pass);
            }
            cmdParts.add(commandBuilder.toString());


            log.info("执行ADB命令: {}", String.valueOf(cmdParts).replaceAll("(proxy\\.pass=)\\S+?(?=[,\\]\\s]|$)", "$1***"));

            Process process = new ProcessBuilder(cmdParts).redirectErrorStream(false).start();
            Process running = process;
            // stdout / stderr 必须并行消费，否则任一管道写满会把进程挂死
            CompletableFuture<String> stdoutFuture = CompletableFuture.supplyAsync(
                    () -> readStream(running.getInputStream()));
            CompletableFuture<String> stderrFuture = CompletableFuture.supplyAsync(
                    () -> readStream(running.getErrorStream()));

            if (!process.waitFor(30, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new BusinessException("ADB dg config 命令超时(30s)");
            }

            int exitCode = process.exitValue();
            String stdout = stdoutFuture.get(2, TimeUnit.SECONDS);
            String stderr = stderrFuture.get(2, TimeUnit.SECONDS);

            // dg 的关键反馈全在 stdout：成功时是 "Success" + 模块变更信息，
            // 什么都没做时是 "Success" + "no module updated"。历史实现只读 stderr，
            // 把这段最关键的输出整个丢掉了，导致"什么都没做"也被判成成功。
            log.info("dg config 输出, deviceIp={}, exit={}, stdout={}, stderr={}",
                    deviceIp, exitCode, abbreviateForLog(stdout), abbreviateForLog(stderr));

            if (exitCode != 0) {
                String message = messageSource.getMessage("proxy.config.command.failed",
                        new Object[]{"退出码：" + exitCode + "，stderr：" + abbreviateForLog(stderr)},
                        "通过ADB命令配置代理失败，退出码：" + exitCode + "，错误信息：" + abbreviateForLog(stderr),
                        LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }

            // 明确的无动作信号：dg 自己说了没更新任何模块
            if (stdout != null && stdout.contains("no module updated")) {
                throw new BusinessException("dg 未更新任何模块（no module updated），代理配置没有被写入，"
                        + "请检查 dg 参数名与模块名");
            }
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("通过ADB命令配置代理时发生异常", e);
            String message = messageSource.getMessage("proxy.command.exception",
                    new Object[]{e.getMessage()},
                    "通过ADB命令配置代理时发生异常：" + e.getMessage(), LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
    }

    /**
     * 读取进程输出流。
     *
     * @param inputStream 输入流
     * @return 文本内容
     */
    private String readStream(InputStream inputStream) {
        try {
            return new String(inputStream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * 日志截断：把多行输出压成一行并限制长度，避免日志被 dg 的大段输出撑爆。
     *
     * @param text 原始输出
     * @return 单行摘要
     */
    private String abbreviateForLog(String text) {
        if (text == null) {
            return "";
        }
        String single = text.replaceAll("\\R", " ").trim();
        return single.length() <= 300 ? single : single.substring(0, 300) + "...";
    }

    /**
     * 判断是否为 ADB 设备（百度盒子 / ARM_3588 / ARM_3399）
     * <p>
     * 这三种芯片均为 Android 设备，暴露 5555 端口，支持通过 ADB 下发 dg config 代理命令。
     *
     * @param chipCode arm芯片类型
     * @return true表示支持ADB代理下发
     */
    private boolean isAdbDevice(String chipCode) {
        if (StrUtil.isBlank(chipCode)) {
            return false;
        }
        return ArmChipEnum.AIBOX_L02.name().equals(chipCode)
                || ArmChipEnum.ARM_3588.name().equals(chipCode)
                || ArmChipEnum.ARM_3399.name().equals(chipCode);
    }

    /**
     * 判断是否是云端未来设备
     *
     * @param chipCode 芯片类型
     * @return 结果
     */
    private boolean isCloudFuture(String chipCode) {
        // 判断芯片类型，是否为百度盒子
        return ArmChipEnum.C_ARM_392000.toString().equals(chipCode);
    }

    /**
     * 判断是否是云机（云 IaaS 平台上的云手机）。
     * <p>
     * 云机跑在云平台容器里，代理启停走云 IaaS 开放平台（{@code phone/proxy/start}、
     * {@code phone/proxy/stop}），与实体盒子的 ADB 下发是两套路。
     *
     * @param chipCode 芯片类型
     * @return 是云机返回 true
     */
    private boolean isCloudPhone(String chipCode) {
        if (StrUtil.isBlank(chipCode)) {
            return false;
        }
        return ArmChipEnum.CLOUD_PHONE.name().equals(chipCode);
    }

    /**
     * 停用代理服务
     *
     * @param dto 网络id
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void disableProxy(MobileNetworkProxyDTO dto) {

        if (Boolean.TRUE.equals(dto.getOperationStatus())) {
            String message = messageSource.getMessage("proxy.enabled",
                    null, "请选择要关闭的代理", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        MobileNetwork mobileNetwork = mobileNetworkRepository.getService().getById(dto.getNetworkId());
        if (ObjectUtil.isEmpty(mobileNetwork)) {
            String message = messageSource.getMessage("network.config.not.exists",
                    null, "该网络配置不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        List<MobileNetworkAssociation> mobileNetworkAssociations = mobileNetworkAssRepository.getService()
                .list(new LambdaQueryWrapper<MobileNetworkAssociation>()
                        .eq(MobileNetworkAssociation::getNetworkId, mobileNetwork.getId()));

        int successCount = 0;
        List<String> skippedOffline = new ArrayList<>();
        List<String> failedDisable = new ArrayList<>();
        String networkIdStr = String.valueOf(mobileNetwork.getId());

        // 停用后回读校验要用：确认设备已不再指向这组代理
        ProxySplitLinkVO staleProxy = resolveStaleProxy(mobileNetwork);
        String staleProxyHost = staleProxy == null ? null : staleProxy.getProxyLinkIp();
        Integer staleProxyPort = staleProxy == null || StrUtil.isBlank(staleProxy.getProxyLinkPort())
                ? null : Integer.valueOf(staleProxy.getProxyLinkPort());

        if (ObjectUtil.isNotEmpty(mobileNetworkAssociations)) {
            for (MobileNetworkAssociation mobileNetworkAssociation : mobileNetworkAssociations) {
                String phoneId = mobileNetworkAssociation.getPhoneId();
                String deviceIp = mobileNetworkAssociation.getPhoneIp();
                String chipCode = mobileNetworkAssRepository.getChipCodeByDeviceId(phoneId);
                // 停用代理时清除 pending 下发待办（防开机后补发幽灵）
                deletePendingProxy(phoneId, networkIdStr);

                // 云机走云平台接口，不依赖设备 IP（平台内网 IP 会随容器重建变化）
                boolean cloudPhone = isCloudPhone(chipCode);
                // IP 校验：空或格式不正确 → 收集失败（云机除外）
                if (!cloudPhone && (StrUtil.isBlank(deviceIp) || !IpUtil.isValidIp(deviceIp))) {
                    failedDisable.add(phoneId);
                    continue;
                }

                // 查设备主表
                MobileDevice device = resolveProxyDevice(phoneId, deviceIp, cloudPhone);
                if (ObjectUtil.isEmpty(device)) {
                    // 设备不存在 → 无法停用，收集失败
                    failedDisable.add(phoneId);
                    continue;
                }

                if (DeviceStateEnum.OFFLINE.toString().equals(device.getDeviceStatus())) {
                    // 设备离线 → 写 pending disable（待开机后补停）
                    if (StrUtil.isNotBlank(chipCode)) {
                        writePendingDisableProxy(phoneId, networkIdStr, deviceIp, chipCode);
                    }
                    skippedOffline.add(phoneId);
                    log.info("设备 {} 离线，已写入代理停用待办", phoneId);
                    continue;
                }

                // 设备在线 → 停用代理
                if (StrUtil.isBlank(chipCode)) {
                    // chipCode 为空，无法确定停用方式
                    failedDisable.add(phoneId);
                    continue;
                }

                try {
                    if (isAdbDevice(chipCode)) {
                        disableAiboxProxyWithVerify(deviceIp, staleProxyHost, staleProxyPort);
                    } else if (isCloudFuture(chipCode)) {
                        stopCloudPhoneProxy(device);
                    } else if (cloudPhone) {
                        stopProxyWithCloudPhone(phoneId);
                    } else {
                        log.info("设备 {} 芯片类型 {} 不支持代理停用", phoneId, chipCode);
                        failedDisable.add(phoneId);
                        continue;
                    }
                    // 停用成功 → 清 pending 下发待办 + pending 停用待办（防补发/补停幽灵）
                    deletePendingProxy(phoneId, networkIdStr);
                    deletePendingDisableProxy(phoneId, networkIdStr);
                    successCount++;
                } catch (Exception e) {
                    log.error("设备 {} 停用代理失败，写入待办等待重试: {}", phoneId, e.getMessage());
                    writePendingDisableProxy(phoneId, networkIdStr, deviceIp, chipCode);
                    failedDisable.add(phoneId);
                }
            }
        }

        // 网络层面关闭代理状态（无论部分设备是否停用成功，用户意图已关闭）
        mobileNetwork.setOperationStatus(Boolean.FALSE.toString());
        mobileNetworkRepository.updateById(mobileNetwork);

        log.info("停用代理完成: 成功 {} 台, 离线待补停 {} 台, 失败 {} 台, networkId={}",
                successCount, skippedOffline.size(), failedDisable.size(), networkIdStr);
    }

    private List<MobileNetworkAssociation> removeProtocol(MobileNetwork mobileNetwork) {
        List<MobileNetworkAssociation> mobileNetworkAssociations = mobileNetworkAssRepository.getService().list(
                new LambdaQueryWrapper<MobileNetworkAssociation>()
                        .eq(MobileNetworkAssociation::getNetworkId, mobileNetwork.getId())
        );

        // 只要是VMess，无论有没有关联，都执行清理（关键修复）
        if (ObjectUtil.isEmpty(mobileNetworkAssociations)) {
            if (ProtocolTypeEnum.VMESS.equals(mobileNetwork.getAgreement())) {

                String inboundTag = mobileNetwork.getInboundTag();
                String outboundTag = mobileNetwork.getOutboundTag();

                // Lite：保存/导入路径（splitLink）只记下了协议服务返回的 socks5 入口地址和端口，没有存 tag，
                // 以前这里因为 tag 为空直接跳过，本机的 Xray 进程就一直留着。tag 为空时改用「port-<入口端口>」让协议服务按端口停；
                // 若还有别的 VMess 网络配置在用同一个入口（同端口），就不停。
                if (StrUtil.isBlank(inboundTag) && StrUtil.isBlank(outboundTag) && StrUtil.isNotBlank(mobileNetwork.getProxyLinkPort())
                        && mobileNetwork.getProxyLinkPort().matches("\\d{2,5}")) {
                    int sharing = mobileNetworkRepository.list(new LambdaQueryWrapper<MobileNetwork>()
                            .eq(MobileNetwork::getProxyLinkIp, mobileNetwork.getProxyLinkIp())
                            .eq(MobileNetwork::getProxyLinkPort, mobileNetwork.getProxyLinkPort())
                            .eq(MobileNetwork::getAgreement, ProtocolTypeEnum.VMESS)
                            .ne(MobileNetwork::getId, mobileNetwork.getId())).size();
                    if (sharing == 0) {
                        inboundTag = "port-" + mobileNetwork.getProxyLinkPort();
                        outboundTag = inboundTag;
                    }
                }

                // 必须有tag才执行删除
                if (StrUtil.isNotBlank(inboundTag) && StrUtil.isNotBlank(outboundTag)) {

                    ProtocolDelDTO protocolDelDTO = new ProtocolDelDTO();
                    protocolDelDTO.setOutboundTag(outboundTag);
                    protocolDelDTO.setInboundTag(inboundTag);

                    try {
                        VmessDelResponse<T> remove = protocolClient.remove(address, portValue, protocolDelDTO);

                        if ("success".equals(remove.getState())) {
                            log.info("VMess 出入站删除成功：{}", outboundTag);
                        } else {
                            log.warn("VMess 删除接口返回失败：{}", remove.getMessage());
                        }

                    } catch (Exception e) {
                        log.error("VMess 删除接口调用异常（已强制清空本地数据）", e);
                    }
                }
                mobileNetwork.setInboundTag("");
                mobileNetwork.setOutboundTag("");
                mobileNetwork.setProxyAddr("");
                mobileNetworkRepository.updateById(mobileNetwork);

            }
        }

        return mobileNetworkAssociations;
    }

    /**
     * 通过HTTP接口停用代理(云端未来设备)
     *
     * @param deviceIp 手机设备IP地址
     */
    private void disableProxyWithHttp(String deviceIp) throws IOException, InterruptedException {
        String url = "http://" + deviceIp + ":18081/app/proxy";
        log.info("调用代理停用接口: {}", url);

        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(30))
                .GET()
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

        if (response.statusCode() != 200) {
            log.warn("代理停用失败，HTTP状态码: {}", response.statusCode());
            String message = messageSource.getMessage("proxy.disable.failed",
                    new Object[]{"HTTP状态码：" + response.statusCode()},
                    "代理停用失败，HTTP状态码：" + response.statusCode(), LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        String responseBody = response.body();
        JsonObject jsonObject = JsonParser.parseString(responseBody).getAsJsonObject();
        int statusCode = jsonObject.get("status_code").getAsInt();
        if (statusCode == 0) {
            log.info("代理服务已成功停用");
        } else {
            log.warn("代理停用失败，响应内容: {}", responseBody);
            String message = messageSource.getMessage("proxy.disable.failed",
                    new Object[]{"响应内容：" + responseBody},
                    "代理停用失败，响应内容：" + responseBody, LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
    }

    /**
     * 通过ADB命令停用代理(百度盒子)
     *
     * @param deviceIp 手机设备IP地址
     */
    private void disableProxyWithAdb(String deviceIp) {
        try {

            // ADB 连接（含端口探测 + 超时 + 重试）
            connectAdbWithRetry(deviceIp);

            // 构建adb命令
            String[] command = {
                    "adb",
                    "-s",
                    deviceIp + ":5555",
                    "shell",
                    // Lite：原来是把代理指向占位地址 10.0.0.1:34567（现网盒子内网里有网关接这个地址）。Lite 的网络里没有它，
                    // 设备的 dg 仍是 RUNNING 且所有 TCP 都被送去一个不存在的地址 → 设备整机断网（域名都解析不了）。
                    // 改成直接移除 proxy 模块配置，设备回到「无代理」状态（dg 显示 NOT_RUNNING）。
                    "dg config -r proxy"
            };

            log.info("执行ADB命令: {}", String.join(" ", command));

            Process process = Runtime.getRuntime().exec(command);

            int exitCode = process.waitFor(30, TimeUnit.SECONDS) ? process.exitValue() : -1;
            if (exitCode == -1) {
                process.destroyForcibly();
                throw new BusinessException("ADB 停用代理命令超时(30s)");
            }

            if (exitCode == 0) {
                log.info("通过ADB命令停用代理成功");
            } else {
                log.warn("通过ADB命令停用代理失败，退出码: {}", exitCode);
                String message = messageSource.getMessage("proxy.disable.command.failed",
                        new Object[]{"退出码：" + exitCode},
                        "通过ADB命令停用代理失败，退出码：" + exitCode, LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }
        } catch (Exception e) {
            log.error("通过ADB命令停用代理时发生异常", e);
            String message = messageSource.getMessage("proxy.disable.command.exception",
                    new Object[]{e.getMessage()},
                    "通过ADB命令停用代理时发生异常：" + e.getMessage(), LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
    }

    /**
     * 添加备注
     *
     * @param dto 添加备注参数
     */
    @Override
    public void addRemark(MobileNetworkRemarkDTO dto) {
        MobileNetwork mobileNetwork = mobileNetworkRepository.getById(dto.getNetworkId());
        if (ObjectUtil.isEmpty(mobileNetwork)) {
            String message = messageSource.getMessage("network.not.exists",
                    null, "该网络不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        if (ObjectUtil.isEmpty(dto.getRemark())) {
            mobileNetwork.setRemark("");
        } else {
            mobileNetwork.setRemark(dto.getRemark());
        }
        mobileNetworkRepository.updateById(mobileNetwork);
    }

    /**
     * 查询代理服务绑定的设备数量
     *
     * @param id 代理服务ID
     * @return 结果
     */
    @Override
    public Long selectProxyBindDeviceNum(String id) {
        return mobileNetworkAssRepository.getService().count(new LambdaQueryWrapper<MobileNetworkAssociation>().eq(MobileNetworkAssociation::getNetworkId, id));
    }

    /**
     * 查询代理服务数量和被使用的代理服务数量
     *
     * @return 结果
     */
    @Override
    public ProxyNumVO selectProxyNum() {
        ProxyNumVO proxyNumVO = new ProxyNumVO();
        List<MobileNetwork> mobileNetworks = mobileNetworkRepository.getService().list();
        if (ObjectUtil.isEmpty(mobileNetworks)) {
            proxyNumVO.setProxyTotalNum(String.valueOf(0));
            proxyNumVO.setProxyUsedNum(String.valueOf(0));
            return proxyNumVO;
        }
        proxyNumVO.setProxyTotalNum(String.valueOf(mobileNetworks.size()));
        // 过滤是绑定状态切是启用的代理
        long usedCount = mobileNetworks.stream()
                .filter(network -> BINDING.equals(network.getNetworkStatus()))
                .filter(network -> "true".equals(network.getOperationStatus()))
                .count();
        proxyNumVO.setProxyUsedNum(String.valueOf(usedCount));

        //待使用的代理数
        proxyNumVO.setProxyWaitNum(String.valueOf(mobileNetworks.size() - usedCount));

        // 风控代理：账号绑定的代理，如果账号是已禁用状态则代理就是风控的
        // 1. 获取所有绑定关系
        List<MobileNetworkAssociation> associations = mobileNetworkAssRepository.getService().list();
        if (ObjectUtil.isNotEmpty(associations)) {
            // 2. 提取所有绑定的 networkId
            List<Long> networkIds = associations.stream()
                    .map(MobileNetworkAssociation::getNetworkId)
                    .filter(Objects::nonNull)
                    .distinct()
                    .toList();

            // 3. 根据 phoneId 查询对应的账号信息
            List<String> phoneIds = associations.stream()
                    .map(MobileNetworkAssociation::getPhoneId)
                    .filter(Objects::nonNull)
                    .distinct()
                    .toList();

            if (ObjectUtil.isNotEmpty(phoneIds)) {
                // 4. 查询这些账号，检查是否被禁用
                List<Account> disabledAccounts = accountRepository.getService().list(
                        new LambdaQueryWrapper<Account>()
                                .in(Account::getDeviceId, phoneIds)
                                .eq(Account::getRiskLevel, RiskLevel.DISABLE)
                );

                // 5. 获取被禁用账号绑定的 networkId
                Set<Long> riskNetworkIds = new HashSet<>();
                if (ObjectUtil.isNotEmpty(disabledAccounts)) {
                    Set<String> disabledPhoneIds = disabledAccounts.stream()
                            .map(Account::getDeviceId)
                            .filter(Objects::nonNull)
                            .collect(Collectors.toSet());

                    riskNetworkIds = associations.stream()
                            .filter(assoc -> disabledPhoneIds.contains(assoc.getPhoneId()))
                            .map(MobileNetworkAssociation::getNetworkId)
                            .filter(Objects::nonNull)
                            .collect(Collectors.toSet());
                }

                // 6. 统计风控代理数量
                Set<Long> finalRiskNetworkIds = riskNetworkIds;
                long riskCount = mobileNetworks.stream()
                        .filter(network -> finalRiskNetworkIds.contains(network.getId()))
                        .count();

                proxyNumVO.setProxyRiskNum(String.valueOf(riskCount));
            } else {
                proxyNumVO.setProxyRiskNum(String.valueOf(0));
            }
        } else {
            proxyNumVO.setProxyRiskNum(String.valueOf(0));
        }

        return proxyNumVO;
    }

    /**
     * 查询代理服务绑定的账号
     *
     * @return 结果
     */
    @Override
    public BindIdsByProxyVO selectProxyBindAccount(ProxyBindDTO dto) {
        BindIdsByProxyVO bindIdsByProxyVO = new BindIdsByProxyVO();
        List<MobileNetworkAssociation> mobileNetworkAssociations = mobileNetworkAssRepository.list(new LambdaQueryWrapper<MobileNetworkAssociation>().in(MobileNetworkAssociation::getNetworkId, dto.getProxyIds()));
        if (ObjectUtil.isNotEmpty(mobileNetworkAssociations)) {
            // 去除重复的账号 id
            List<String> deviceIds = mobileNetworkAssociations.stream()
                    .map(MobileNetworkAssociation::getPhoneId)
                    .filter(Objects::nonNull)
                    .distinct()
                    .toList();
            // 查询绑定的账号
            List<Account> accounts = accountRepository.getService().list(new LambdaQueryWrapper<Account>().in(Account::getDeviceId, deviceIds));
            if (Objects.nonNull(accounts)) {
                List<String> accountIds = accounts.stream()
                        .map(Account::getId)
                        .map(String::valueOf)
                        .toList();
                bindIdsByProxyVO.setAccountIds(accountIds);
            }

            bindIdsByProxyVO.setDeviceIds(deviceIds);
            return bindIdsByProxyVO;
        }
        return bindIdsByProxyVO;
    }

    /**
     * 查询设备绑定的账号
     *
     * @param dto 设备ID
     * @return 结果
     */
    @Override
    public BindIdsByDeviceVO selectDeviceBindAccount(DeviceBindDTO dto) {

        BindIdsByDeviceVO bindIdsByDeviceVO = new BindIdsByDeviceVO();
        List<Account> accounts = accountRepository.getService().list(new LambdaQueryWrapper<Account>().in(Account::getDeviceId, dto.getDeviceIds()));
        if (Objects.nonNull(accounts)) {
            List<Long> accountIds = accounts.stream().map(Account::getId).toList();
            bindIdsByDeviceVO.setAccountIds(accountIds.stream().map(String::valueOf).toList());
        }
        // 查询绑定的代理
        List<MobileNetworkAssociation> mobileNetworkAssociations = mobileNetworkAssRepository.getService().list(new LambdaQueryWrapper<MobileNetworkAssociation>().in(MobileNetworkAssociation::getPhoneId, dto.getDeviceIds()));
        if (Objects.nonNull(mobileNetworkAssociations)) {
            List<Long> proxyIds = mobileNetworkAssociations.stream().map(MobileNetworkAssociation::getNetworkId).toList();
            bindIdsByDeviceVO.setProxyIds(proxyIds.stream().map(String::valueOf).toList());
        }
        return bindIdsByDeviceVO;
    }

    /**
     * 拆分代理服务链接
     *
     * @param networkLinkDTO 代理服务链接
     * @return 结果
     */
    @Override
    public ProxySplitLinkVO splitLink(NetworkLinkDTO networkLinkDTO) {
        String networkLink = networkLinkDTO.getNetworkLink();

        // 校验参数：链接为空时允许用已拆好的 host/port/user/pass 兜底（Lite 表单支持分字段录入）
        boolean hasSplit = StrUtil.isNotBlank(networkLinkDTO.getProxyLinkIp())
                && StrUtil.isNotBlank(networkLinkDTO.getProxyLinkPort());
        if (StrUtil.isBlank(networkLink) && !hasSplit) {
            String message = messageSource.getMessage("network.link.empty",
                    null, "网络链接不能为空", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        ProxySplitLinkVO result = new ProxySplitLinkVO();

        // 判断是否是 vmess 协议
        if (StrUtil.isNotBlank(networkLink) && networkLink.startsWith("vmess://")) {
            try {
                // 解析 vmess 协议
                VmessResponse<T> parse = protocolClient.parse(address, portValue, networkLink);
                if (ObjectUtil.isEmpty(parse) || ObjectUtil.isEmpty(parse.getSettings()) || CollUtil.isEmpty(parse.getSettings().getVnext())) {
                    log.warn("vmess 协议链接解析失败，跳过：{}", networkLink);
                    return null;
                }

                ProtocolAddDTO protocolAddDTO = new ProtocolAddDTO();
                protocolAddDTO.setOutboundAddr(networkLink);
                VmessAddResponse<T> addResponse = protocolClient.add(address, portValue, protocolAddDTO);

                if (ObjectUtil.isNotEmpty(addResponse) && StrUtil.isNotBlank(addResponse.getInboundAddr()) && addResponse.getInboundPort() != null) {
                    result.setProxyLinkIp(addResponse.getInboundAddr());
                    result.setProxyLinkPort(String.valueOf(addResponse.getInboundPort()));
                    return result;
                } else {
                    log.warn("vmess 协议添加失败或无有效地址端口，跳过：{}", networkLink);
                    return null;
                }
            } catch (Exception e) {
                log.error("处理 vmess 协议时发生异常，跳过：{}", networkLink, e);
                return null;
            }
        } else {
            // 解析网络链接，兼容三种格式：
            // 格式 0: protocol://host:port:user:pass
            //         (如：socks5://static-gaoji.ip3366.net:28640:v2cB4NpJBT_3:z68TsHL9
            //          或 socks5://30.201.22.105:10152:332dfsfsas:322134123)
            // 格式 1: host:port:user:pass (如：static-gaoji.ip3366.net:28640:v2cB4NpJBT_3:z68TsHL9)
            // 格式 2: ip:port (如：172.25.0.71:10801)
            //
            // 格式 0 与 格式 1 的差异只在最前面的协议前缀；剥离前缀后两者解析路径统一。
            // host 同时支持 IPv4 与域名（见 IpUtil#isValidHost），故不再做 IP 强校验。
            String stripped = networkLink == null ? "" : networkLink;
            int schemeIdx = stripped.indexOf("://");
            if (schemeIdx >= 0) {
                stripped = stripped.substring(schemeIdx + 3);
            }
            // 兜底处理尾部多余的斜杠（双写前缀场景："socks5:///host:port"）
            while (stripped.startsWith("/")) {
                stripped = stripped.substring(1);
            }
            String[] split = stripped.isEmpty() ? new String[0] : stripped.split(":", -1);
            if (split.length == 4) {
                // 格式1 / 格式0: host:port:user:pass
                result.setProxyLinkIp(split[0]);
                result.setProxyLinkPort(split[1]);
                result.setUsername(split[2]);
                result.setPassword(split[3]);
            } else if (split.length == 2) {
                // 格式2: host:port
                result.setProxyLinkIp(split[0]);
                result.setProxyLinkPort(split[1]);
            } else if (split.length == 0 && hasSplit) {
                // 链接为空：直接用 DTO 已拆好的字段
                result.setProxyLinkIp(networkLinkDTO.getProxyLinkIp());
                result.setProxyLinkPort(networkLinkDTO.getProxyLinkPort());
            }
            // DTO 显式传值（落库四元组）优先覆盖；链接解析出的凭据在 DTO 为空时保留
            if (StrUtil.isNotBlank(networkLinkDTO.getProxyLinkIp())) {
                result.setProxyLinkIp(networkLinkDTO.getProxyLinkIp());
            }
            if (StrUtil.isNotBlank(networkLinkDTO.getProxyLinkPort())) {
                result.setProxyLinkPort(networkLinkDTO.getProxyLinkPort());
            }
            if (StrUtil.isNotBlank(networkLinkDTO.getUsername())) {
                result.setUsername(networkLinkDTO.getUsername());
            }
            if (StrUtil.isNotBlank(networkLinkDTO.getPassword())) {
                result.setPassword(networkLinkDTO.getPassword());
            }
        }
        return result;
    }

    /**
     * 检查"完整协议"是否已存在。用于新增 / 更新 / 导入场景的协议级去重，
     * 比对维度：协议类型 + 代理 host + 端口 + 用户名 + 密码，全部相等才算重复。
     * <p>
     * 为什么按"完整协议"去重：原实现仅按 {@code MobileNetwork.ip} 比对，会把
     * "同 host 不同端口/不同账号"的代理误判为同一条；同时无法区分 socks5/http 等不同协议。
     * "完整协议" = {@code <协议>://<host>:<port>[:<user>:<pass>]} 的语义等价序列化。
     *
     * @param parsed    splitLink 解析结果（proxyLinkIp / Port / Username / Password）
     * @param agreement 协议名（如 "SOCKS5" / "HTTP"）；允许 null
     * @param excludeId 更新场景下排除自身 id；新增传 null
     * @return true 表示已存在完整协议相同的代理
     */
    private boolean isProtocolDuplicated(ProxySplitLinkVO parsed, String agreement, Long excludeId) {
        if (parsed == null
                || StrUtil.isBlank(parsed.getProxyLinkIp())
                || StrUtil.isBlank(parsed.getProxyLinkPort())) {
            // 解析不出 host/port 的情况跳过协议级去重，由上游按"无法下发"语义处理
            return false;
        }
        // null/empty 视为等价"无认证"——保持简单 .eq() 路径，DB 老数据 NULL 与新数据 ""
        // 的边界差异暂不参与 dedup（极少量遗留，后续若需要可走数据补齐脚本）。
        String user = parsed.getUsername() == null ? "" : parsed.getUsername();
        String pass = parsed.getPassword() == null ? "" : parsed.getPassword();
        String agr = agreement == null ? null : agreement.toUpperCase();

        LambdaQueryWrapper<MobileNetwork> q = new LambdaQueryWrapper<>();
        q.eq(StrUtil.isNotBlank(agr), MobileNetwork::getAgreement, agr)
                .eq(MobileNetwork::getProxyLinkIp, parsed.getProxyLinkIp())
                .eq(MobileNetwork::getProxyLinkPort, parsed.getProxyLinkPort())
                .eq(MobileNetwork::getUsername, user)
                .eq(MobileNetwork::getPassword, pass);
        if (excludeId != null) {
            q.ne(MobileNetwork::getId, excludeId);
        }
        return mobileNetworkRepository.getService().count(q) > 0;
    }

    /**
     * 构造"完整协议"键（用于批量导入场景做批内去重）。
     */
    private String buildProtocolKey(ProxySplitLinkVO parsed, String agreement) {
        StringBuilder sb = new StringBuilder();
        sb.append(agreement == null ? "" : agreement.toUpperCase()).append('|');
        sb.append(parsed == null || parsed.getProxyLinkIp() == null ? "" : parsed.getProxyLinkIp()).append('|');
        sb.append(parsed == null || parsed.getProxyLinkPort() == null ? "" : parsed.getProxyLinkPort()).append('|');
        sb.append(parsed == null || parsed.getUsername() == null ? "" : parsed.getUsername()).append('|');
        sb.append(parsed == null || parsed.getPassword() == null ? "" : parsed.getPassword());
        return sb.toString();
    }


    /**
     * 查询代理服务绑定的代理服务
     *
     * @param dto 代理服务ID
     * @return 结果
     */
    @Override
    public ProxyBindByDeviceVO selectProxyBindProxyByDevice(ProxyBindByDeviceDTO dto) {
        ProxyBindByDeviceVO proxyBindByDeviceVO = new ProxyBindByDeviceVO();
        if (Objects.isNull(dto) || StrUtil.isBlank(dto.getDeviceId())) {
            return proxyBindByDeviceVO;
        }
        // 一台设备至多绑定一条代理；脏数据存在多条时取一条，避免 getOne 抛 TooManyResultsException
        MobileNetworkAssociation networkAssociation = mobileNetworkAssRepository.getOne(
                new LambdaQueryWrapper<MobileNetworkAssociation>()
                        .eq(MobileNetworkAssociation::getPhoneId, dto.getDeviceId())
                        .last("limit 1"));
        // 设备未绑定代理是正常业务状态，返回两个字段都为空的 VO，而不是抛异常
        if (Objects.isNull(networkAssociation) || Objects.isNull(networkAssociation.getNetworkId())) {
            return proxyBindByDeviceVO;
        }
        proxyBindByDeviceVO.setAssId(String.valueOf(networkAssociation.getId()));
        MobileNetwork mobileNetwork = mobileNetworkRepository.getOne(
                new LambdaQueryWrapper<MobileNetwork>()
                        .eq(MobileNetwork::getId, networkAssociation.getNetworkId())
                        .last("limit 1"));
        // 关联行指向的代理已被删除：保留 assId，proxyId 留空
        if (Objects.nonNull(mobileNetwork)) {
            proxyBindByDeviceVO.setProxyId(String.valueOf(mobileNetwork.getId()));
        }
        return proxyBindByDeviceVO;
    }

    /**
     * 查询代理服务绑定的设备
     *
     * @return 结果
     */
    @Override
    public ProxyBindDeviceVO selectProxyBindDeviceList() {
        List<MobileNetwork> mobileNetworks = mobileNetworkRepository.list(new LambdaQueryWrapper<MobileNetwork>().eq(MobileNetwork::getOperationStatus, "true"));
        List<Long> ids = new ArrayList<>();
        if (ObjectUtil.isNotEmpty(mobileNetworks)) {
            ids = mobileNetworks.stream().map(MobileNetwork::getId).toList();
        }
        List<MobileNetworkAssociation> mobileNetworkAssociations = mobileNetworkAssRepository.getService().list(new LambdaQueryWrapper<MobileNetworkAssociation>().in(MobileNetworkAssociation::getNetworkId, ids));
        ProxyBindDeviceVO proxyBindDeviceVO = new ProxyBindDeviceVO();
        if (ObjectUtil.isNotEmpty(mobileNetworkAssociations)) {
            List<String> deviceIds = mobileNetworkAssociations.stream().map(MobileNetworkAssociation::getPhoneId).toList();
            proxyBindDeviceVO.setDeviceIds(deviceIds);
        }
        return proxyBindDeviceVO;
    }

    /**
     * 查询代理服务绑定的账号的异常数量
     *
     * @return 结果
     */
    @Override
    public String selectProxyBindAccountRiskNum() {
        List<MobileNetwork> mobileNetworks = mobileNetworkRepository.list(new LambdaQueryWrapper<MobileNetwork>().eq(MobileNetwork::getOperationStatus, Boolean.TRUE.toString()));
        String riskNum = "0";
        if (ObjectUtil.isNotEmpty(mobileNetworks)) {
            List<Long> mobileIds = mobileNetworks.stream().map(MobileNetwork::getId).toList();
            List<MobileNetworkAssociation> mobileNetworkAssociations = mobileNetworkAssRepository.list(new LambdaQueryWrapper<MobileNetworkAssociation>().in(MobileNetworkAssociation::getNetworkId, mobileIds));
            if (ObjectUtil.isNotEmpty(mobileNetworkAssociations)) {
                List<String> ids = mobileNetworkAssociations.stream().map(MobileNetworkAssociation::getPhoneId).toList();
                List<Account> accounts = accountRepository.list(new LambdaQueryWrapper<Account>().in(Account::getDeviceId, ids));
                if (ObjectUtil.isNotEmpty(accounts)) {
                    List<Account> accountList = accounts.stream().filter(account -> RiskLevel.DISABLE.toString().equals(account.getRiskLevel())).toList();
                    riskNum = String.valueOf(accountList.size());
                }
            }
        }
        return riskNum;
    }

    /**
     * 删除代理服务绑定的数据
     *
     * @param deviceId 删除参数
     */
    @Override
    public void deleteBindData(String deviceId) {
        mobileNetworkAssRepository.deleteBindData(deviceId);
    }

    /**
     * 批量解绑代理服务
     *
     * @param dto 解绑参数
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void batchUnbindProxy(BatchUnbindProxyDTO dto) {
        if (ObjectUtil.isEmpty(dto.getProxyIds())) {
            log.warn("批量解绑代理失败：代理ID列表为空");
            return;
        }

        log.info("开始批量解绑代理，代理IDs: {}", dto.getProxyIds());

        for (String proxyId : dto.getProxyIds()) {
            try {
                // 查询该代理的所有关联记录
                List<MobileNetworkAssociation> associations = mobileNetworkAssRepository.getService()
                        .list(new LambdaQueryWrapper<MobileNetworkAssociation>()
                                .eq(MobileNetworkAssociation::getNetworkId, Long.parseLong(proxyId)));

                if (ObjectUtil.isEmpty(associations)) {
                    log.warn("代理 {} 没有绑定任何设备，跳过", proxyId);
                    continue;
                }

                // 构造解绑参数
                MobileNetworkUnbindDTO unbindDTO = new MobileNetworkUnbindDTO();
                unbindDTO.setId(proxyId);
                unbindDTO.setAssIds(associations.stream()
                        .map(MobileNetworkAssociation::getId)
                        .map(String::valueOf)
                        .toList());

                // 调用单个解绑方法
                unbindNetwork(unbindDTO);

                log.info("代理 {} 解绑完成", proxyId);
            } catch (Exception e) {
                log.error("代理 {} 解绑异常: {}", proxyId, e.getMessage(), e);
            }
        }

        log.info("批量解绑代理完成，共处理 {} 个代理", dto.getProxyIds().size());
    }

    @Override
    public List<MobileNetworkTestVO> testNetwork(MobileNetworkTestDTO dto) {
        if (ObjectUtil.isEmpty(dto.getIds())) {
            return Collections.emptyList();
        }

        List<MobileNetwork> networks = mobileNetworkRepository.getService()
                .list(new LambdaQueryWrapper<MobileNetwork>().in(MobileNetwork::getId, dto.getIds()));

        List<MobileNetworkTestVO> results = new ArrayList<>();

        for (MobileNetwork network : networks) {
            MobileNetworkTestVO.MobileNetworkTestVOBuilder builder = MobileNetworkTestVO.builder()
                    .id(String.valueOf(network.getId()))
                    .ip(network.getIp())
                    .area(network.getArea());

            Boolean available = false;
            try {
                if (StrUtil.isBlank(network.getNetworkLink())) {
                    builder.available(false).message("网络链接为空");
                    available = false;
                } else {
                    NetworkLinkDTO linkDTO = NetworkLinkDTO.builder().networkLink(network.getNetworkLink()).agreement(network.getAgreement().name())
                            .proxyLinkIp(network.getIp()).proxyLinkPort(network.getProxyLinkPort())
                            .username(network.getUsername()).password(network.getPassword()).build();

                    ProxySplitLinkVO proxyInfo = this.splitLink(linkDTO);

                    if (proxyInfo == null) {
                        builder.available(false).message("网络链接格式错误，无法解析");
                        available = false;
                    } else {
                        Boolean exitIp = testProxyConnection(proxyInfo);
                        if (exitIp) {
                            available = true;
                            builder.available(true).message("代理连接可用，出口IP: " + exitIp);
                        } else {
                            available = false;
                            builder.available(false).message("代理连接不可用");
                        }
                    }
                }
            } catch (Exception e) {
                log.error("测试网络 {} 连接异常: {}", network.getId(), e.getMessage(), e);
                builder.available(false)
                        .message("测试异常: " + e.getMessage());
                available = false;
            }

            redisUtil.hset(NETWORK_TEST_CACHE_KEY, String.valueOf(network.getId()), available);

            results.add(builder.build());
        }

        return results;
    }

    @Override
    public Boolean getCachedAvailable(Long networkId) {
        if (networkId == null) {
            return null;
        }
        Object available = redisUtil.hget(NETWORK_TEST_CACHE_KEY, String.valueOf(networkId));
        return available instanceof Boolean ? (Boolean) available : null;
    }

    /**
     * 通过 SOCKS5 代理访问 ipinfo.io/json 测试代理连通性
     * <p>
     * 测试策略（按优先级）：
     * 1. 先直接测试（不经网关）
     * 2. 如果直接测试失败，且路由功能已启用，则添加临时路由经 nextHop 网关重试
     * <p>
     * 返回值含义：
     * - 非 null：代理可用，值为出口 IP
     * - null：代理不可用或解析失败
     */
    @Override
    public boolean testProxyConnection(ProxySplitLinkVO proxyInfo) {
        if (StrUtil.isBlank(proxyInfo.getProxyLinkIp()) || StrUtil.isBlank(proxyInfo.getProxyLinkPort())) {
            return false;
        }

        String proxyHost = proxyInfo.getProxyLinkIp();
        int proxyPort;
        try {
            proxyPort = Integer.parseInt(proxyInfo.getProxyLinkPort());
        } catch (NumberFormatException e) {
            log.warn("代理端口格式错误: {}", proxyInfo.getProxyLinkPort());
            return false;
        }

        // 第一步：直接测试（不经网关）
        log.debug("直接测试代理: host={}, port={}", proxyHost, proxyPort);
        Boolean result = doTestProxy(proxyHost, proxyPort, proxyInfo);
        log.debug("直接测试代理成功: host={}, exitIp={}", proxyHost, result);
        if (result) {
            return result;
        }

        // 第二步：如果路由功能已启用，添加临时路由经网关重试
        if (routeManager.isEnabled()) {
            log.debug("直接测试失败，尝试经网关 {} 重试: host={}", routeManager.getNextHop(), proxyHost);
            List<String> routedIps = routeManager.addRoute(proxyHost);
            try {
                result = doTestProxy(proxyHost, proxyPort, proxyInfo);
                // doTestProxy 恒返回非 null（失败为 false），必须判真值，否则失败也会打印"成功"
                if (Boolean.TRUE.equals(result)) {
                    log.debug("经网关测试代理成功: host={}, exitIp={}", proxyHost, result);
                    return result;
                }
            } catch (Exception e) {
                log.debug("经网关测试代理异常: host={}, error={}", proxyHost, e.getMessage());
            } finally {
                routeManager.removeRoute(routedIps);
            }
        } else {
            log.debug("直接测试失败，路由功能未启用，跳过网关重试");
        }

        log.debug("代理连接测试失败: host={}, port={}", proxyHost, proxyPort);
        return false;
    }

    /**
     * 执行代理测试（不加路由，由调用方决定网络路径）
     */
    private Boolean doTestProxy(String proxyHost, int proxyPort, ProxySplitLinkVO proxyInfo) {
        try {
            Map<String, Object> result;
            if (StrUtil.isNotBlank(proxyInfo.getUsername()) && StrUtil.isNotBlank(proxyInfo.getPassword())) {
                result = proxyClient.testProxyWithAuth(proxyHost, proxyPort,
                        proxyInfo.getUsername(), proxyInfo.getPassword(), PROXY_TEST_URL);
            } else {
                result = proxyClient.testProxy(proxyHost, proxyPort, PROXY_TEST_URL);
            }

            if (ObjectUtil.isEmpty(result) || !result.containsKey("ip")) {
                return false;
            }
            Object ip = result.get("ip");
            return ip != null;
        } catch (Exception e) {
            log.debug("代理请求异常: host={}, port={}, error={}", proxyHost, proxyPort, e.getMessage());
            return false;
        }
    }

    @Override
    public Optional<ProxySplitLinkVO> resolveDeviceProxy(String deviceId) {
        if (StrUtil.isBlank(deviceId)) {
            return Optional.empty();
        }
        try {
            List<MobileNetworkAssociation> associations = mobileNetworkAssRepository.getService().list(
                    new LambdaQueryWrapper<MobileNetworkAssociation>()
                            .eq(MobileNetworkAssociation::getPhoneId, deviceId));
            if (CollUtil.isEmpty(associations)) {
                return Optional.empty();
            }
            // 取第一条绑定的网络ID
            Long networkId = associations.get(0).getNetworkId();
            if (networkId == null) {
                return Optional.empty();
            }
            MobileNetwork network = mobileNetworkRepository.getById(networkId);
            if (network == null) {
                return Optional.empty();
            }
            // 构造 NetworkLinkDTO（与 testNetwork 内部一致），交给 splitLink 解析
            NetworkLinkDTO linkDTO = NetworkLinkDTO.builder()
                    .networkLink(network.getNetworkLink())
                    .agreement(network.getAgreement() != null ? network.getAgreement().name() : null)
                    .proxyLinkIp(network.getIp())
                    .proxyLinkPort(network.getProxyLinkPort())
                    .username(network.getUsername())
                    .password(network.getPassword())
                    .build();
            ProxySplitLinkVO proxyInfo = splitLink(linkDTO);
            return Optional.ofNullable(proxyInfo);
        } catch (Exception e) {
            log.warn("解析设备 {} 的代理信息异常: {}", deviceId, e.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public boolean isAdbConnected(String deviceIp) {
        if (StrUtil.isBlank(deviceIp)) {
            return false;
        }
        try {
            // ConnectCmd 内部执行 `adb -P 5037 connect <deviceIp>`
            ExecResult result = ExecLocal.execCommand(new ConnectCmd(deviceIp));
            if (result == null) {
                return false;
            }
            // ExecLocal 仅根据 stderr 是否非空判定 states，
            // 真实"连不上"通常会写 stderr（states=false）；
            // 但存在 stdout 中含错误信息的情况，因此同时校验输出内容。
            String output = result.getResult();
            if (StrUtil.isBlank(output)) {
                return result.getStates();
            }
            return result.getStates()
                    && (output.contains("connected to") || output.contains("already connected"));
        } catch (Exception e) {
            log.debug("检测设备 {} adb 连通性异常: {}", deviceIp, e.getMessage());
            return false;
        }
    }

    @Override
    public java.util.Map<String, ProxySplitLinkVO> batchResolveDeviceProxy(List<String> deviceIds) {
        java.util.Map<String, ProxySplitLinkVO> result = new java.util.HashMap<>();
        if (CollUtil.isEmpty(deviceIds)) {
            return result;
        }
        // null / blank 去重
        List<String> cleaned = deviceIds.stream()
                .filter(StrUtil::isNotBlank)
                .distinct()
                .toList();
        if (cleaned.isEmpty()) {
            return result;
        }
        try {
            // 1) 1 次 IN 查询取所有 deviceId 的关联关系（取首条）
            List<MobileNetworkAssociation> associations = mobileNetworkAssRepository.getService().list(
                    new LambdaQueryWrapper<MobileNetworkAssociation>()
                            .in(MobileNetworkAssociation::getPhoneId, cleaned));
            if (CollUtil.isEmpty(associations)) {
                return result;
            }
            java.util.Map<String, Long> deviceToNetwork = new java.util.HashMap<>();
            java.util.Set<Long> networkIds = new java.util.HashSet<>();
            for (MobileNetworkAssociation a : associations) {
                if (a.getPhoneId() == null || a.getNetworkId() == null) {
                    continue;
                }
                // 同 deviceId 多条绑定的，取首条 networkId
                deviceToNetwork.putIfAbsent(a.getPhoneId(), a.getNetworkId());
                networkIds.add(a.getNetworkId());
            }
            if (networkIds.isEmpty()) {
                return result;
            }
            // 2) 1 次 IN 查询取所有 networkId 的网络（仅 operationStatus=true 的启用代理网络）
            List<MobileNetwork> networks = mobileNetworkRepository.getService().list(
                    new LambdaQueryWrapper<MobileNetwork>()
                            .in(MobileNetwork::getId, networkIds)
                            .eq(MobileNetwork::getOperationStatus, Boolean.TRUE.toString()));
            java.util.Map<Long, MobileNetwork> networkMap = networks.stream()
                    .collect(Collectors.toMap(MobileNetwork::getId, n -> n, (a, b) -> a));
            // 3) 逐 deviceId 调 splitLink 拆出代理信息
            for (java.util.Map.Entry<String, Long> e : deviceToNetwork.entrySet()) {
                String deviceId = e.getKey();
                MobileNetwork network = networkMap.get(e.getValue());
                if (network == null) {
                    continue;
                }
                NetworkLinkDTO linkDTO = NetworkLinkDTO.builder()
                        .networkLink(network.getNetworkLink())
                        .agreement(network.getAgreement() != null ? network.getAgreement().name() : null)
                        .proxyLinkIp(network.getIp())
                        .proxyLinkPort(network.getProxyLinkPort())
                        .username(network.getUsername())
                        .password(network.getPassword())
                        .build();
                ProxySplitLinkVO proxyInfo = splitLink(linkDTO);
                if (proxyInfo != null) {
                    result.put(deviceId, proxyInfo);
                }
            }
        } catch (Exception e) {
            log.warn("批量解析设备代理异常: {}", e.getMessage());
        }
        return result;
    }

    /**
     * 将失败记录表头 + 行数据写出为 RFC 4180 CSV(UTF-8 + BOM)到给定输出流。
     * <p>
     * 背景：原实现用 {@code EasyExcel.write(excelOut)} 默认走 xlsx，但 MinIO 上的
     * 文件名是 {@code _records.csv}，导致下载端 Excel 报"文件格式和扩展名不匹配"。
     * 这里改成手写 UTF-8 + BOM + CRLF 的纯 CSV，文件名与内容保持一致。
     *
     * @param out         输出流（不会被关闭）
     * @param headColumns 表头：{@code List<List<String>>}，每个内层列表是一行（通常每行 1 格）
     * @param rows        数据行：每行是一组单元格
     */
    private static void writeFailedRecordsCsv(java.io.OutputStream out,
                                              List<List<String>> headColumns,
                                              List<List<String>> rows) throws java.io.IOException {
        // UTF-8 BOM：让 Excel 自动识别 UTF-8，避免中文乱码
        out.write(new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF});
        try (java.io.BufferedWriter bw = new java.io.BufferedWriter(
                new java.io.OutputStreamWriter(out, StandardCharsets.UTF_8))) {
            // 表头：每个内层列表是一行（通常 1 格），按行依次写出
            if (headColumns != null && !headColumns.isEmpty()) {
                for (List<String> headerRow : headColumns) {
                    if (headerRow != null) {
                        writeCsvRow(bw, headerRow);
                    }
                }
            }
            if (rows != null) {
                for (List<String> row : rows) {
                    writeCsvRow(bw, row);
                }
            }
            bw.flush();
        }
    }

    /**
     * 写出一行 CSV（单元格间以逗号分隔，行终止符 CRLF）。
     */
    private static void writeCsvRow(java.io.Writer w, List<String> row) throws java.io.IOException {
        if (row == null) {
            w.write("\r\n");
            return;
        }
        for (int i = 0; i < row.size(); i++) {
            if (i > 0) {
                w.write(',');
            }
            w.write(escapeCsvField(row.get(i)));
        }
        w.write("\r\n");
    }

    /**
     * 按 RFC 4180 转义 CSV 单元格：包含逗号/引号/换行时用双引号包裹，内部双引号转义为两个双引号。
     */
    private static String escapeCsvField(String value) {
        if (value == null) {
            return "";
        }
        boolean needQuote = false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == ',' || c == '"' || c == '\n' || c == '\r') {
                needQuote = true;
                break;
            }
        }
        if (needQuote) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }

}

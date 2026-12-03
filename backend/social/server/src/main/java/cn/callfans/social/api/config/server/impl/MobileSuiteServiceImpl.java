package cn.callfans.social.api.config.server.impl;


import cn.callfans.commons.config.DB;
import cn.callfans.commons.core.domain.BaseDO;
import cn.callfans.commons.core.domain.entity.SysUser;
import cn.callfans.commons.core.domain.entity.SysUsers;
import cn.callfans.commons.core.domain.model.LoginUser;
import cn.callfans.commons.utils.SecurityUtils;
import cn.callfans.commons.utils.bean.PropertyUtils;
import cn.callfans.framework.aspectj.DataScopeAspect;
import cn.callfans.mobile.api.entities.DeviceOrg;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.device.IDeviceOrgService;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.mobile.api.service.device.dto.PageDeviceByUserIdDTO;
import cn.callfans.mobile.api.service.device.dto.PageMobileDeviceDTO;
import cn.callfans.mobile.api.service.device.param.SelectDeviceByUserIdParam;
import cn.callfans.social.api.config.api.dto.suite.SuitePageDTO;
import cn.callfans.social.api.config.api.dto.suite.SuitePageForScreenProjectionMatrixDTO;
import cn.callfans.social.api.config.api.entities.*;
import cn.callfans.social.api.config.api.enums.DeviceStateEnum;
import cn.callfans.social.api.config.api.enums.MobileBrandEnum;
import cn.callfans.social.api.config.api.enums.SuiteTypeEnum;
import cn.callfans.social.api.config.api.repository.*;
import cn.callfans.social.api.config.api.service.IMobileSuiteService;
import cn.callfans.social.api.config.api.vo.sso.SsoUser;
import cn.callfans.social.api.config.api.vo.suite.DeviceSuiteVo;
import cn.callfans.social.api.config.api.vo.suite.SuiteDetailVo;
import cn.callfans.social.api.config.api.vo.suite.SuitePageVo;
import cn.callfans.social.api.config.server.mapper.MobileSuiteMapper;
import cn.callfans.social.api.config.server.mapper.MobileSuiteOrgMapper;
import cn.callfans.commons.local.ISysUserService;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.ReflectUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import jakarta.annotation.Resource;
import lombok.Data;
import net.sourceforge.pinyin4j.PinyinHelper;
import net.sourceforge.pinyin4j.format.HanyuPinyinCaseType;
import net.sourceforge.pinyin4j.format.HanyuPinyinOutputFormat;
import net.sourceforge.pinyin4j.format.HanyuPinyinToneType;
import net.sourceforge.pinyin4j.format.exception.BadHanyuPinyinOutputFormatCombination;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;

import java.time.ZoneId;
import java.util.*;
import java.util.stream.Collectors;

/**
 * <p>
 * 设备组 服务实现类
 * </p>
 *
 * @author author
 * @since 2024-07-11
 */
@Service
@DS(DB.CS)

public class MobileSuiteServiceImpl extends ServiceImpl<MobileSuiteMapper, MobileSuite> implements IMobileSuiteService {

    private static final Logger log = LoggerFactory.getLogger(MobileSuiteServiceImpl.class);

    @Resource
    private MobileSuiteOrgMapper mobileSuiteOrgMapper;
    @Resource
    private MobileSuiteMapper mobileSuiteMapper;
    @Resource
    private MobileSuiteRepository suiteRepository;
    @Resource
    private IDeviceOrgService deviceOrgService;
    @Resource
    private AccountSuiteRepository accSuiteRepository;
    @Resource
    private AccountRepository accountRepository;
    @Resource
    private ISysUserService ssoClient;
    @Qualifier("messageSource")
    @Autowired
    private MessageSource messageSource;

    @Resource
    private MobileNetworkAssRepository mobileNetworkAssRepository;
    @Resource
    private ProxySuiteRepository proxySuiteRepository;
    @Resource
    private MobileNetworkRepository mobileNetworkRepository;
    @Resource
    private ISysUserService userService;
    @Resource
    private IMobileDeviceService mobileDeviceService;

    @Resource
    private UserAccountRepository userAccountRepository;


    @Override
    public Page<SuitePageVo> getMobileSuitePage(SuitePageDTO dto) {
        Page<SuitePageVo> page = new Page<>(dto.getCurrent(), dto.getSize());
        if (dto.getIgnoreZero()) {
            page = new Page<>(dto.getCurrent(), 200);
        }
        // 区分管理员和普通用户
        LoginUser loginUser = SecurityUtils.getLoginUser();
        // 初始化普通用户设备数量
        List<Long> orgDeviceIds = new ArrayList<>();
        // 若非管理员则获取该用户可操作设备
        if (!loginUser.isAdmin()) {
            List<DeviceOrg> userDeviceOrg = deviceOrgService.getUserDeviceOrg(String.valueOf(loginUser.getUserId()));
            orgDeviceIds.addAll(userDeviceOrg.stream().map(DeviceOrg::getDeviceId).toList());
        }
        SuitePageDto suitePageDto = PropertyUtils.copy(dto, SuitePageDto.class);
        suitePageDto.setParams((Map<String, String>) ReflectUtil.getFieldValue(dto, DataScopeAspect.PARAMS));
        Page<SuitePageVo> mobileSuites = mobileSuiteMapper.selectPage(page, suitePageDto);
        mobileSuites.getRecords().forEach(record -> {
            List<MobileSuiteOrg> mobileSuiteOrgs = mobileSuiteOrgMapper.selectList(Wrappers.lambdaQuery(MobileSuiteOrg.class)
                    .eq(MobileSuiteOrg::getSuiteId, record.getId()).eq(MobileSuiteOrg::getDeleted, 0)
                    .in(!orgDeviceIds.isEmpty(), MobileSuiteOrg::getDeviceId, orgDeviceIds)
                    .in(null != dto.getDeviceStatuses() && !dto.getDeviceStatuses().isEmpty(),
                            MobileSuiteOrg::getDeviceState, dto.getDeviceStatuses())
                    .and(StrUtil.isNotBlank(dto.getDeviceIdx()), i -> i.like(MobileSuiteOrg::getDeviceIdx, dto.getDeviceIdx()).or()
                            .like(MobileSuiteOrg::getDeviceIp, dto.getDeviceIdx()).or().like(MobileSuiteOrg::getDeviceAliases, dto.getDeviceIdx()))
                    .and(StrUtil.isNotBlank(dto.getDeviceIp()), i -> i.like(MobileSuiteOrg::getDeviceAliases, dto.getDeviceIp()).or().like(MobileSuiteOrg::getDeviceIp, dto.getDeviceIp()))
                    .orderByAsc(MobileSuiteOrg::getSortOrder));
            record.setAmount(mobileSuiteOrgs.size());
            record.setOrgDeviceIds(mobileSuiteOrgs.stream().map(deviceOrg -> deviceOrg.getDeviceId().toString()).toList());
            long accountSuiteOrgs = accSuiteRepository.getService().count(Wrappers.lambdaQuery(AccountSuiteOrg.class)
                    .eq(AccountSuiteOrg::getSuiteId, record.getId()));
            record.setAccAmount(Math.toIntExact(accountSuiteOrgs));
            long proxyCount = proxySuiteRepository.getService().count(Wrappers.lambdaQuery(ProxySuite.class)
                    .eq(ProxySuite::getSuiteId, record.getId()));
            record.setProxyAmount(proxyCount);
            SsoUser ssoResult = PropertyUtils.copy(userService.selectUserById(Long.valueOf(record.getCreatorId())), SsoUser.class)
                    /*ssoClient.getUserInfoById(record.getCreatorId(), SecurityUtils.getLoginUser().getToken())*/;
            if (ObjectUtil.isNotEmpty(ssoResult)) {
                if (ObjectUtil.isNotEmpty(ssoResult.getNickName())) {
                    record.setCreateUserName(ssoResult.getNickName());
                } else {
                    record.setCreateUserName("管理员");
                }
            } else {
                record.setCreateUserName("管理员");
            }
        });
        if (dto.getIgnoreZero()) {
            mobileSuites.getRecords().removeIf(record -> record.getAmount() == 0);
            mobileSuites.setTotal(mobileSuites.getRecords().size());
        }
        return mobileSuites;
    }

    @Override
    // @Transactional(propagation = Propagation.REQUIRED, isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Boolean delSuiteByIds(List<String> suiteIds) {
        mobileSuiteOrgMapper.delete(new LambdaQueryWrapper<MobileSuiteOrg>().in(MobileSuiteOrg::getSuiteId, suiteIds));
        proxySuiteRepository.delBatch(new LambdaQueryWrapper<ProxySuite>().in(ProxySuite::getSuiteId, suiteIds));
        accSuiteRepository.delBatch(new LambdaQueryWrapper<AccountSuiteOrg>().in(AccountSuiteOrg::getSuiteId, suiteIds));
        return this.removeBatchByIds(suiteIds);
    }

    @Override
    public List<DeviceSuiteVo> batchGetDeviceSuite(List<PageMobileDeviceDTO> dtos, String token) {
        log.info("开始获取设备分组信息");
        if (CollUtil.isEmpty(dtos)) {
            return List.of();
        }

        List<String> deviceIds = dtos.stream().map(d -> String.valueOf(d.getId())).toList();

        // ===== 批量预加载 =====

        // 1. 批量查询套件组织关系（替代逐条 getSuiteNameByDeviceId）
        List<MobileSuiteOrg> allOrgs = mobileSuiteOrgMapper.selectList(
                new LambdaQueryWrapper<MobileSuiteOrg>().in(MobileSuiteOrg::getDeviceId, deviceIds));
        Map<String, List<MobileSuiteOrg>> orgsByDeviceId = allOrgs.stream()
                .filter(o -> o.getDeviceId() != null)
                .collect(Collectors.groupingBy(o -> String.valueOf(o.getDeviceId())));
        Set<Long> allSuiteIds = allOrgs.stream().map(MobileSuiteOrg::getSuiteId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> suiteNameMap = new HashMap<>();
        if (CollUtil.isNotEmpty(allSuiteIds)) {
            List<MobileSuite> suites = mobileSuiteMapper.selectBatchIds(allSuiteIds);
            suiteNameMap = suites.stream()
                    .filter(s -> s.getId() != null && s.getSuiteName() != null)
                    .collect(Collectors.toMap(MobileSuite::getId, MobileSuite::getSuiteName, (a, b) -> a));
        }

        // 2. 批量查询账号
        Map<String, List<Account>> accountsByDeviceId = new HashMap<>();
        if (CollUtil.isNotEmpty(deviceIds)) {
            List<Account> allAccounts = accountRepository.getService().list(
                    new LambdaQueryWrapper<Account>().in(Account::getDeviceId, deviceIds));
            accountsByDeviceId = allAccounts.stream()
                    .filter(a -> a.getDeviceId() != null)
                    .collect(Collectors.groupingBy(Account::getDeviceId));
        }

        // 3. 批量查询网络关联
        Map<String, List<MobileNetworkAssociation>> assocByPhoneId = new HashMap<>();
        if (CollUtil.isNotEmpty(deviceIds)) {
            List<MobileNetworkAssociation> allAssoc = mobileNetworkAssRepository.getService().list(
                    new LambdaQueryWrapper<MobileNetworkAssociation>().in(MobileNetworkAssociation::getPhoneId, deviceIds));
            assocByPhoneId = allAssoc.stream()
                    .filter(a -> a.getPhoneId() != null)
                    .collect(Collectors.groupingBy(MobileNetworkAssociation::getPhoneId));
        }
        Set<Long> allNetworkIds = assocByPhoneId.values().stream()
                .flatMap(Collection::stream)
                .map(MobileNetworkAssociation::getNetworkId).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, MobileNetwork> networkMap = new HashMap<>();
        if (CollUtil.isNotEmpty(allNetworkIds)) {
            List<MobileNetwork> networks = mobileNetworkRepository.getService().list(
                    new LambdaQueryWrapper<MobileNetwork>().in(MobileNetwork::getId, allNetworkIds));
            networkMap = networks.stream()
                    .collect(Collectors.toMap(MobileNetwork::getId, n -> n, (a, b) -> a));
        }

        // 4. 批量查询 SSO 用户（按 token 分组去重，一次调用）
        Map<String, SsoUser> ssoUserMap = new HashMap<>();
        Set<String> allUserIds = dtos.stream()
                .filter(d -> CollUtil.isNotEmpty(d.getPhoneUserIds()))
                .flatMap(d -> d.getPhoneUserIds().stream())
                .collect(Collectors.toSet());
        if (CollUtil.isNotEmpty(allUserIds)) {
            try {
                SysUsers sysUsers = new SysUsers();
                sysUsers.setUserIds(allUserIds.stream().toList());
                List<SysUser> sysUserList = userService.selectUser(sysUsers);
                if (ObjectUtil.isNotEmpty(sysUserList)) {
                    List<SsoUser> userInfos = PropertyUtils.copy(sysUserList, SsoUser.class);
                    for (SsoUser info : userInfos) {
                        if (info.getUserId() != null) {
                            ssoUserMap.put(String.valueOf(info.getUserId()), info);
                        }
                    }
                }
            } catch (Exception e) {
                log.warn("批量查询SSO用户信息失败", e);
            }
        }
        SsoUser defaultUser = new SsoUser();
        defaultUser.setUserId(1L);
        defaultUser.setUserName("admin");
        defaultUser.setNickName("管理员");

        // ===== 遍历组装（纯内存计算） =====
        List<DeviceSuiteVo> records = new ArrayList<>(dtos.size());

        for (PageMobileDeviceDTO datum : dtos) {
            DeviceSuiteVo vo = new DeviceSuiteVo();
            BeanUtils.copyProperties(datum, vo);

            String deviceId = String.valueOf(datum.getId());

            // 品牌国际化：不同数据入口写入字段不统一——
            // aibox 一键新机 brand=ro.product.brand(nubia)、category=机型码(NX611J)、manufacturer 可能为空；
            // 真机/设备上报则常把 manufacturer 同时写进 brand/category；且 manufacturer 可能是母公司(如 ZTE)。
            // 故按 brand → manufacturer → device_category 精确匹配，避免 convert 把未知机型兜底成小米；
            // 全部无法识别时依次回退原始文案，绝不显示错误品牌。
            MobileBrandEnum brandEnum = resolveBrandEnum(datum.getBrand(), datum.getManufacturer(), datum.getDeviceCategory());
            if (brandEnum != null) {
                vo.setDeviceCategoryName(
                        messageSource.getMessage(brandEnum.getI18nKey(), null, LocaleContextHolder.getLocale()));
            } else {
                String fallback = StrUtil.isNotBlank(datum.getBrand()) ? datum.getBrand()
                        : StrUtil.isNotBlank(datum.getManufacturer()) ? datum.getManufacturer()
                        : datum.getDeviceCategory();
                vo.setDeviceCategoryName(fallback);
            }
            DeviceStateEnum deviceStateEnum = DeviceStateEnum.convert(datum.getDeviceStatus());
            vo.setDeviceStatusName(deviceStateEnum != null ?
                    messageSource.getMessage(deviceStateEnum.getI18nKey(), null, LocaleContextHolder.getLocale()) : datum.getDeviceStatus());

            vo.setDeviceId(deviceId);
            vo.setDeviceNum(datum.getDeviceNo());
            // conIdx 源类型是 Integer，BeanUtils.copyProperties 不会跨类型拷贝，这里显式转字符串
            vo.setConIdx(datum.getConIdx() == null ? null : String.valueOf(datum.getConIdx()));

            // 套件名称（从批量数据中获取，替代两次 N+1）
            List<MobileSuiteOrg> deviceOrgs = orgsByDeviceId.getOrDefault(deviceId, List.of());
            Map<Long, String> finalSuiteNameMap = suiteNameMap;
            List<String> suiteNames = deviceOrgs.stream()
                    .map(o -> finalSuiteNameMap.get(o.getSuiteId()))
                    .filter(Objects::nonNull)
                    .distinct()
                    .toList();
            vo.setSuiteName(suiteNames);
            vo.setDeviceGroup(suiteNames);

            // SSO 用户
            if (CollUtil.isNotEmpty(datum.getPhoneUserIds())) {
                List<SsoUser> users = new ArrayList<>();
                for (String uid : datum.getPhoneUserIds()) {
                    SsoUser info = ssoUserMap.get(uid);
                    if (info != null) users.add(info);
                }
                vo.setPhoneUsers(CollUtil.isNotEmpty(users) ? users : List.of(defaultUser));
            } else {
                vo.setPhoneUsers(List.of(defaultUser));
            }

            vo.setCreateTime(datum.getCreateTime().toInstant().atZone(ZoneId.systemDefault()).toLocalDateTime());
            vo.setServer(datum.getNodeIp());
            vo.setPhoneModel(datum.getDeviceMode());
            vo.setOperator(datum.getNetOperator());
            vo.setPhoneNumber(datum.getPhoneNumber());
            vo.setRemark(datum.getRemark());

            // 账号
            List<Account> accounts = accountsByDeviceId.getOrDefault(deviceId, List.of());
            if (CollUtil.isNotEmpty(accounts)) {
                vo.setAccount(accounts.stream().map(Account::getAppAccount).collect(Collectors.joining(",")));
                vo.setAccountNames(accounts.stream().map(Account::getAppAccount).toList());
            }

            // 代理信息
            List<MobileNetworkAssociation> assocs = assocByPhoneId.getOrDefault(deviceId, List.of());
            MobileNetworkAssociation firstAssoc = CollUtil.isNotEmpty(assocs) ? assocs.get(0) : null;
            if (firstAssoc != null && firstAssoc.getNetworkId() != null) {
                MobileNetwork mobileNetwork = networkMap.get(firstAssoc.getNetworkId());
                if (mobileNetwork != null) {
                    vo.setProxy(mobileNetwork.getNetworkLink());
                    vo.setNetworkIp(mobileNetwork.getIp());
                    vo.setProxyId(String.valueOf(mobileNetwork.getId()));
                    vo.setArea(mobileNetwork.getArea());
                    vo.setAssId(String.valueOf(firstAssoc.getId()));
                    if (Boolean.FALSE.toString().equals(mobileNetwork.getOperationStatus())) {
                        vo.setProxyStatus(messageSource.getMessage("proxy.status.not.enabled", null, LocaleContextHolder.getLocale()));
                    } else {
                        vo.setProxyStatus(messageSource.getMessage("proxy.status.enabled", null, LocaleContextHolder.getLocale()));
                    }
                    records.add(vo);
                    continue;
                }
            }
            vo.setProxy(null);
            vo.setNetworkIp(null);
            vo.setProxyId(null);
            vo.setArea(null);
            vo.setAssId(null);
            records.add(vo);
        }

        log.info("获取设备分组信息结束");
        return records;
    }


    @Override
    public List<MobileSuiteOrg> list(String suitName, List<String> deviceStatuses) {
        List<MobileSuite> mobileSuites = list(Wrappers.lambdaQuery(MobileSuite.class).like(MobileSuite::getSuiteName, suitName));
        if (null != mobileSuites && !mobileSuites.isEmpty()) {
            return mobileSuiteOrgMapper.selectList(Wrappers.lambdaQuery(MobileSuiteOrg.class)
                    .in(MobileSuiteOrg::getSuiteId, mobileSuites.stream()
                            .map(MobileSuite::getId)
                            .collect(Collectors.toList())).in(null != deviceStatuses && !deviceStatuses.isEmpty(),
                            MobileSuiteOrg::getDeviceState, deviceStatuses)
                    .orderByAsc(MobileSuiteOrg::getSortOrder));
        }
        return null;
    }

    @Override
    public List<MobileSuite> listProductSuiteBySuitName(String suitName) {
        return this.getBaseMapper().selectList(Wrappers.lambdaQuery(MobileSuite.class).like(MobileSuite::getSuiteName, suitName)
                .eq(MobileSuite::getSuiteType, SuiteTypeEnum.PRODUCT));
    }

    @Override
    public SuiteDetailVo getSuiteDetail(String suiteId, List<String> deviceStatuses) {
        MobileSuite mobileSuite = this.getBaseMapper().selectById(suiteId);
        SuiteDetailVo.SuiteDetailVoBuilder suiteDetailVoBuilder = SuiteDetailVo.builder().suiteName(mobileSuite.getSuiteName())
                .suiteDesc(mobileSuite.getSuiteDesc()).suiteId(mobileSuite.getId().toString())
                .suiteType(mobileSuite.getSuiteType().name());

        Long userId = SecurityUtils.getUserId();
        boolean isAdmin = SecurityUtils.isAdmin(userId);

        List<Long> userDeviceIds = new ArrayList<>();
        if (!isAdmin) {
            SelectDeviceByUserIdParam selectParam = new SelectDeviceByUserIdParam();
            selectParam.setUserId(userId.toString());
            selectParam.setIsAdmin(false);
            selectParam.setPageNum(1);
            selectParam.setPageSize(10000);

            Page<PageDeviceByUserIdDTO> pageDeviceByUserIdDTOPage = mobileDeviceService.selectMobileByUserId(selectParam);
            if (ObjectUtil.isNotEmpty(pageDeviceByUserIdDTOPage)) {
                List<PageDeviceByUserIdDTO> devices = pageDeviceByUserIdDTOPage.getRecords();
                if (devices != null) {
                    userDeviceIds = devices.stream()
                            .map(device -> Long.valueOf(device.getDeviceId()))
                            .toList();
                }
            }
        }

        LambdaQueryWrapper<MobileSuiteOrg> orgQueryWrapper = new LambdaQueryWrapper<>();
        orgQueryWrapper.eq(MobileSuiteOrg::getSuiteId, suiteId)
                .in(deviceStatuses != null && !deviceStatuses.isEmpty(),
                        MobileSuiteOrg::getDeviceState, deviceStatuses)
                .in(!isAdmin && !userDeviceIds.isEmpty(),
                        MobileSuiteOrg::getDeviceId, userDeviceIds)
                .orderByAsc(MobileSuiteOrg::getSortOrder);

        List<MobileSuiteOrg> mobileSuiteOrgs = mobileSuiteOrgMapper.selectList(orgQueryWrapper);

        // 品牌以 mobile_device 主表实时数据为准。
        // 背景：social_mobile_suite_org.brand 是冗余快照，「一键新机/批量新机/云端改机/设备上报」
        // 只会更新 mobile_device，不会回写关系表，导致分组详情品牌滞后。
        // 注意主表 brand 才是厂商品牌（nubia/Xiaomi），device_category 存的是机型代号（NX611J），
        // 历史数据 device_category 也可能直接存品牌枚举名，故解析时 brand 优先、category 兜底。
        // 此处按设备主键一次 IN 查询批量加载，避免逐设备查询（N+1）。
        Map<Long, MobileDevice> realtimeDeviceMap = new HashMap<>();
        List<Long> orgDeviceIds = mobileSuiteOrgs.stream()
                .map(MobileSuiteOrg::getDeviceId)
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
        if (CollUtil.isNotEmpty(orgDeviceIds)) {
            try {
                List<MobileDevice> devices = mobileDeviceService.listByIds(orgDeviceIds);
                if (CollUtil.isNotEmpty(devices)) {
                    devices.stream()
                            .filter(d -> d.getId() != null)
                            .forEach(d -> realtimeDeviceMap.put(d.getId(), d));
                }
            } catch (Exception e) {
                // 主表查询失败不阻断详情，降级使用关系表冗余品牌
                log.warn("批量查询设备实时品牌失败, 降级使用关系表冗余品牌, suiteId={}", suiteId, e);
            }
        }

        List<SuiteDetailVo.SuiteOrg> suiteOrgs = new ArrayList<>();
        for (MobileSuiteOrg org : mobileSuiteOrgs) {
            SuiteDetailVo.SuiteOrg copy = PropertyUtils.copy(org, SuiteDetailVo.SuiteOrg.class);
            copy.setSortOrder(org.getSortOrder());

            // 实时品牌优先（manufacturer → brand → device_category），匹配不到再回退关系表冗余品牌，
            // 避免把机型代号 NX611J 或改机中的 "-" 误展示为小米。
            MobileDevice realtimeDevice = realtimeDeviceMap.get(org.getDeviceId());
            MobileBrandEnum brand = realtimeDevice != null ? resolveBrandEnum(realtimeDevice.getManufacturer(), realtimeDevice.getBrand(),
                            realtimeDevice.getDeviceCategory())
                    : null;
            if (brand == null) {
                brand = org.getBrand();
            }
            if (brand != null) {
                copy.setDeviceCategory(brand.name());
                copy.setDeviceCategoryName(brand.getContent());
            }

            Optional.ofNullable(org.getDeviceState()).ifPresent(state -> {
                copy.setDeviceStatus(state.name());
                copy.setDeviceStatusName(state.getContent());
            });

            suiteOrgs.add(copy);
        }
        suiteDetailVoBuilder.suiteOrgs(suiteOrgs);
        suiteDetailVoBuilder.suiteOrgs(suiteOrgs);
        List<AccountSuiteOrg> accountSuiteOrgs = accSuiteRepository.getService().list(Wrappers.lambdaQuery(AccountSuiteOrg.class).eq(AccountSuiteOrg::getSuiteId, suiteId));
        if (null != accountSuiteOrgs && !accountSuiteOrgs.isEmpty()) {
            LambdaQueryWrapper<Account> accountQueryWrapper = Wrappers.lambdaQuery(Account.class)
                    .in(Account::getId, accountSuiteOrgs.stream().map(AccountSuiteOrg::getAccountId).collect(Collectors.toList()));

            if (!isAdmin) {
                List<Long> userAccountIds = userAccountRepository.getService().list(
                                new LambdaQueryWrapper<UserAccount>().eq(UserAccount::getUserId, userId))
                        .stream()
                        .map(UserAccount::getAccountId)
                        .toList();

                if (userAccountIds.isEmpty()) {
                    accountQueryWrapper.apply("1 = 0");
                } else {
                    accountQueryWrapper.in(Account::getId, userAccountIds);
                }
            }

            List<Account> accounts = accountRepository.list(accountQueryWrapper);
            List<SuiteDetailVo.SuiteAccOrg> accSuiteOrgs = new ArrayList<>();
            accounts.forEach(account -> {
                SuiteDetailVo.SuiteAccOrg copy = PropertyUtils.copy(account, SuiteDetailVo.SuiteAccOrg.class);
                copy.setAccId(account.getId().toString());
                accSuiteOrgs.add(copy);
            });
            suiteDetailVoBuilder.suiteAccOrgs(accSuiteOrgs);
        }
        return suiteDetailVoBuilder.build();
    }

    /**
     * 按候选值顺序精确匹配设备品牌枚举。
     * <p>
     * 数据语义（来自一键新机 {@code MobileDeviceServiceImpl#aiBoxOneClickNewDevice}）：
     * <ul>
     *   <li>{@code mobile_device.brand} = 厂商品牌（如 nubia / Xiaomi / HUAWEI，可能小写）；</li>
     *   <li>{@code mobile_device.device_category} = 机型代号（如 NX611J），历史数据中也可能直接存品牌枚举名。</li>
     * </ul>
     * 因此必须按 {@code brand → device_category} 的顺序匹配，不能直接拿机型代号当品牌。
     * <p>
     * 不使用 {@link MobileBrandEnum#convert(String)}：该方法对空/未知值默认返回 XIAOMI，
     * 会把机型代号 NX611J、改机失败的 "-" 错误展示为小米。本方法对空、"-"、未知值一律跳过，
     * 全部候选都无法识别时返回 null，由调用方回退冗余值或原始文案。
     *
     * @param candidates 候选品牌值（按优先级，如 brand、deviceCategory）
     * @return 匹配到的品牌枚举；全部无法识别返回 null
     */
    private MobileBrandEnum resolveBrandEnum(String... candidates) {
        if (candidates == null) {
            return null;
        }
        for (String candidate : candidates) {
            if (StrUtil.isBlank(candidate)) {
                continue;
            }
            String value = candidate.trim();
            if ("-".equals(value)) {
                continue;
            }
            for (MobileBrandEnum brand : MobileBrandEnum.values()) {
                if (brand.name().equalsIgnoreCase(value)) {
                    return brand;
                }
            }
        }
        return null;
    }

    @Data
    public static class SuitePageDto extends BaseDO {
        /**
         * 分组名称
         */
        private String suiteName;
        /**
         * 设备地址
         */
        private String deviceIp;
        /**
         * 设备状态
         */
        private List<String> deviceStatuses = new ArrayList<>();
        /**
         * 分组编号
         */
        private String suiteId;
        /**
         * 设备序号
         */
        private String deviceIdx;
        /**
         * 节点地址
         */
        private String nodeIp;

        /**
         * 是否忽略条数为0的记录 true: 忽略展示 false: 展示
         * 默认 展示
         */
        private Boolean ignoreZero = Boolean.FALSE;

        private Map<String, String> params;
    }

    /**
     * 获取分组列表（投屏矩阵）
     *
     * @param dto 分组列表参数
     * @return 分组列表
     */
    @Override
    public Page<SuitePageVo> pageForScreenProjectionMatrix(SuitePageForScreenProjectionMatrixDTO dto) {
        Page<SuitePageVo> page = new Page<>(dto.getCurrent(), 200);
        // 区分管理员和普通用户
        LoginUser loginUser = SecurityUtils.getLoginUser();
        // 初始化普通用户设备数量
        List<Long> orgDeviceIds = new ArrayList<>();
        // 若非管理员则获取该用户可操作设备
        if (!loginUser.isAdmin()) {
            List<DeviceOrg> userDeviceOrg = deviceOrgService.getUserDeviceOrgByUserIdAndNodeIp(String.valueOf(loginUser.getUserId()), dto.getServer());
            orgDeviceIds.addAll(userDeviceOrg.stream().map(DeviceOrg::getDeviceId).toList());
        }

        // 无设备权限时直接返回空分页（仅针对普通用户）
        if (!loginUser.isAdmin() && orgDeviceIds.isEmpty()) {
            return new Page<>(dto.getCurrent(), dto.getSize());
        }
        if (StrUtil.isNotBlank(dto.getServer())) {
            List<DeviceOrg> userDeviceOrg = deviceOrgService.getUserDeviceOrgByUserIdAndNodeIp(null, dto.getServer());
            orgDeviceIds.addAll(userDeviceOrg.stream().map(DeviceOrg::getDeviceId).toList());
        }
        SuitePageDto suitePageDto = PropertyUtils.copy(dto, SuitePageDto.class);
        suitePageDto.setParams((Map<String, String>) ReflectUtil.getFieldValue(dto, DataScopeAspect.PARAMS));
        suitePageDto.setNodeIp(dto.getServer());
        Page<SuitePageVo> mobileSuites = mobileSuiteMapper.selectPage(page, suitePageDto);
        mobileSuites.getRecords().forEach(record -> {
            List<MobileSuiteOrg> mobileSuiteOrgs = mobileSuiteOrgMapper.selectList(Wrappers.lambdaQuery(MobileSuiteOrg.class)
                            .eq(MobileSuiteOrg::getSuiteId, record.getId()).eq(MobileSuiteOrg::getDeleted, 0)
                            .in(!orgDeviceIds.isEmpty(), MobileSuiteOrg::getDeviceId, orgDeviceIds)
                            .in(null != dto.getDeviceStatuses() && !dto.getDeviceStatuses().isEmpty(),
                                    MobileSuiteOrg::getDeviceState, dto.getDeviceStatuses())
                            .and(StrUtil.isNotBlank(dto.getDeviceIdx()), i -> i.like(MobileSuiteOrg::getDeviceIdx, dto.getDeviceIdx()).or()
                                    .like(MobileSuiteOrg::getDeviceIp, dto.getDeviceIdx()).or().like(MobileSuiteOrg::getDeviceAliases, dto.getDeviceIdx()))
                            .and(StrUtil.isNotBlank(dto.getDeviceIp()), i -> i.like(MobileSuiteOrg::getDeviceAliases, dto.getDeviceIp()).or().like(MobileSuiteOrg::getDeviceIp, dto.getDeviceIp()))
                    .orderByAsc(MobileSuiteOrg::getSortOrder));
            record.setAmount(mobileSuiteOrgs.size());
            record.setOrgDeviceIds(mobileSuiteOrgs.stream().map(deviceOrg -> deviceOrg.getDeviceId().toString()).toList());
            long accountSuiteOrgs = accSuiteRepository.getService().count(Wrappers.lambdaQuery(AccountSuiteOrg.class)
                    .eq(AccountSuiteOrg::getSuiteId, record.getId()));
            record.setAccAmount(Math.toIntExact(accountSuiteOrgs));
        });

        mobileSuites.getRecords().removeIf(record -> record.getAmount() == 0);
        mobileSuites.setTotal(mobileSuites.getRecords().size());

        // 按分组名称排序：英文优先，然后是汉字，最后是数字
        mobileSuites.getRecords().sort(Comparator.comparing(
                SuitePageVo::getSuiteName,
                (name1, name2) -> {
                    if (name1 == null && name2 == null) return 0;
                    if (name1 == null) return 1;
                    if (name2 == null) return -1;

                    // 获取类型优先级：英文(0) > 汉字(1) > 数字(2)
                    int type1 = getTypePriority(name1);
                    int type2 = getTypePriority(name2);

                    // 先按类型优先级排序
                    if (type1 != type2) {
                        return type1 - type2;
                    }

                    if (type1 == 0) {
                        return compareEnglish(name1, name2);
                    } else if (type1 == 1) {
                        return compareChineseByFullPinyin(name1, name2);
                    } else {
                        return compareNumeric(name1, name2);
                    }
                }
        ));

        return mobileSuites;
    }


    /**
     * 修正后的汉字拼音排序逻辑
     * 按照：首字母s降序 > 完整拼音升序 > 字符串拼音升序
     */
    private int compareChineseByFullPinyin(String str1, String str2) {
        // 获取第一个汉字的拼音首字母
        String firstCharPinyin1 = getFirstCharFullPinyin(str1);
        String firstCharPinyin2 = getFirstCharFullPinyin(str2);

        if (firstCharPinyin1 == null && firstCharPinyin2 == null) return 0;
        if (firstCharPinyin1 == null) return 1;
        if (firstCharPinyin2 == null) return -1;

        // 1. 按首字母的特定顺序排序：s > q
        // 使用自定义的首字母优先级
        int priority1 = getFirstCharPriority(firstCharPinyin1.charAt(0));
        int priority2 = getFirstCharPriority(firstCharPinyin2.charAt(0));

        if (priority1 != priority2) {
            // 降序：优先级高的排前面
            return Integer.compare(priority2, priority1);
        }

        // 2. 首字母相同，按完整拼音升序
        int fullPinyinCompare = firstCharPinyin1.compareTo(firstCharPinyin2);
        if (fullPinyinCompare != 0) {
            return fullPinyinCompare;
        }

        // 3. 如果第一个汉字拼音相同，按整个字符串的拼音排序
        String fullPinyin1 = getFullPinyin(str1);
        String fullPinyin2 = getFullPinyin(str2);
        return fullPinyin1.compareTo(fullPinyin2);
    }

    /**
     * 自定义首字母优先级
     * s: 优先级最高(3)
     * q: 优先级次之(2)
     * 其他字母: 按字母顺序降序
     */
    private int getFirstCharPriority(char firstChar) {
        if (firstChar == 's' || firstChar == 'S') {
            return 3;  // 设备、数据等以s开头的汉字优先级最高
        } else if (firstChar == 'q' || firstChar == 'Q') {
            return 2;  // 权限等以q开头的汉字优先级次之
        } else {
            // 其他字母按字母顺序降序
            return 26 - (Character.toLowerCase(firstChar) - 'a');
        }
    }

    /**
     * 获取字符串的完整拼音（无声调、小写）
     */
    private String getFullPinyin(String str) {
        if (str == null || str.isEmpty()) {
            return "";
        }
        StringBuilder fullPinyin = new StringBuilder();
        for (char c : str.toCharArray()) {
            if (isChinese(c)) {
                try {
                    HanyuPinyinOutputFormat format = new HanyuPinyinOutputFormat();
                    format.setCaseType(HanyuPinyinCaseType.LOWERCASE);
                    format.setToneType(HanyuPinyinToneType.WITHOUT_TONE);
                    String[] pinyins = PinyinHelper.toHanyuPinyinStringArray(c, format);
                    if (pinyins != null && pinyins.length > 0) {
                        fullPinyin.append(pinyins[0]);
                    } else {
                        fullPinyin.append(c);
                    }
                } catch (BadHanyuPinyinOutputFormatCombination e) {
                    fullPinyin.append(c);
                }
            } else {
                fullPinyin.append(c);
            }
        }
        return fullPinyin.toString();
    }

    /**
     * 获取字符串的类型优先级
     */
    private int getTypePriority(String str) {
        if (str == null || str.isEmpty()) {
            return 2;
        }

        char firstChar = str.charAt(0);

        // 字母（英文）→ 优先级0
        if (Character.isLetter(firstChar) && !isChinese(firstChar)) {
            return 0;
        }
        // 汉字 → 优先级1
        if (isChinese(firstChar)) {
            return 1;
        }
        // 数字/其他 → 优先级2
        return 2;
    }

    /**
     * 英文比较：忽略大小写升序
     */
    private int compareEnglish(String str1, String str2) {
        return str1.compareToIgnoreCase(str2);
    }

    /**
     * 数字字符串比较：提取数字序列升序
     */
    private int compareNumeric(String str1, String str2) {
        List<Long> nums1 = extractNumberSequence(str1);
        List<Long> nums2 = extractNumberSequence(str2);

        int minLength = Math.min(nums1.size(), nums2.size());
        for (int i = 0; i < minLength; i++) {
            int numCompare = Long.compare(nums1.get(i), nums2.get(i));
            if (numCompare != 0) {
                return numCompare;
            }
        }
        return Integer.compare(nums1.size(), nums2.size());
    }

    /**
     * 提取数字序列
     */
    private List<Long> extractNumberSequence(String str) {
        List<Long> numbers = new ArrayList<>();
        StringBuilder numBuffer = new StringBuilder();

        for (char c : str.toCharArray()) {
            if (Character.isDigit(c)) {
                numBuffer.append(c);
            } else {
                if (!numBuffer.isEmpty()) {
                    numbers.add(Long.parseLong(numBuffer.toString()));
                    numBuffer.setLength(0);
                }
            }
        }
        if (!numBuffer.isEmpty()) {
            numbers.add(Long.parseLong(numBuffer.toString()));
        }
        return numbers;
    }

    /**
     * 判断是否为中文字符
     */
    private boolean isChinese(char c) {
        Character.UnicodeBlock ub = Character.UnicodeBlock.of(c);
        return ub == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS
                || ub == Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS
                || ub == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A;
    }

    /**
     * 仅获取第一个汉字的完整拼音
     */
    private String getFirstCharFullPinyin(String str) {
        if (str == null || str.isEmpty()) return null;
        for (char c : str.toCharArray()) {
            if (isChinese(c)) {
                try {
                    HanyuPinyinOutputFormat format = new HanyuPinyinOutputFormat();
                    format.setCaseType(HanyuPinyinCaseType.LOWERCASE);
                    format.setToneType(HanyuPinyinToneType.WITHOUT_TONE);
                    String[] pinyins = PinyinHelper.toHanyuPinyinStringArray(c, format);
                    return pinyins != null && pinyins.length > 0 ? pinyins[0] : String.valueOf(c);
                } catch (BadHanyuPinyinOutputFormatCombination e) {
                    return String.valueOf(c);
                }
            }
        }
        return null;
    }

}

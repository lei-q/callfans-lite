package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.enums.DeviceStateEnum;
import cn.callfans.social.api.config.api.repository.MobileSuiteRepository;
import cn.callfans.social.api.config.api.vo.suite.MobileStatusSuiteVo;
import cn.callfans.social.api.config.api.entities.AccountSuiteOrg;
import cn.callfans.social.api.config.api.entities.MobileSuite;
import cn.callfans.social.api.config.api.entities.MobileSuiteOrg;
import cn.callfans.social.api.config.server.mapper.AccountSuiteOrgMapper;
import cn.callfans.social.api.config.server.mapper.MobileSuiteOrgMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.service.IService;
import jakarta.annotation.Resource;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2024年07月18日 16:43
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Service
@DS(DB.CS)

public class MobileSuiteRepositoryImpl extends BaseRepositoryImpl<MobileSuite> implements MobileSuiteRepository {

    @Resource
    private MobileSuiteOrgMapper suiteOrgMapper;
    @Resource
    private AccountSuiteOrgMapper accountSuiteOrgMapper;

    @Override
    public List<String> getSuiteNameByDeviceId(String deviceId, String defaultSuite) {
        List<String> suites = new ArrayList<>();
        List<MobileSuiteOrg> mobileSuiteOrgs = suiteOrgMapper.selectList(new LambdaQueryWrapper<MobileSuiteOrg>()
                .eq(MobileSuiteOrg::getDeviceId, deviceId));

        if (null != mobileSuiteOrgs && !mobileSuiteOrgs.isEmpty()) {
            List<Long> collect = mobileSuiteOrgs.stream().map(MobileSuiteOrg::getSuiteId).collect(Collectors.toList());
            List<String> suiteNames = new ArrayList<>(this.getMapper().selectBatchIds(collect).stream()
                    .map(MobileSuite::getSuiteName)
                    .filter(Objects::nonNull) // 过滤掉null值
                    .toList());

            // 只有当defaultSuite不为null且不在现有列表中时才添加
            if (defaultSuite != null && !suiteNames.contains(defaultSuite)) {
                suiteNames.add(defaultSuite);
            }
            suites.addAll(suiteNames);
        } else if (defaultSuite != null) {
            // 当没有关联分组且默认分组不为null时，只添加默认分组
            suites.add(defaultSuite);
        }
        return suites;
    }

    @Override
    public DeviceStateEnum existOnlineByDeviceId(String deviceId, DeviceStateEnum deviceStateEnum) {
        if (suiteOrgMapper.exists(Wrappers.lambdaUpdate(MobileSuiteOrg.class).eq(MobileSuiteOrg::getDeviceId, deviceId)
                        .eq(MobileSuiteOrg::getDeviceState, deviceStateEnum.getName()).eq(MobileSuiteOrg::getDeleted, false))) {
            return DeviceStateEnum.ONLINE;
        }
        return DeviceStateEnum.OFFLINE;
    }

    @Override
    public MobileStatusSuiteVo getSuiteByAccId(Long accountId, String deviceId) {
        MobileStatusSuiteVo suiteVo = new MobileStatusSuiteVo();
        // 账号可属于多个分组，这里只取第一个（limit 1 防止 selectOne 抛 TooManyResultsException）
        AccountSuiteOrg accountSuiteOrg = accountSuiteOrgMapper.selectOne(Wrappers.lambdaQuery(AccountSuiteOrg.class)
                .eq(AccountSuiteOrg::getAccountId, accountId).last("limit 1"));
        if (null != accountSuiteOrg) {
            MobileSuite suite = this.getMapper().selectById(accountSuiteOrg.getSuiteId());
            if (Objects.nonNull(suite)) {
                BeanUtils.copyProperties(suite, suiteVo);
                suiteVo.setId(suite.getId().toString());
            }
        }
        if (Objects.nonNull(deviceId) && !"-".equals(deviceId)) {
            MobileSuiteOrg mobileSuiteOrg = suiteOrgMapper.selectOne(Wrappers.lambdaQuery(MobileSuiteOrg.class).eq(MobileSuiteOrg::getDeviceId, deviceId).last("limit 1"));
            if (null != mobileSuiteOrg) {
                suiteVo.setDeviceState(mobileSuiteOrg.getDeviceState());
                suiteVo.setDeviceIdx(mobileSuiteOrg.getDeviceIdx());
                suiteVo.setDeviceAliases(mobileSuiteOrg.getDeviceAliases());
            }
        }
        return suiteVo;
    }

    @Override
    public List<MobileSuite> getSuitesByAccId(Long accountId) {
        if (Objects.isNull(accountId)) {
            return List.of();
        }
        List<AccountSuiteOrg> orgs = accountSuiteOrgMapper.selectList(Wrappers.lambdaQuery(AccountSuiteOrg.class)
                .eq(AccountSuiteOrg::getAccountId, accountId));
        if (null == orgs || orgs.isEmpty()) {
            return List.of();
        }
        List<Long> suiteIds = orgs.stream()
                .map(AccountSuiteOrg::getSuiteId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (suiteIds.isEmpty()) {
            return List.of();
        }
        return this.getMapper().selectBatchIds(suiteIds).stream()
                .sorted(Comparator.comparing(MobileSuite::getId))
                .toList();
    }

    @Override
    public MobileSuiteOrg getDeviceSuiteOrgByDeviceId(String deviceId) {
        if (Objects.isNull(deviceId) || "-".equals(deviceId)) {
            return null;
        }
        return suiteOrgMapper.selectOne(Wrappers.lambdaQuery(MobileSuiteOrg.class)
                .eq(MobileSuiteOrg::getDeviceId, deviceId).last("limit 1"));
    }

    @Override
    public List<Long> getAccountsBySuiteIds(List<String> suiteIds) {
        if (suiteIds == null) return List.of();
        List<AccountSuiteOrg> accountSuiteOrgs = accountSuiteOrgMapper.selectList(Wrappers.lambdaQuery(AccountSuiteOrg.class).in(AccountSuiteOrg::getSuiteId, suiteIds));
        return accountSuiteOrgs.stream().map(AccountSuiteOrg::getAccountId).collect(Collectors.toList());
    }

    @Override
    public BaseMapper<MobileSuite> getMapper() {
        return buildMapper(MobileSuite.class);
    }

    @Override
    public IService<MobileSuite> getService() {
        return buildService(MobileSuite.class);
    }
}

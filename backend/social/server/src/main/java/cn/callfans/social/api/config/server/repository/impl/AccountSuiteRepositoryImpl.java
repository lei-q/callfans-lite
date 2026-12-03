package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.enums.SuiteTypeEnum;
import cn.callfans.social.api.config.api.dto.suite.SuiteUpdDTO;
import cn.callfans.social.api.config.api.repository.AccountSuiteRepository;
import cn.callfans.social.api.config.api.entities.AccountSuiteOrg;
import cn.callfans.social.api.config.api.entities.MobileSuite;
import cn.callfans.social.api.config.server.mapper.MobileSuiteMapper;
import cn.callfans.social.api.config.server.mapper.AccountSuiteOrgMapper;
import cn.callfans.social.api.config.api.service.IAccountSuiteOrgService;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.service.IService;
import jakarta.annotation.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * @描述：账号分组相关服务类
 * @創建人： Harman/Kardon
 * @創建時間：2025年02月26日 15:39
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Service
@DS(DB.CS)

public class AccountSuiteRepositoryImpl extends BaseRepositoryImpl<AccountSuiteOrg> implements AccountSuiteRepository {

    private static final Logger LOGGER = LoggerFactory.getLogger(AccountSuiteRepositoryImpl.class);

    @Resource
    private MobileSuiteMapper mobileSuiteMapper;
    @Resource
    private IAccountSuiteOrgService accountSuiteOrgService;
    @Resource
    private AccountSuiteOrgMapper accountSuiteOrgMapper;

    @Resource
    private MessageSource messageSource;

    @Override
    public String updateAccSuite(SuiteUpdDTO dto) {
        LOGGER.info("开始处理分组信息");
        String suiteId;
        if (StrUtil.isNotBlank(dto.getSuiteId())) {
            suiteId = dto.getSuiteId();
            MobileSuite suite = mobileSuiteMapper.selectById(dto.getSuiteId());
            if (Objects.isNull(suite)) {
                String message = messageSource.getMessage("suite.info.not.exists",
                        null, "分组信息不存在", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }
            suite.setSuiteName(dto.getSuiteName());
            suite.setSuiteDesc(dto.getSuiteDesc());
            suite.setAmount(dto.getAccountIds().size());
            mobileSuiteMapper.updateById(suite);
            LambdaQueryWrapper<AccountSuiteOrg> accountEq = Wrappers.lambdaQuery(AccountSuiteOrg.class).in(AccountSuiteOrg::getSuiteId, dto.getSuiteId());
            if (this.getMapper().exists(accountEq)) { this.getMapper().delete(accountEq); }
        } else {
            MobileSuite suite = new MobileSuite().setSuiteName(dto.getSuiteName())
                    .setSuiteDesc(dto.getSuiteDesc()).setSuiteType(SuiteTypeEnum.ACC)
                    .setAmount(dto.getAccountIds().size());
            mobileSuiteMapper.insert(suite);
            suiteId = suite.getId().toString();
        }
        // 处理分组下账号关联关系（全量替换当前分组的成员，不影响账号在其它分组中的归属）
        if (null != dto.getAccountIds() && !dto.getAccountIds().isEmpty()) {
            Long currentSuiteId = Long.valueOf(suiteId);
            List<AccountSuiteOrg> orgs = new ArrayList<>();
            // 只清理当前分组下这批账号的旧关系，避免把账号从其它分组中摘除
            LambdaQueryWrapper<AccountSuiteOrg> eq = Wrappers.lambdaQuery(AccountSuiteOrg.class)
                    .eq(AccountSuiteOrg::getSuiteId, currentSuiteId)
                    .in(AccountSuiteOrg::getAccountId, dto.getAccountIds());
            if (this.getMapper().exists(eq)) { this.getMapper().delete(eq); }
            dto.getAccountIds().forEach(accId -> {
                AccountSuiteOrg org = new AccountSuiteOrg();
                org.setSuiteId(currentSuiteId);
                org.setAccountId(Long.valueOf(accId));
                orgs.add(org);
            });
            accountSuiteOrgService.saveBatch(orgs);
        }
        LOGGER.info("处理分组信息结束：{}", suiteId);
        return suiteId;
    }


    /**
     * 把账号加入分组
     * <p>
     * 一个账号可以属于多个分组，本方法只负责把这些账号<b>追加</b>到目标分组，
     * 不会把账号从它已归属的其它分组中摘除。
     *
     * @param dto 分组与账号信息
     * @return 分组id
     */
    @Override
    public String addSuiteAcc(SuiteUpdDTO dto) {
        String suiteId;
        if (StrUtil.isNotBlank(dto.getSuiteId())) {
            suiteId = dto.getSuiteId();
            MobileSuite suite = mobileSuiteMapper.selectById(dto.getSuiteId());
            if (Objects.isNull(suite)) {
                String message = messageSource.getMessage("suite.info.not.exists",
                        null, "分组信息不存在", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }
            suite.setSuiteName(dto.getSuiteName());
            suite.setSuiteDesc(dto.getSuiteDesc());
            mobileSuiteMapper.updateById(suite);
        } else {
            MobileSuite suite = new MobileSuite().setSuiteName(dto.getSuiteName())
                    .setSuiteDesc(dto.getSuiteDesc()).setSuiteType(SuiteTypeEnum.ACC)
                    .setAmount(0);
            mobileSuiteMapper.insert(suite);
            suiteId = suite.getId().toString();
        }
        // 处理分组下账号关联关系（一个账号可属于多个分组，加入只追加，不摘除其它分组）
        if (null != dto.getAccountIds() && !dto.getAccountIds().isEmpty()) {
            Long currentSuiteId = Long.valueOf(suiteId);
            List<AccountSuiteOrg> orgs = new ArrayList<>();
            // 只清理当前分组下这批账号的旧关系，避免把账号从其它分组中摘除
            LambdaQueryWrapper<AccountSuiteOrg> eq = Wrappers.lambdaQuery(AccountSuiteOrg.class)
                    .eq(AccountSuiteOrg::getSuiteId, currentSuiteId)
                    .in(AccountSuiteOrg::getAccountId, dto.getAccountIds());
            if (this.getMapper().exists(eq)) { this.getMapper().delete(eq); }
            dto.getAccountIds().forEach(accId -> {
                AccountSuiteOrg org = new AccountSuiteOrg();
                org.setSuiteId(currentSuiteId);
                org.setAccountId(Long.valueOf(accId));
                orgs.add(org);
            });
            accountSuiteOrgService.saveBatch(orgs);
        }
        // 同步分组成员数量（加入是追加语义，amount 按实际成员数刷新）
        refreshSuiteAmount(Long.valueOf(suiteId));
        return suiteId;
    }

    /**
     * 按实际成员数刷新分组的 amount 字段
     *
     * @param suiteId 分组id
     */
    private void refreshSuiteAmount(Long suiteId) {
        long count = this.getMapper().selectCount(
                Wrappers.lambdaQuery(AccountSuiteOrg.class).eq(AccountSuiteOrg::getSuiteId, suiteId));
        MobileSuite suite = mobileSuiteMapper.selectById(suiteId);
        if (Objects.nonNull(suite)) {
            suite.setAmount((int) count);
            mobileSuiteMapper.updateById(suite);
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void syncAccountSuites(String accountId, List<String> suiteIds, List<String> suiteNames) {
        Long accId = Long.valueOf(accountId);
        List<String> ids = Objects.isNull(suiteIds) ? Collections.emptyList() : suiteIds;
        List<String> names = Objects.isNull(suiteNames) ? Collections.emptyList() : suiteNames;

        // 组装目标分组：编号与名称按下标对应，编号为空但名称不为空时按新建分组处理
        Set<Long> targetSuiteIds = new LinkedHashSet<>();
        for (int i = 0; i < Math.max(ids.size(), names.size()); i++) {
            String rawId = i < ids.size() ? ids.get(i) : null;
            String rawName = i < names.size() ? names.get(i) : null;
            if (StrUtil.isBlank(rawId)) {
                if (StrUtil.isBlank(rawName)) {
                    continue;
                }
                targetSuiteIds.add(createSuite(rawName));
                continue;
            }
            try {
                targetSuiteIds.add(Long.valueOf(rawId.trim()));
            } catch (NumberFormatException e) {
                LOGGER.warn("分组编号格式非法，已跳过，accountId：{}，suiteId：{}", accountId, rawId);
            }
        }
        // 过滤掉已不存在的分组，避免整单保存失败
        if (!targetSuiteIds.isEmpty()) {
            Set<Long> existsSuiteIds = mobileSuiteMapper.selectBatchIds(targetSuiteIds).stream()
                    .map(MobileSuite::getId).collect(Collectors.toSet());
            targetSuiteIds.removeIf(suiteId -> {
                if (existsSuiteIds.contains(suiteId)) {
                    return false;
                }
                LOGGER.warn("分组不存在，已跳过，accountId：{}，suiteId：{}", accountId, suiteId);
                return true;
            });
        }

        // 账号当前的分组归属
        List<AccountSuiteOrg> currentOrgs = this.getMapper().selectList(
                Wrappers.lambdaQuery(AccountSuiteOrg.class).eq(AccountSuiteOrg::getAccountId, accId));
        Set<Long> currentSuiteIds = currentOrgs.stream()
                .map(AccountSuiteOrg::getSuiteId).collect(Collectors.toSet());

        // 清理不再归属的分组关系
        LambdaQueryWrapper<AccountSuiteOrg> obsoleteWrapper = Wrappers.lambdaQuery(AccountSuiteOrg.class)
                .eq(AccountSuiteOrg::getAccountId, accId);
        if (!targetSuiteIds.isEmpty()) {
            obsoleteWrapper.notIn(AccountSuiteOrg::getSuiteId, targetSuiteIds);
        }
        if (this.getMapper().exists(obsoleteWrapper)) {
            this.getMapper().delete(obsoleteWrapper);
        }

        // 补充新增的分组关系
        List<AccountSuiteOrg> toAdd = targetSuiteIds.stream()
                .filter(suiteId -> !currentSuiteIds.contains(suiteId))
                .map(suiteId -> {
                    AccountSuiteOrg org = new AccountSuiteOrg();
                    org.setSuiteId(suiteId);
                    org.setAccountId(accId);
                    return org;
                })
                .collect(Collectors.toList());
        if (!toAdd.isEmpty()) {
            accountSuiteOrgService.saveBatch(toAdd);
        }

        // 刷新受影响分组的成员数量
        Set<Long> affectedSuiteIds = new LinkedHashSet<>(targetSuiteIds);
        currentSuiteIds.stream().filter(suiteId -> !targetSuiteIds.contains(suiteId))
                .forEach(affectedSuiteIds::add);
        affectedSuiteIds.forEach(this::refreshSuiteAmount);
    }

    /**
     * 新建账号分组
     *
     * @param suiteName 分组名称
     * @return 新分组id
     */
    private Long createSuite(String suiteName) {
        MobileSuite suite = new MobileSuite().setSuiteName(suiteName)
                .setSuiteType(SuiteTypeEnum.ACC)
                .setAmount(0);
        mobileSuiteMapper.insert(suite);
        return suite.getId();
    }

    @Override
    // @Transactional(propagation = Propagation.REQUIRED, isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Boolean removeSuiteAccByIds(List<String> suiteIds) {
        this.getMapper().deleteBatchIds(suiteIds);
        this.getMapper().delete(Wrappers.lambdaQuery(AccountSuiteOrg.class).in(AccountSuiteOrg::getSuiteId, suiteIds));
        return Boolean.TRUE;
    }

    @Override
    public BaseMapper<AccountSuiteOrg> getMapper() {
        return accountSuiteOrgMapper;
    }

    @Override
    public IService<AccountSuiteOrg> getService() {
        return accountSuiteOrgService;
    }
}

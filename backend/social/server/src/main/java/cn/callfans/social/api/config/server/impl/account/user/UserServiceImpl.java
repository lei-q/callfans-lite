package cn.callfans.social.api.config.server.impl.account.user;

import cn.callfans.commons.core.domain.entity.SysUsers;
import cn.callfans.commons.utils.bean.PropertyUtils;
import cn.callfans.social.api.config.api.dto.forest.body.SysUser;
import cn.callfans.social.api.config.api.dto.forest.body.SysUserDTO;
import cn.callfans.commons.utils.EmptyUtil;
import cn.callfans.social.api.config.api.dto.user.*;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import cn.callfans.social.api.config.api.repository.AccountSuiteOrgRepository;
import cn.callfans.social.api.config.api.repository.MobileSuiteRepository;
import cn.callfans.social.api.config.api.repository.UserAccountRepository;
import cn.callfans.social.api.config.api.service.account.user.UserService;
import cn.callfans.social.api.config.api.vo.user.AccountListVO;
import cn.callfans.social.api.config.api.vo.user.UserAccountPageVO;
import cn.callfans.social.api.config.api.vo.user.UserListVO;
import cn.callfans.social.api.config.api.vo.user.UserPageVO;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.entities.Account;
import cn.callfans.social.api.config.api.entities.AccountSuiteOrg;
import cn.callfans.social.api.config.api.entities.MobileSuite;
import cn.callfans.social.api.config.api.entities.UserAccount;
import cn.callfans.commons.local.ISysUserService;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import cn.callfans.mobile.api.service.notice.INoticeCenterService;
import cn.callfans.mobile.api.service.notice.param.NoticeReportParam;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.ObjectProvider;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;
import org.springframework.util.CollectionUtils;

import java.util.*;
import java.util.stream.Collectors;


@Service
@DS(DB.CS)

@Slf4j
public class UserServiceImpl implements UserService {

    @Resource
    private AccountRepository accountRepository;

    @Resource
    private AccountSuiteOrgRepository accountSuiteOrgRepository;

    @Resource
    private MobileSuiteRepository mobileSuiteRepository;

    @Resource
    private ISysUserService ssoClient;

    @Resource
    private UserAccountRepository userAccountRepository;

    @Resource
    private ObjectProvider<INoticeCenterService> noticeCenterServiceProvider;

    @Resource
    private MessageSource messageSource;

    /**
     * 查询应用账号分页
     *
     * @param dto 分页查询参数
     * @return 结果
     */
    @Override
    public Page<UserAccountPageVO> findPage(AccountPageDTO dto, HttpServletRequest request) {
        QueryWrapper<Account> queryWrapper = new QueryWrapper<>();
        queryWrapper.lambda()
                // appId
                .eq(EmptyUtil.isNotNullOrEmpty(dto.getAppId()), Account::getAppId, dto.getAppId());

// 修复 EXISTS 子查询的括号问题
        if (StrUtil.isNotBlank(dto.getKeyword())) {
            String keyword = dto.getKeyword();
            queryWrapper.lambda().and(wrapper -> wrapper
                    .like(Account::getAppAccount, keyword)
                    .or()
                    .like(Account::getNickName, keyword)
                    .or()
                    .like(Account::getEmailAddr, keyword)
                    .or()
                    .exists("SELECT 1 FROM social_account_suite_org aso " +
                                    "LEFT JOIN social_mobile_suite ms ON aso.suite_id = ms.id " +
                                    "WHERE aso.account_id = social_account.id AND ms.suite_name LIKE {0}",
                            "%" + keyword + "%")
            );
        }

        queryWrapper.lambda().orderByDesc(Account::getId).orderByDesc(Account::getCreateTime);

        Page<Account> accountPage = new Page<>(dto.getCurrent(), dto.getSize());

        Page<Account> page = accountRepository.getService().page(accountPage, queryWrapper);

        if (ObjectUtil.isEmpty(page.getRecords())) {
            return new Page<>();
        }
        // 查询分组中间表
        List<AccountSuiteOrg> accountSuiteOrgs = accountSuiteOrgRepository.getService().list(new LambdaQueryWrapper<AccountSuiteOrg>()
                .in(AccountSuiteOrg::getAccountId, page.getRecords().stream().map(Account::getId).toList()));
        Map<Long, List<Long>> accountIdToSuiteIdsMap = new HashMap<>();
        if (ObjectUtil.isNotEmpty(accountSuiteOrgs)) {
            // 构建 accountId -> suiteIds 映射（一个账号可属于多个分组）
            accountIdToSuiteIdsMap = accountSuiteOrgs.stream()
                    .collect(Collectors.groupingBy(AccountSuiteOrg::getAccountId,
                            Collectors.mapping(AccountSuiteOrg::getSuiteId, Collectors.toList())));
        }

        List<MobileSuite> suites = mobileSuiteRepository.getService().list();
        Map<Long, String> suiteIdToNameMap = new HashMap<>();
        if (ObjectUtil.isNotEmpty(suites)) {
            // 构建 suiteId -> suiteName 映射
            suiteIdToNameMap = suites.stream()
                    .collect(Collectors.toMap(MobileSuite::getId, MobileSuite::getSuiteName));
        }

        // 获取所有 userIds，用于查询账号所属者信息
        List<String> userIds = page.getRecords().stream()
                .map(Account::getCreatorId)
                .distinct()
                .toList();

        // 查询用户信息
        SysUsers sysUserDTO = new SysUsers();
        sysUserDTO.setUserIds(userIds);
        List<cn.callfans.commons.core.domain.entity.SysUser> ssoUserResponseVo = ssoClient.selectUser(sysUserDTO);
        // 检查返回状态码
        if (ssoUserResponseVo.isEmpty()) {
            log.error("访问 sso 查询用户失败:");
            return new Page<>();
        }
        List<SysUser> data = PropertyUtils.copy(ssoUserResponseVo, SysUser.class);
        // 构建 userId -> userName 映射
        Map<String, String> userIdToUserNameMap = data.stream()
                .collect(Collectors.toMap(
                        user -> String.valueOf(user.getUserId()),
                        SysUser::getUserName
                ));

        // 转换为 VO 并设置 group 和 owner 信息
        Map<Long, List<Long>> finalAccountIdToSuiteIdsMap = accountIdToSuiteIdsMap;
        Map<Long, String> finalSuiteIdToNameMap = suiteIdToNameMap;
        return (Page<UserAccountPageVO>) page.convert(account -> {
            String creatorId = account.getCreatorId();

            UserAccountPageVO vo = UserAccountPageVO.builder()
                    .accountId(String.valueOf(account.getId()))
                    .account(account.getAppAccount())
                    .nickName(account.getNickName())
                    .email(account.getEmailAddr())
                    .userId(creatorId)
                    .isLock(account.getIsLock())
                    .build();

            // 如果创建者ID在返回的用户列表中不存在，设置userId为1（管理员）
            if (StrUtil.isNotBlank(creatorId) && !userIdToUserNameMap.containsKey(creatorId)) {
                vo.setUserId("1"); // 设置为管理员ID
                vo.setOwner("admin"); // 设置所有者为管理员
            } else {
                // 设置 owner 字段（如果 creatorId 存在于用户列表中）
                if (userIdToUserNameMap.containsKey(creatorId)) {
                    vo.setOwner(userIdToUserNameMap.get(creatorId));
                }
            }

            // 设置 group 字段（一个账号可属于多个分组）
            List<Long> suiteIds = finalAccountIdToSuiteIdsMap.get(account.getId());
            if (CollUtil.isNotEmpty(suiteIds)) {
                vo.setGroup(suiteIds.stream()
                        .map(finalSuiteIdToNameMap::get)
                        .filter(Objects::nonNull)
                        .distinct()
                        .toList());
            }

            return vo;
        });
    }



    /**
     * 查询用户分页
     *
     * @param dto 分页查询参数
     * @return 结果
     */
    @Override
    public Page<UserPageVO> findUserPage(UserPageDTO dto, HttpServletRequest request) {
        SysUsers sysUser = new SysUsers();
        if (ObjectUtil.isNotEmpty(dto.getKeyword())) {
            sysUser.setKeyword(dto.getKeyword());
        }

    // 查询用户信息
        List<cn.callfans.commons.core.domain.entity.SysUser> ssoUserResponseVo = ssoClient.selectUser(sysUser);
        // 检查返回状态码
        if (ssoUserResponseVo.isEmpty()) {
            log.error("访问 sso 查询用户失败");
            return new Page<>();
        }

        // 转换数据
        List<UserPageVO> userPageVOList = new ArrayList<>();
        for (cn.callfans.commons.core.domain.entity.SysUser user : ssoUserResponseVo) {
            UserPageVO userPageVO = new UserPageVO();
            userPageVO.setUserId(user.getUserId().toString());
            userPageVO.setUserName(user.getUserName());
            userPageVO.setNickName(user.getNickName());
            userPageVO.setStatus(user.getStatus());
            userPageVOList.add(userPageVO);
        }

        // 构建分页结果
        Page<UserPageVO> page = new Page<>(dto.getCurrent(), dto.getSize());
        page.setRecords(userPageVOList);
        page.setTotal(userPageVOList.size());

        return page;
    }


    private String getToken(HttpServletRequest request) {
        // 优先从请求头中获取Token
        String token = request.getHeader("Authorization");
        if (token != null && !token.isEmpty()) {
            return token;
        }
        return null;
    }

    /**
     * 账号绑定用户（会先删除原有绑定，再重新绑定）
     *
     * @param dto     绑定参数
     * @param request 请求
     */
    @Override
    public void bandAccount(AccountBandUserDTO dto, HttpServletRequest request) {
        if ("1".equals(dto.getBindDirection())) {
            // 当 accountIds 为空时，根据 delIds 删除指定的账号绑定关系
            if (CollUtil.isEmpty(dto.getAccountIds())) {
                // 如果 delIds 不为空，则只删除指定账号的绑定关系
                if (CollUtil.isNotEmpty(dto.getDelIds())) {
                    Set<Long> delAccountIds = dto.getDelIds().stream()
                            .map(Long::valueOf)
                            .collect(Collectors.toSet());

                    userAccountRepository.getService().remove(new LambdaQueryWrapper<UserAccount>()
                            .eq(UserAccount::getAppId, dto.getAppId())
                            .in(UserAccount::getUserId, dto.getUserIds())
                            .in(UserAccount::getAccountId, delAccountIds));
                } else {
                    // 如果 delIds 也为空，则删除所有绑定关系
                    userAccountRepository.getService().remove(new LambdaQueryWrapper<UserAccount>()
                            .eq(UserAccount::getAppId, dto.getAppId())
                            .in(UserAccount::getUserId, dto.getUserIds()));
                }
                return;
            }
        }

        // 查询账号信息 (增加appId过滤)
        List<Account> accounts = accountRepository.getService().list(
                new LambdaQueryWrapper<Account>()
                        .in(Account::getId, dto.getAccountIds())
                        .eq(Account::getAppId, dto.getAppId())
        );

        if (CollUtil.isEmpty(accounts)) {
            String message = messageSource.getMessage("user.service.account.not.found",
                    null, "当前应用下未找到相关账号", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        // 查询用户信息（转Long类型）
        List<Long> userIdsLong = dto.getUserIds().stream()
                .map(Long::valueOf)
                .collect(Collectors.toList());

        SysUserDTO sysUserDTO = new SysUserDTO();
//        sysUserDTO.setUserIds(dto.getUserIds());
//        SsoUserResponseVo<SysUser> ssoUserResponseVo = ssoClient.selectUserPage(sysUserDTO, getToken(request));
        List<cn.callfans.commons.core.domain.entity.SysUser> sysUsers = ssoClient.selectUser(new SysUsers());
        if (CollUtil.isEmpty(sysUsers)) {
            log.error("查询用户失败");
            throw new BusinessException("用户查询失败");
        }

        // 构建用户映射表（ID->用户信息）
        Map<Long, cn.callfans.commons.core.domain.entity.SysUser> userMap = sysUsers.stream()
                .collect(Collectors.toMap(
                        u -> Long.valueOf(u.getUserId()),
                        u -> u
                ));

        // 根据绑定类型处理
        if ("1".equals(dto.getBindDirection())) {
            // 用户分配账号模式
            processUserAssignAccount(dto, accounts, userIdsLong, userMap);
        } else if ("0".equals(dto.getBindDirection())) {
            // 账号分配用户模式
            processAccountAssignUser(dto, accounts, userIdsLong, userMap);
        } else {
            String message = messageSource.getMessage("user.service.unknown.binding.type",
                    null, "未知的绑定类型", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
    }

    // 用户分配账号处理
    // 用户分配账号处理
    private void processUserAssignAccount(AccountBandUserDTO dto, List<Account> accounts,
                                          List<Long> userIds, Map<Long, cn.callfans.commons.core.domain.entity.SysUser> userMap) {
        Map<Long, Set<Long>> accountToSkipUsers = new HashMap<>();

        for (Account acc : accounts) {
            String creatorIdStr = acc.getCreatorId();
            if (StrUtil.isNotBlank(creatorIdStr)) {
                Long creatorId = Long.valueOf(creatorIdStr);
                if (userIds.contains(creatorId)) {
                    // 记录哪些账号不应该绑定给创建者
                    accountToSkipUsers.computeIfAbsent(acc.getId(), k -> new HashSet<>()).add(creatorId);
                    log.warn("账号 {} 的创建者 {} 不应再绑定给自己", acc.getId(), creatorId);
                }
            }
        }

        // 提取有效账号ID（用于新增绑定时的校验）
        Set<Long> validAccountIds = accounts.stream()
                .map(Account::getId)
                .collect(Collectors.toSet());

        // 查询当前用户（userIds）在当前应用下的现有绑定关系
        // 只查询需要操作的用户（userIds）的绑定，不混入delIds（账号ID）
        List<UserAccount> currentBindings = userAccountRepository.getService()
                .list(new LambdaQueryWrapper<UserAccount>()
                        .in(UserAccount::getUserId, userIds)  // 只查指定用户的绑定
                        .apply("account_id IN (SELECT id FROM social_account WHERE app_id = {0})", dto.getAppId())
                );

        // 标记需要保留的绑定（用于新增时去重）
        Set<String> preserveKeys = new HashSet<>();
        for (UserAccount ua : currentBindings) {
            if (validAccountIds.contains(ua.getAccountId())) {
                preserveKeys.add(ua.getUserId() + "_" + ua.getAccountId());
            }
        }

        // 准备新绑定数据（原有逻辑保留）
        List<UserAccount> newBindings = new ArrayList<>();
        for (Long userId : userIds) {
            for (Account acc : accounts) {
                // 跳过创建者绑定自己的账号
                if (accountToSkipUsers.containsKey(acc.getId()) && accountToSkipUsers.get(acc.getId()).contains(userId)) {
                    continue;
                }

                String bindingKey = userId + "_" + acc.getId();
                if (preserveKeys.contains(bindingKey)) continue; // 跳过已有绑定

                UserAccount ua = new UserAccount();
                ua.setUserId(userId);
                ua.setAccountId(acc.getId());
                ua.setAccountName(acc.getAppAccount());
                ua.setAppId(dto.getAppId());
                cn.callfans.commons.core.domain.entity.SysUser user = userMap.get(userId);
                if (user != null) {
                    ua.setUserName(user.getUserName());
                    ua.setNickName(user.getNickName());
                }
                newBindings.add(ua);
            }
        }

        // 修复删除逻辑：只删除【指定用户（userIds）】与【指定账号（delIds）】的绑定
        List<Long> bindingIdsToRemove = new ArrayList<>();
        Set<Long> delIdsSet = Optional.ofNullable(dto.getDelIds())
                .orElse(Collections.emptyList())
                .stream()
                .map(Long::valueOf)
                .collect(Collectors.toSet());

        if (!delIdsSet.isEmpty() && !userIds.isEmpty()) {
            bindingIdsToRemove = currentBindings.stream()
                    // 条件1：账号是要删除的（delIdsSet中的账号）
                    .filter(binding -> delIdsSet.contains(binding.getAccountId()))
                    // 条件2：用户是指定的（userIds中的用户）
                    .filter(binding -> userIds.contains(binding.getUserId()))
                    .map(UserAccount::getId)
                    .collect(Collectors.toList());
        }

        // 执行删除
        if (!bindingIdsToRemove.isEmpty()) {
            userAccountRepository.getService().removeByIds(bindingIdsToRemove);
            log.info("用户 {} 已删除与账号 {} 的 {} 个绑定",
                    userIds, delIdsSet, bindingIdsToRemove.size());
        }

        // 执行新增绑定
        if (!newBindings.isEmpty()) {
            userAccountRepository.getService().saveBatch(newBindings);
            log.info("已为用户 {} 添加 {} 个新绑定", userIds, newBindings.size());
        }

        // N7 分配/收回按人合并通知
        Map<Long, Integer> addedByUser = newBindings.stream()
                .collect(Collectors.groupingBy(UserAccount::getUserId,
                        Collectors.summingInt(x -> 1)));
        java.util.Set<Long> removedIds = new java.util.HashSet<>(bindingIdsToRemove);
        Map<Long, Integer> removedByUser = currentBindings.stream()
                .filter(b -> removedIds.contains(b.getId()))
                .collect(Collectors.groupingBy(UserAccount::getUserId,
                        Collectors.summingInt(x -> 1)));
        reportOwnershipChanges(addedByUser, removedByUser);
    }

    private void reportOwnershipChanges(Map<Long, Integer> added, Map<Long, Integer> removed) {
        String operationId = java.util.UUID.randomUUID().toString();
        java.util.Set<Long> users = new java.util.HashSet<>();
        users.addAll(added.keySet());
        users.addAll(removed.keySet());
        for (Long userId : users) {
            int add = added.getOrDefault(userId, 0);
            int del = removed.getOrDefault(userId, 0);
            if (add == 0 && del == 0) continue;
            try {
                NoticeReportParam param = new NoticeReportParam();
                param.setEventId("n7-user-" + operationId + "-" + userId);
                param.setNoticeType("N7");
                param.setPhase("open");
                boolean gained = add > 0;
                param.setStage(gained ? 3 : 2);
                param.setLevel(gained ? "AMBER" : "NEUTRAL");
                param.setTitle(gained
                        ? (del > 0 ? "账号归属已变更" : "收到新分配账号")
                        : "账号已被收回");
                param.setImpactText("分配 " + add + " 个，收回 " + del + " 个");
                param.setActionText(gained ? "查看账号" : "查看变更");
                param.setBizType("user");
                param.setBizId(String.valueOf(userId));
                param.setAggregationKey("N7:user:" + operationId + ":" + userId);
                param.setReasonCode(gained ? "ASSET_ASSIGNED" : "ASSET_REVOKED");
                param.setBizLink("/Account");
                param.setBadge(gained);
                param.setTargetUserIds(List.of(String.valueOf(userId)));
                noticeCenterServiceProvider.getObject().report(param);
            } catch (Exception e) {
                log.warn("N7 归属通知失败, userId={}", userId, e);
            }
        }
    }


    /**
     * 账号分配用户处理（先清除原有绑定，再重新绑定）
     */
    private void processAccountAssignUser(AccountBandUserDTO dto, List<Account> accounts, List<Long> userIds, Map<Long, cn.callfans.commons.core.domain.entity.SysUser> userMap) {
        for (Account acc : accounts) {
            Long creatorId = null;
            if (StrUtil.isNotBlank(acc.getCreatorId())) {
                creatorId = Long.valueOf(acc.getCreatorId());
            }

            List<UserAccount> existingBindings = userAccountRepository.getService().list(
                    new LambdaQueryWrapper<UserAccount>()
                            .eq(UserAccount::getAccountId, acc.getId())
                            .eq(UserAccount::getAppId, dto.getAppId())
            );

            Set<Long> usersToKeep = new HashSet<>(userIds);
            if (creatorId != null) {
                usersToKeep.add(creatorId); // 保留创建者
            }

            // 处理 delIds：将它们从 usersToKeep 中移除，并加入删除列表
            Set<Long> delUserIds = Optional.ofNullable(dto.getDelIds()).orElse(Collections.emptyList()).stream()
                    .map(Long::valueOf)
                    .collect(Collectors.toSet());

            // 需要删除的绑定：包含在 delIds 中的用户
            List<Long> bindingIdsToRemove = existingBindings.stream()
                    .filter(binding -> delUserIds.contains(binding.getUserId()))
                    .map(UserAccount::getId)
                    .collect(Collectors.toList());

            // 需要添加的新绑定：仅保留未被删除的用户
            List<UserAccount> bindingsToAdd = new ArrayList<>();
            Set<Long> existingUserIds = existingBindings.stream()
                    .map(UserAccount::getUserId)
                    .collect(Collectors.toSet());

            for (Long userId : usersToKeep) {
                if (!existingUserIds.contains(userId)) {
                    UserAccount ua = new UserAccount();
                    ua.setAccountId(acc.getId());
                    ua.setUserId(userId);
                    ua.setAccountName(acc.getAppAccount());
                    ua.setAppId(dto.getAppId());

                    cn.callfans.commons.core.domain.entity.SysUser user = userMap.get(userId);
                    if (user != null) {
                        ua.setUserName(user.getUserName());
                        ua.setNickName(user.getNickName());
                    } else {
                        log.warn("用户信息缺失: {}", userId);
                    }
                    bindingsToAdd.add(ua);
                }
            }

            // 执行删除
            if (!bindingIdsToRemove.isEmpty()) {
                userAccountRepository.getService().removeByIds(bindingIdsToRemove);
                log.info("账号 {} 已移除 {} 个无效绑定", acc.getId(), bindingIdsToRemove.size());
            }

            // 执行新增
            if (!bindingsToAdd.isEmpty()) {
                userAccountRepository.getService().saveBatch(bindingsToAdd);
                log.info("账号 {} 已添加 {} 个新绑定", acc.getId(), bindingsToAdd.size());
            }
        }
    }



    /**
     * 根据账号ID查询用户，并返回交集用户数据
     *
     * @param dto 查询参数
     * @return 用户列表（仅包含交集用户）
     */
    @Override
    public List<UserListVO> selectUsersByAccountIds(UserListDTO dto, HttpServletRequest request) {
        // 查询账号
        List<Account> accounts = accountRepository.getService().list(
                new LambdaQueryWrapper<Account>().in(Account::getId, dto.getAccountIds())
        );
        if (ObjectUtil.isEmpty(accounts)) {
            return new ArrayList<>();
        }
        SysUsers sysUserDTO = new SysUsers();
        sysUserDTO.setUserIds(accounts.stream().map(Account::getCreatorId).collect(Collectors.toList()));
        List<cn.callfans.commons.core.domain.entity.SysUser> sysUsers = ssoClient.selectUser(sysUserDTO);

        if (sysUsers.isEmpty()) {
            return Collections.emptyList();
        }
        // 构建 creatorId 到用户名的映射
//        List<SysUser> sysUsers = users.getData();
        Map<String, String> userIdToUserInfoMap = sysUsers.stream()
                .collect(Collectors.toMap(
                        user -> String.valueOf(user.getUserId()),
                        cn.callfans.commons.core.domain.entity.SysUser::getUserName));
        // 每个账号对应的用户列表（含创建者）
        Map<Long, Set<UserAccount>> accountIdToUsersMap = new HashMap<>();

        for (Account account : accounts) {
            Long accountId = account.getId();

            // 查询账号绑定的用户
            List<UserAccount> boundUsers = userAccountRepository.getService().list(
                    new LambdaQueryWrapper<UserAccount>()
                            .eq(UserAccount::getAccountId, accountId)
            );

            // 创建者信息
            String creatorId = account.getCreatorId();
            UserAccount creatorUserAccount = null;

            if (StrUtil.isNotBlank(creatorId)) {
                creatorUserAccount = new UserAccount();
                creatorUserAccount.setUserId(Long.valueOf(creatorId));

                if (userIdToUserInfoMap.containsKey(creatorId)) {
                    cn.callfans.commons.core.domain.entity.SysUser sysUser = sysUsers.stream()
                            .filter(user -> String.valueOf(user.getUserId()).equals(creatorId))
                            .findFirst()
                            .orElse(null);

                    if (sysUser != null) {
                        creatorUserAccount.setUserName(sysUser.getUserName());
                        creatorUserAccount.setNickName(sysUser.getNickName());
                    }
                }

                creatorUserAccount.setAccountId(accountId);
                creatorUserAccount.setAccountName(account.getAppAccount());
            }

            Set<UserAccount> userSet = new HashSet<>(boundUsers);
            if (creatorUserAccount != null) {
                userSet.add(creatorUserAccount);
            }

            accountIdToUsersMap.put(accountId, userSet);
        }


        // 取所有账号用户列表中的 userId 交集
        Set<Long> commonUserIds = null;

        for (Set<UserAccount> userList : accountIdToUsersMap.values()) {
            Set<Long> userIds = userList.stream()
                    .map(UserAccount::getUserId)
                    .collect(Collectors.toSet());

            if (commonUserIds == null) {
                commonUserIds = new HashSet<>(userIds);
            } else {
                commonUserIds.retainAll(userIds); // 取交集
            }
        }

        // 添加管理员用户（ID为1）到结果中，因为管理员默认拥有所有账号
        Long adminUserId = 1L;
        if (commonUserIds == null) {
            commonUserIds = new HashSet<>();
        }
        commonUserIds.add(adminUserId);

        // 收集交集用户的 UserListVO
        Set<Long> finalCommonUserIds = commonUserIds;
        List<UserAccount> allUserAccounts = accountIdToUsersMap.values().stream()
                .flatMap(Set::stream)
                .filter(ua -> finalCommonUserIds.contains(ua.getUserId()))
                .distinct()
                .toList();

        // 构建结果列表
        List<UserListVO> result = allUserAccounts.stream()
                .map(ua -> {
                    UserListVO vo = new UserListVO();
                    vo.setUserId(String.valueOf(ua.getUserId()));
                    vo.setUserName(ua.getUserName());
                    vo.setNickName(ua.getNickName());
                    return vo;
                })
                .distinct()
                .collect(Collectors.toList());

        // 确保管理员用户信息存在于结果中
        boolean hasAdmin = result.stream()
                .anyMatch(vo -> "1".equals(vo.getUserId()));

        if (!hasAdmin) {
            // 如果结果中没有管理员，则手动添加管理员信息
            UserListVO adminVO = new UserListVO();
            adminVO.setUserId("1");
            adminVO.setUserName("admin");
            adminVO.setNickName("管理员");
            result.add(adminVO);
        }

        return result;
    }


    /**
     * 根据用户ID查询账号
     *
     * @param dto 查询参数
     * @return 账号列表（返回所有用户的共同账号）
     */
    @Override
    public List<AccountListVO> selectAccountsByUserIds(AccountListDTO dto, HttpServletRequest request) {
        // 1. 获取用户信息
        SysUsers sysUserDTO = new SysUsers();
        List<cn.callfans.commons.core.domain.entity.SysUser> sysUsers = ssoClient.selectUser(sysUserDTO);

        if (sysUsers.isEmpty()) {
            return Collections.emptyList();
        }

//        List<SysUser> sysUsers = ssoResponse.getData();

        // 2. 构建用户ID到用户名的映射
        Map<String, String> userIdToUserNameMap = sysUsers.stream()
                .collect(Collectors.toMap(
                        user -> String.valueOf(user.getUserId()),
                        cn.callfans.commons.core.domain.entity.SysUser::getUserName
                ));

        Set<Long> commonAccountIds = new HashSet<>();

        // 获取用户ID列表
        List<Long> userIds = dto.getUserIds().stream()
                .map(Long::valueOf)
                .toList();

        // 判断是否包含管理员用户
        boolean hasAdmin = userIds.contains(1L);

        if (hasAdmin) {
            // 包含管理员的情况：管理员拥有所有账号，所以只需计算其他用户的交集
            List<Long> nonAdminUserIds = userIds.stream()
                    .filter(id -> !id.equals(1L))
                    .collect(Collectors.toList());

            if (nonAdminUserIds.isEmpty()) {
                // 只有管理员用户，返回所有账号
                List<Account> allAccounts = accountRepository.getService().list(
                        new LambdaQueryWrapper<Account>()
                                .eq(Account::getAppId, dto.getAppId())
                );

                commonAccountIds.addAll(allAccounts.stream()
                        .map(Account::getId)
                        .collect(Collectors.toSet()));
            } else {
                // 包含管理员和其他用户，计算其他用户的交集
                Map<Long, Set<Long>> userToAccountIds = new HashMap<>();

                for (Long userId : nonAdminUserIds) {
                    Set<Long> accountIds = new HashSet<>();

                    // 用户绑定的账号
                    List<UserAccount> boundAccounts = userAccountRepository.getService().list(
                            new LambdaQueryWrapper<UserAccount>()
                                    .eq(UserAccount::getUserId, userId)
                    );
                    accountIds.addAll(boundAccounts.stream()
                            .map(UserAccount::getAccountId)
                            .collect(Collectors.toSet()));

                    // 用户创建的账号
                    List<Account> createdAccounts = accountRepository.getService().list(
                            new LambdaQueryWrapper<Account>()
                                    .eq(Account::getCreatorId, String.valueOf(userId))
                    );
                    accountIds.addAll(createdAccounts.stream()
                            .map(Account::getId)
                            .collect(Collectors.toSet()));

                    userToAccountIds.put(userId, accountIds);
                }

                // 取所有非管理员用户的账号交集
                for (Set<Long> accountIds : userToAccountIds.values()) {
                    if (accountIds.isEmpty()) {
                        return Collections.emptyList();
                    }

                    if (commonAccountIds.isEmpty()) {
                        commonAccountIds.addAll(accountIds);
                    } else {
                        commonAccountIds.retainAll(accountIds); // 取交集
                    }
                }
            }
        } else {
            // 不包含管理员，按原有逻辑取交集
            // 3. 获取每个用户的账号列表（绑定 + 创建）
            // 存储每个用户的账号集合（绑定 + 创建）
            Map<Long, Set<Long>> userToAccountIds = new HashMap<>();

            for (Long userId : userIds) {
                Set<Long> accountIds = new HashSet<>();

                // 用户绑定的账号
                List<UserAccount> boundAccounts = userAccountRepository.getService().list(
                        new LambdaQueryWrapper<UserAccount>()
                                .eq(UserAccount::getUserId, userId)
                );
                accountIds.addAll(boundAccounts.stream()
                        .map(UserAccount::getAccountId)
                        .collect(Collectors.toSet()));

                // 用户创建的账号
                List<Account> createdAccounts = accountRepository.getService().list(
                        new LambdaQueryWrapper<Account>()
                                .eq(Account::getCreatorId, String.valueOf(userId))
                );
                accountIds.addAll(createdAccounts.stream()
                        .map(Account::getId)
                        .collect(Collectors.toSet()));

                userToAccountIds.put(userId, accountIds);
            }

            // 取所有用户的账号交集
            for (Set<Long> accountIds : userToAccountIds.values()) {
                if (accountIds.isEmpty()) {
                    return Collections.emptyList();
                }

                if (commonAccountIds.isEmpty()) {
                    commonAccountIds.addAll(accountIds);
                } else {
                    commonAccountIds.retainAll(accountIds); // 取交集
                }
            }
        }

        if (commonAccountIds.isEmpty()) {
            return Collections.emptyList();
        }

        // 查询共有账号的详细信息
        List<Account> commonAccounts = accountRepository.getService().list(
                new LambdaQueryWrapper<Account>()
                        .in(Account::getId, commonAccountIds)
                        .eq(Account::getAppId, dto.getAppId())
        );

        if (CollectionUtils.isEmpty(commonAccounts)) {
            return Collections.emptyList();
        }

        // 查询账号的分组信息
        List<Long> accountIds = commonAccounts.stream()
                .map(Account::getId)
                .collect(Collectors.toList());

        List<AccountSuiteOrg> accountSuiteOrgs = accountSuiteOrgRepository.getService().list(
                new LambdaQueryWrapper<AccountSuiteOrg>()
                        .in(AccountSuiteOrg::getAccountId, accountIds)
        );

        // 构建 accountId -> suiteIds 映射（一个账号可属于多个分组）
        Map<Long, List<Long>> accountIdToSuiteIdsMap = accountSuiteOrgs.stream()
                .collect(Collectors.groupingBy(
                        AccountSuiteOrg::getAccountId,
                        Collectors.mapping(AccountSuiteOrg::getSuiteId, Collectors.toList())
                ));

        // 查询分组名称
        List<Long> suiteIds = accountIdToSuiteIdsMap.values().stream()
                .flatMap(List::stream)
                .distinct()
                .collect(Collectors.toList());

        Map<Long, String> suiteIdToNameMap;
        if (!suiteIds.isEmpty()) {
            suiteIdToNameMap = mobileSuiteRepository.getService().listByIds(suiteIds).stream()
                    .collect(Collectors.toMap(
                            MobileSuite::getId,
                            MobileSuite::getSuiteName
                    ));
        } else {
            suiteIdToNameMap = Collections.emptyMap();
        }

        // 组装结果
        return commonAccounts.stream()
                .map(account -> {
                    AccountListVO vo = new AccountListVO();
                    vo.setAccountId(String.valueOf(account.getId()));
                    vo.setAccount(account.getAppAccount());
                    vo.setNickname(account.getNickName());
                    vo.setEmail(account.getEmailAddr());

                    // 设置 group 字段（一个账号可属于多个分组）
                    List<Long> accSuiteIds = accountIdToSuiteIdsMap.get(account.getId());
                    if (CollUtil.isNotEmpty(accSuiteIds)) {
                        vo.setGroup(accSuiteIds.stream()
                                .map(suiteIdToNameMap::get)
                                .filter(Objects::nonNull)
                                .distinct()
                                .toList());
                    }

                    // 设置 owner 字段
                    String creatorId = account.getCreatorId();
                    if (userIdToUserNameMap.containsKey(creatorId)) {
                        vo.setOwner(userIdToUserNameMap.get(creatorId));
                    }

                    return vo;
                })
                .toList();
    }

}

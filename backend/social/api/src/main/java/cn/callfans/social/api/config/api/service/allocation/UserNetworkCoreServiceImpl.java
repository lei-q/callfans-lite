package cn.callfans.social.api.config.api.service.allocation;

import cn.callfans.commons.core.domain.entity.SysUser;
import cn.callfans.commons.core.domain.entity.SysUsers;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.utils.SecurityUtils;
import cn.callfans.social.api.config.api.dto.allocation.AllocationNetworkDTO;
import cn.callfans.social.api.config.api.dto.allocation.NetworkUserDTO;
import cn.callfans.social.api.config.api.dto.allocation.UserContainerDTO;
import cn.callfans.social.api.config.api.dto.allocation.UserNetworkPageDTO;
import cn.callfans.social.api.config.api.dto.forest.body.SysUserDTO;
import cn.callfans.social.api.config.api.entities.*;
import cn.callfans.social.api.config.api.repository.*;
import cn.callfans.social.api.config.api.vo.allocation.ContainerUserVO;
import cn.callfans.social.api.config.api.vo.allocation.NetworkVO;
import cn.callfans.social.api.config.api.vo.allocation.UserInfoVO;
import cn.callfans.commons.local.ISysUserService;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

@Service
@Slf4j
public class UserNetworkCoreServiceImpl implements UserNetworkCoreService {

    @Resource
    private UserNetworkRepository userNetworkRepository;

    @Resource
    private ISysUserService userService;

    @Resource
    private MobileNetworkRepository mobileNetworkRepository;

    @Resource
    private MobileSuiteRepository mobileSuiteRepository;

    @Resource
    private ProxySuiteRepository proxySuiteRepository;

    @Resource
    private AccountRepository accountRepository;

    @Resource
    private MobileNetworkAssRepository mobileNetworkAssociationRepository;

    /**
     * 网络分配分页
     *
     * @param dto 参数
     * @return 分页数据
     */
    @Override
    public Page<NetworkVO> page(UserNetworkPageDTO dto) {
        QueryWrapper<MobileNetwork> queryWrapper = new QueryWrapper<>();

        Long userId = SecurityUtils.getUserId();
        if (!SecurityUtils.isAdmin(userId)) {
            List<Long> assignedNetworkIds = userNetworkRepository.getService().list(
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
            allowedNetworkIds.addAll(assignedNetworkIds);
            allowedNetworkIds.addAll(createdNetworkIds);

            if (allowedNetworkIds.isEmpty()) {
                queryWrapper.apply("1 = 0");
            } else {
                queryWrapper.lambda().in(MobileNetwork::getId, allowedNetworkIds);
            }
        }

        if (StrUtil.isNotBlank(dto.getCondition())) {
            String condition = dto.getCondition();

            Set<Long> matchedNetworkIds = new HashSet<>();

            // 1. 根据用户名称/昵称查询匹配的用户
            try {
                SysUsers sysUsersParam = new SysUsers();
                sysUsersParam.setKeyword(condition);
                List<SysUser> matchedUsers = userService.selectUser(sysUsersParam);
                if (CollUtil.isNotEmpty(matchedUsers)) {
                    List<Long> matchedUserIds = matchedUsers.stream()
                            .map(SysUser::getUserId)
                            .toList();
                    List<String> matchedUserIdsStr = matchedUsers.stream()
                            .map(u -> String.valueOf(u.getUserId()))
                            .toList();

                    // 2. 查询 social_user_network 中分配给这些用户的网络
                    List<UserNetwork> assignedNetworks = userNetworkRepository.getService().list(
                            new LambdaQueryWrapper<UserNetwork>()
                                    .in(UserNetwork::getUserId, matchedUserIds)
                    );
                    matchedNetworkIds.addAll(assignedNetworks.stream()
                            .map(UserNetwork::getNetworkId).toList());

                    // 3. 查询 social_mobile_network 中 creator_id 匹配的网络
                    List<MobileNetwork> createdNetworks = mobileNetworkRepository.getService().list(
                            new LambdaQueryWrapper<MobileNetwork>()
                                    .in(MobileNetwork::getCreatorId, matchedUserIdsStr)
                    );
                    matchedNetworkIds.addAll(createdNetworks.stream()
                            .map(MobileNetwork::getId).toList());
                }
            } catch (Exception e) {
                log.error("根据用户名称/昵称查询用户失败: {}", e.getMessage());
            }

            // 4. 根据套件名称查询匹配的网络
            try {
                List<MobileSuite> matchedSuites = mobileSuiteRepository.getService().list(
                        new LambdaQueryWrapper<MobileSuite>()
                                .like(MobileSuite::getSuiteName, condition)
                );
                if (CollUtil.isNotEmpty(matchedSuites)) {
                    List<Long> matchedSuiteIds = matchedSuites.stream()
                            .map(MobileSuite::getId).toList();
                    List<ProxySuite> proxySuites = proxySuiteRepository.getService().list(
                            new LambdaQueryWrapper<ProxySuite>()
                                    .in(ProxySuite::getSuiteId, matchedSuiteIds)
                    );
                    matchedNetworkIds.addAll(proxySuites.stream()
                            .map(ProxySuite::getProxyId).toList());
                }
            } catch (Exception e) {
                log.error("根据套件名称查询网络失败: {}", e.getMessage());
            }

            queryWrapper.lambda().and(wrapper -> {
                wrapper.like(MobileNetwork::getIp, condition)
                        .or()
                        .like(MobileNetwork::getArea, condition)
                        .or()
                        .like(MobileNetwork::getRemark, condition)
                        .or()
                        .like(MobileNetwork::getNetworkLink, condition);

                if (CollUtil.isNotEmpty(matchedNetworkIds)) {
                    wrapper.or()
                            .in(MobileNetwork::getId, matchedNetworkIds);
                }
            });
        }

        queryWrapper.lambda().orderByDesc(MobileNetwork::getId);

        Page<MobileNetwork> networkPage = new Page<>(dto.getCurrent(), dto.getSize());
        Page<MobileNetwork> page = mobileNetworkRepository.getService().page(networkPage, queryWrapper);

        if (ObjectUtil.isEmpty(page.getRecords())) {
            return new Page<>();
        }

        List<Long> networkIds = page.getRecords().stream()
                .map(MobileNetwork::getId)
                .toList();

        Map<Long, List<ProxySuite>> proxySuiteMap = new HashMap<>();
        if (CollUtil.isNotEmpty(networkIds)) {
            List<ProxySuite> proxySuites = proxySuiteRepository.getService().list(
                    new LambdaQueryWrapper<ProxySuite>()
                            .in(ProxySuite::getProxyId, networkIds)
            );
            proxySuiteMap = proxySuites.stream()
                    .collect(Collectors.groupingBy(ProxySuite::getProxyId));
        }

        Set<Long> suiteIds = proxySuiteMap.values().stream()
                .flatMap(List::stream)
                .map(ProxySuite::getSuiteId)
                .collect(Collectors.toSet());

        Map<Long, MobileSuite> suiteMap = new HashMap<>();
        if (ObjectUtil.isNotEmpty(suiteIds)) {
            List<MobileSuite> suites = mobileSuiteRepository.getService()
                    .list(new LambdaQueryWrapper<MobileSuite>()
                            .in(MobileSuite::getId, suiteIds));
            suiteMap = suites.stream()
                    .collect(Collectors.toMap(MobileSuite::getId, s -> s));
        }

        List<UserNetwork> userNetworks = userNetworkRepository.getService().list(
                new LambdaQueryWrapper<UserNetwork>()
                        .in(UserNetwork::getNetworkId, networkIds)
        );

        Map<Long, List<UserNetwork>> networkUserMap = userNetworks.stream()
                .collect(Collectors.groupingBy(UserNetwork::getNetworkId));

        Map<Long, String> networkCreatorMap = page.getRecords().stream()
                .filter(network -> network.getCreatorId() != null)
                .collect(Collectors.toMap(MobileNetwork::getId, network -> String.valueOf(network.getCreatorId()), (v1, v2) -> v1));


        List<String> userIds = userNetworks.stream()
                .map(UserNetwork::getUserId)
                .filter(Objects::nonNull)
                .map(String::valueOf)
                .distinct()
                .toList();

        List<String> creatorIds = networkCreatorMap.values().stream()
                .map(String::valueOf)
                .distinct()
                .toList();

        Set<String> allUserIds = new HashSet<>(userIds);
        allUserIds.addAll(creatorIds);

        Map<String, String> userIdToUserNameMap = new HashMap<>();
        Map<String, String> userIdToNickNameMap = new HashMap<>();
        Map<String, String> userIdToStatusMap = new HashMap<>();
        if (CollUtil.isNotEmpty(allUserIds)) {
            try {
                SysUsers sysUsers = new SysUsers();
                sysUsers.setUserIds(new ArrayList<>(allUserIds));
                List<SysUser> sysUserList = userService.selectUser(sysUsers);
//                SsoUserResponseVo ssoUserResponseVo = ssoClient.selectUserPage(sysUserDTO, SecurityUtils.getLoginUser().getToken());
                if (ObjectUtil.isNotEmpty(sysUserList)) {
//                    List<SysUser> data = ssoUserResponseVo.getData();
//                    if (CollUtil.isNotEmpty(data)) {
                        userIdToUserNameMap = sysUserList.stream()
                                .collect(Collectors.toMap(
                                        user -> String.valueOf(user.getUserId()),
                                        SysUser::getUserName,
                                        (v1, v2) -> v1
                                ));
                        userIdToNickNameMap = sysUserList.stream()
                                .collect(Collectors.toMap(
                                        user -> String.valueOf(user.getUserId()),
                                        SysUser::getNickName,
                                        (v1, v2) -> v1
                                ));
                        userIdToStatusMap = sysUserList.stream()
                                .collect(Collectors.toMap(
                                        user -> String.valueOf(user.getUserId()),
                                        SysUser::getStatus,
                                        (v1, v2) -> v1
                                ));
//                    }
                }
            } catch (Exception e) {
                log.error("访问 sso 查询用户失败: {}", e.getMessage());
            }
        }

        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

        Page<NetworkVO> resultPage = new Page<>();
        resultPage.setCurrent(page.getCurrent());
        resultPage.setSize(page.getSize());
        resultPage.setTotal(page.getTotal());
        Map<Long, List<ProxySuite>> finalProxySuiteMap = proxySuiteMap;
        Map<Long, MobileSuite> finalSuiteMap = suiteMap;
        Map<Long, List<UserNetwork>> finalNetworkUserMap = networkUserMap;
        Map<Long, String> finalNetworkCreatorMap = networkCreatorMap;
        Map<String, String> finalUserIdToUserNameMap = userIdToUserNameMap;
        Map<String, String> finalUserIdToNickNameMap = userIdToNickNameMap;
        Map<String, String> finalUserIdToStatusMap = userIdToStatusMap;
        List<NetworkVO> voList = page.getRecords().stream().map(network -> {
            NetworkVO vo = new NetworkVO();

            vo.setArea(network.getArea());
            vo.setIp(network.getIp());
            vo.setNetworkLink(network.getNetworkLink());
            vo.setExpirationTime(network.getExpirationTime() != null
                    ? network.getExpirationTime().format(formatter) : null);
            vo.setRemark(network.getRemark());
            vo.setNetworkId(String.valueOf(network.getId()));
            vo.setOwner(finalUserIdToUserNameMap.getOrDefault(finalNetworkCreatorMap.get(network.getId()), network.getCreatorId()));

            fillSuiteInfo(vo, finalProxySuiteMap.get(network.getId()), finalSuiteMap);

            List<UserNetwork> networkUsers = finalNetworkUserMap.get(network.getId());
            List<UserInfoVO> userInfos = new ArrayList<>();

            if (CollUtil.isNotEmpty(networkUsers)) {
                for (UserNetwork userNetwork : networkUsers) {
                    String userIdStr = String.valueOf(userNetwork.getUserId());

                    UserInfoVO userInfo = new UserInfoVO();
                    userInfo.setUserId(userIdStr);
                    userInfo.setUserName(finalUserIdToUserNameMap.getOrDefault(userIdStr, userNetwork.getUserName()));
                    userInfo.setNickName(finalUserIdToNickNameMap.getOrDefault(userIdStr, userNetwork.getNickName()));
                    userInfo.setStatus(finalUserIdToStatusMap.get(userIdStr));
                    userInfos.add(userInfo);
                }
            }

            String creatorId = finalNetworkCreatorMap.get(network.getId());
            if (creatorId != null) {
                String creatorIdStr = String.valueOf(creatorId);
                boolean creatorExists = userInfos.stream()
                        .anyMatch(u -> u.getUserId().equals(creatorIdStr));

                if (!creatorExists) {
                    UserInfoVO creatorInfo = new UserInfoVO();
                    creatorInfo.setUserId(creatorIdStr);
                    creatorInfo.setUserName(finalUserIdToUserNameMap.getOrDefault(creatorIdStr, "用户" + creatorIdStr));
                    creatorInfo.setNickName(finalUserIdToNickNameMap.getOrDefault(creatorIdStr, "用户" + creatorIdStr));
                    creatorInfo.setStatus(finalUserIdToStatusMap.get(creatorIdStr));
                    userInfos.add(creatorInfo);
                }
            }

            if (userInfos.isEmpty()) {
                UserInfoVO adminInfo = new UserInfoVO();
                adminInfo.setUserId("1");
                adminInfo.setUserName("admin");
                adminInfo.setNickName("管理员");
                adminInfo.setStatus("0");
                userInfos.add(adminInfo);
            }

            vo.setUserInfos(userInfos);

            return vo;
        }).toList();

        resultPage.setRecords(voList);
        return resultPage;
    }





    /**
     * 分配网络
     *
     * @param dto 参数
     */
    @Override
    public void allocation(AllocationNetworkDTO dto) {
        if (dto.getBindDirection()) {
            if (CollUtil.isEmpty(dto.getNetworkIds())) {
                if (CollUtil.isNotEmpty(dto.getDelIds())) {
                    Set<Long> delNetworkIds = dto.getDelIds().stream()
                            .map(Long::valueOf)
                            .collect(Collectors.toSet());

                    userNetworkRepository.getService().remove(new LambdaQueryWrapper<UserNetwork>()
                            .in(UserNetwork::getUserId, dto.getUserIds().stream().map(Long::valueOf).toList())
                            .in(UserNetwork::getNetworkId, delNetworkIds));
                } else {
                    userNetworkRepository.getService().remove(new LambdaQueryWrapper<UserNetwork>()
                            .in(UserNetwork::getUserId, dto.getUserIds().stream().map(Long::valueOf).toList()));
                }
                return;
            }
        } else {
            if (CollUtil.isEmpty(dto.getNetworkIds())) {
                if (CollUtil.isNotEmpty(dto.getDelIds())) {
                    Set<Long> delNetworkIds = dto.getDelIds().stream()
                            .map(Long::valueOf)
                            .collect(Collectors.toSet());

                    userNetworkRepository.getService().remove(new LambdaQueryWrapper<UserNetwork>()
                            .in(UserNetwork::getUserId, dto.getUserIds().stream().map(Long::valueOf).toList())
                            .in(UserNetwork::getNetworkId, delNetworkIds));
                }
                return;
            }
        }

        List<MobileNetwork> networks = mobileNetworkRepository.getService().list(
                new LambdaQueryWrapper<MobileNetwork>()
                        .in(MobileNetwork::getId, dto.getNetworkIds().stream().map(Long::valueOf).toList())
        );

        if (CollUtil.isEmpty(networks)) {
            throw new BusinessException("未找到相关网络配置");
        }

        List<Long> userIdsLong = dto.getUserIds().stream()
                .map(Long::valueOf)
                .collect(Collectors.toList());

        SysUsers sysUsers = new SysUsers();
        List<SysUser> sysUserList = userService.selectUser(sysUsers);

        if (CollUtil.isEmpty(sysUserList)) {
            log.error("查询用户失败");
            throw new BusinessException("用户查询失败");
        }
//        List<SysUser> sysUsers = ssoUserResponseVo.getData();

        Map<Long, SysUser> userMap = sysUserList.stream()
                .collect(Collectors.toMap(
                        u -> Long.valueOf(u.getUserId()),
                        u -> u
                ));

        if (dto.getBindDirection()) {
            processNetworkAssignUser(dto, networks, userIdsLong, userMap);
        } else {
            processUserAssignNetwork(dto, networks, userIdsLong, userMap);
        }
    }

    private void processNetworkAssignUser(AllocationNetworkDTO dto, List<MobileNetwork> networks,
                                          List<Long> userIds, Map<Long, SysUser> userMap) {
        for (MobileNetwork network : networks) {
            List<UserNetwork> existingBindings = userNetworkRepository.getService().list(
                    new LambdaQueryWrapper<UserNetwork>()
                            .eq(UserNetwork::getNetworkId, network.getId())
            );

            Set<Long> usersToKeep = new HashSet<>(userIds);

            Set<Long> delUserIds = Optional.ofNullable(dto.getDelIds()).orElse(Collections.emptyList()).stream()
                    .map(Long::valueOf)
                    .collect(Collectors.toSet());

            List<Long> bindingIdsToRemove = existingBindings.stream()
                    .filter(binding -> delUserIds.contains(binding.getUserId()))
                    .map(UserNetwork::getId)
                    .collect(Collectors.toList());

            List<UserNetwork> bindingsToAdd = new ArrayList<>();
            Set<Long> existingUserIds = existingBindings.stream()
                    .map(UserNetwork::getUserId)
                    .collect(Collectors.toSet());

            for (Long userId : usersToKeep) {
                if (!existingUserIds.contains(userId)) {
                    UserNetwork un = new UserNetwork();
                    un.setNetworkId(network.getId());
                    un.setUserId(userId);

                    SysUser user = userMap.get(userId);
                    if (user != null) {
                        un.setUserName(user.getUserName());
                        un.setNickName(user.getNickName());
                    } else {
                        log.warn("用户信息缺失: {}", userId);
                    }
                    bindingsToAdd.add(un);
                }
            }

            if (!bindingIdsToRemove.isEmpty()) {
                userNetworkRepository.getService().removeByIds(bindingIdsToRemove);
                log.info("网络 {} 已移除 {} 个绑定", network.getId(), bindingIdsToRemove.size());
            }

            if (!bindingsToAdd.isEmpty()) {
                userNetworkRepository.getService().saveBatch(bindingsToAdd);
                log.info("网络 {} 已添加 {} 个新绑定", network.getId(), bindingsToAdd.size());
            }
        }
    }

    private void processUserAssignNetwork(AllocationNetworkDTO dto, List<MobileNetwork> networks,
                                          List<Long> userIds, Map<Long, SysUser> userMap) {
        Set<Long> validNetworkIds = networks.stream()
                .map(MobileNetwork::getId)
                .collect(Collectors.toSet());

        List<UserNetwork> currentBindings = userNetworkRepository.getService()
                .list(new LambdaQueryWrapper<UserNetwork>()
                        .in(UserNetwork::getUserId, userIds)
                );

        Set<String> preserveKeys = new HashSet<>();
        for (UserNetwork un : currentBindings) {
            if (validNetworkIds.contains(un.getNetworkId())) {
                preserveKeys.add(un.getUserId() + "_" + un.getNetworkId());
            }
        }

        List<UserNetwork> newBindings = new ArrayList<>();
        for (Long userId : userIds) {
            for (MobileNetwork network : networks) {
                String bindingKey = userId + "_" + network.getId();
                if (preserveKeys.contains(bindingKey)) continue;

                UserNetwork un = new UserNetwork();
                un.setUserId(userId);
                un.setNetworkId(network.getId());
                SysUser user = userMap.get(userId);
                if (user != null) {
                    un.setUserName(user.getUserName());
                    un.setNickName(user.getNickName());
                }
                newBindings.add(un);
            }
        }

        List<Long> bindingIdsToRemove = new ArrayList<>();
        Set<Long> delIdsSet = Optional.ofNullable(dto.getDelIds())
                .orElse(Collections.emptyList())
                .stream()
                .map(Long::valueOf)
                .collect(Collectors.toSet());

        if (!delIdsSet.isEmpty() && !userIds.isEmpty()) {
            bindingIdsToRemove = currentBindings.stream()
                    .filter(binding -> delIdsSet.contains(binding.getNetworkId()))
                    .filter(binding -> userIds.contains(binding.getUserId()))
                    .map(UserNetwork::getId)
                    .collect(Collectors.toList());
        }

        if (!bindingIdsToRemove.isEmpty()) {
            userNetworkRepository.getService().removeByIds(bindingIdsToRemove);
            log.info("用户 {} 已删除与网络 {} 的 {} 个绑定",
                    userIds, delIdsSet, bindingIdsToRemove.size());
        }

        if (!newBindings.isEmpty()) {
            userNetworkRepository.getService().saveBatch(newBindings);
            log.info("已为用户 {} 添加 {} 个新绑定", userIds, newBindings.size());
        }
    }

    /**
     * 根据用户id查询代理列表
     *
     * @param dto 参数
     * @return 代理列表
     */
    @Override
    public Page<NetworkVO> queryUserNetworkList(UserContainerDTO dto) {
        List<Long> userIds = dto.getUserIds().stream().map(Long::valueOf).toList();

        Long adminUserId = 1L;
        boolean hasAdmin = userIds.contains(adminUserId);

        if (hasAdmin) {
            List<Long> nonAdminUserIds = userIds.stream()
                    .filter(id -> !id.equals(adminUserId))
                    .collect(Collectors.toList());

            if (nonAdminUserIds.isEmpty()) {
                List<MobileNetwork> allNetworks = mobileNetworkRepository.getService().list(
                        new LambdaQueryWrapper<MobileNetwork>()
                );

                if (CollUtil.isEmpty(allNetworks)) {
                    return new Page<>();
                }

                Set<Long> allNetworkIds = allNetworks.stream()
                        .map(MobileNetwork::getId)
                        .collect(Collectors.toSet());

                Map<Long, List<ProxySuite>> proxySuiteMap = new HashMap<>();
                List<ProxySuite> proxySuites = proxySuiteRepository.getService().list(
                        new LambdaQueryWrapper<ProxySuite>()
                                .in(ProxySuite::getProxyId, allNetworkIds)
                );
                if (CollUtil.isNotEmpty(proxySuites)) {
                    proxySuiteMap = proxySuites.stream()
                            .collect(Collectors.groupingBy(ProxySuite::getProxyId));
                }

                Set<Long> suiteIds = proxySuiteMap.values().stream()
                        .flatMap(List::stream)
                        .map(ProxySuite::getSuiteId)
                        .collect(Collectors.toSet());

                Map<Long, MobileSuite> suiteMap = new HashMap<>();
                if (ObjectUtil.isNotEmpty(suiteIds)) {
                    List<MobileSuite> suites = mobileSuiteRepository.getService()
                            .list(new LambdaQueryWrapper<MobileSuite>()
                                    .in(MobileSuite::getId, suiteIds));
                    suiteMap = suites.stream()
                            .collect(Collectors.toMap(MobileSuite::getId, s -> s));
                }

                List<UserNetwork> userNetworks = userNetworkRepository.getService().list(
                        new LambdaQueryWrapper<UserNetwork>()
                );

                Map<Long, List<UserNetwork>> networkUserMap = new HashMap<>();
                if (CollUtil.isNotEmpty(userNetworks)) {
                    networkUserMap = userNetworks.stream()
                            .collect(Collectors.groupingBy(UserNetwork::getNetworkId));
                }

                Set<String> allUserIds = new HashSet<>();
                if (CollUtil.isNotEmpty(userNetworks)) {
                    allUserIds.addAll(userNetworks.stream()
                            .map(UserNetwork::getUserId)
                            .filter(Objects::nonNull)
                            .map(String::valueOf)
                            .distinct()
                            .toList());
                }

                List<MobileNetwork> createdNetworks = mobileNetworkRepository.getService().list(
                        new LambdaQueryWrapper<MobileNetwork>()
                );
                if (CollUtil.isNotEmpty(createdNetworks)) {
                    Set<String> creatorIds = createdNetworks.stream()
                            .map(network -> String.valueOf(network.getCreatorId()))
                            .filter(Objects::nonNull)
                            .collect(Collectors.toSet());
                    allUserIds.addAll(creatorIds);
                }

                List<String> userIdList = new ArrayList<>(allUserIds);

                Map<String, String> userIdToUserNameMap = new HashMap<>();
                Map<String, String> userIdToNickNameMap = new HashMap<>();
                Map<String, String> userIdToStatusMap = new HashMap<>();
                if (CollUtil.isNotEmpty(userIdList)) {
                    try {
//                        SysUserDTO sysUserDTO = new SysUserDTO();
//                        sysUserDTO.setUserIds(userIdList);
//                        SsoUserResponseVo ssoUserResponseVo = ssoClient.selectUserPage(sysUserDTO, SecurityUtils.getLoginUser().getToken());
                        SysUsers sysUsers = new SysUsers();
                        sysUsers.setUserIds(new ArrayList<>(userIdList));
                        List<SysUser> sysUserList = userService.selectUser(sysUsers);
                        if (ObjectUtil.isNotEmpty(sysUserList)) {
//                            List<SysUser> data = ssoUserResponseVo.getData();
//                            if (CollUtil.isNotEmpty(data)) {
                                userIdToUserNameMap = sysUserList.stream()
                                        .collect(Collectors.toMap(
                                                user -> String.valueOf(user.getUserId()),
                                                SysUser::getUserName,
                                                (v1, v2) -> v1
                                        ));
                                userIdToNickNameMap = sysUserList.stream()
                                        .collect(Collectors.toMap(
                                                user -> String.valueOf(user.getUserId()),
                                                SysUser::getNickName,
                                                (v1, v2) -> v1
                                        ));
                                userIdToStatusMap = sysUserList.stream()
                                        .collect(Collectors.toMap(
                                                user -> String.valueOf(user.getUserId()),
                                                SysUser::getStatus,
                                                (v1, v2) -> v1
                                        ));
//                            }
                        }
                    } catch (Exception e) {
                        log.error("访问 sso 查询用户失败: {}", e.getMessage());
                    }
                }

                DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

                Map<Long, List<ProxySuite>> finalProxySuiteMap = proxySuiteMap;
                Map<Long, MobileSuite> finalSuiteMap = suiteMap;
                Map<Long, List<UserNetwork>> finalNetworkUserMap = networkUserMap;
                Map<String, String> finalUserIdToUserNameMap = userIdToUserNameMap;
                Map<String, String> finalUserIdToNickNameMap = userIdToNickNameMap;
                Map<String, String> finalUserIdToStatusMap = userIdToStatusMap;

                List<NetworkVO> voList = allNetworks.stream().map(network -> {
                    NetworkVO vo = new NetworkVO();

                    vo.setArea(network.getArea());
                    vo.setIp(network.getIp());
                    vo.setNetworkLink(network.getNetworkLink());
                    vo.setExpirationTime(network.getExpirationTime() != null
                            ? network.getExpirationTime().format(formatter) : null);
                    vo.setRemark(network.getRemark());
                    vo.setNetworkId(String.valueOf(network.getId()));

                    fillSuiteInfo(vo, finalProxySuiteMap.get(network.getId()), finalSuiteMap);

                    List<UserNetwork> networkUsers = finalNetworkUserMap.get(network.getId());
                    if (CollUtil.isNotEmpty(networkUsers)) {
                        List<UserInfoVO> userInfos = new ArrayList<>();

                        for (UserNetwork userNetwork : networkUsers) {
                            String userId = String.valueOf(userNetwork.getUserId());

                            UserInfoVO userInfo = new UserInfoVO();
                            userInfo.setUserId(userId);
                            userInfo.setUserName(finalUserIdToUserNameMap.getOrDefault(userId, userNetwork.getUserName()));
                            userInfo.setNickName(finalUserIdToNickNameMap.getOrDefault(userId, userNetwork.getNickName()));
                            userInfo.setStatus(finalUserIdToStatusMap.get(userId));
                            userInfos.add(userInfo);
                        }

                        vo.setUserInfos(userInfos);
                    } else {
                        UserInfoVO adminInfo = new UserInfoVO();
                        adminInfo.setUserId("1");
                        adminInfo.setUserName("admin");
                        adminInfo.setNickName("管理员");
                        adminInfo.setStatus("0");
                        vo.setUserInfos(Collections.singletonList(adminInfo));
                    }

                    return vo;
                }).toList();

                Page<NetworkVO> resultPage = new Page<>();
                resultPage.setRecords(voList);
                resultPage.setTotal(voList.size());

                return resultPage;
            } else {
                Set<Long> networkIds = new HashSet<>();

                List<UserNetwork> userNetworks = userNetworkRepository.getService().list(
                        new LambdaQueryWrapper<UserNetwork>()
                                .in(UserNetwork::getUserId, nonAdminUserIds)
                );

                if (CollUtil.isNotEmpty(userNetworks)) {
                    Set<Long> assignedNetworkIds = userNetworks.stream()
                            .map(UserNetwork::getNetworkId)
                            .collect(Collectors.toSet());
                    networkIds.addAll(assignedNetworkIds);
                }

                List<MobileNetwork> createdNetworks = mobileNetworkRepository.getService().list(
                        new LambdaQueryWrapper<MobileNetwork>()
                                .in(MobileNetwork::getCreatorId, nonAdminUserIds)
                );

                if (CollUtil.isNotEmpty(createdNetworks)) {
                    Set<Long> createdNetworkIds = createdNetworks.stream()
                            .map(MobileNetwork::getId)
                            .collect(Collectors.toSet());
                    networkIds.addAll(createdNetworkIds);
                }

                if (CollUtil.isEmpty(networkIds)) {
                    return new Page<>();
                }

                Map<Long, Set<Long>> userIdToAllNetworkIdsMap = new HashMap<>();
                for (Long userId : nonAdminUserIds) {
                    Set<Long> userNetworkIdSet = new HashSet<>();

                    List<UserNetwork> userAssignedNetworks = userNetworks.stream()
                            .filter(un -> un.getUserId().equals(userId))
                            .toList();
                    if (CollUtil.isNotEmpty(userAssignedNetworks)) {
                        userNetworkIdSet.addAll(userAssignedNetworks.stream()
                                .map(UserNetwork::getNetworkId)
                                .collect(Collectors.toSet()));
                    }

                    List<MobileNetwork> userCreatedNetworks = createdNetworks.stream()
                            .filter(cn -> cn.getCreatorId().equals(userId))
                            .toList();
                    if (CollUtil.isNotEmpty(userCreatedNetworks)) {
                        userNetworkIdSet.addAll(userCreatedNetworks.stream()
                                .map(MobileNetwork::getId)
                                .collect(Collectors.toSet()));
                    }

                    userIdToAllNetworkIdsMap.put(userId, userNetworkIdSet);
                }

                Set<Long> commonNetworkIds = null;
                for (Set<Long> networkIdSet : userIdToAllNetworkIdsMap.values()) {
                    if (commonNetworkIds == null) {
                        commonNetworkIds = new HashSet<>(networkIdSet);
                    } else {
                        commonNetworkIds.retainAll(networkIdSet);
                    }
                }

                if (commonNetworkIds == null || commonNetworkIds.isEmpty()) {
                    return new Page<>();
                }

                List<MobileNetwork> networks = mobileNetworkRepository.getService().list(
                        new LambdaQueryWrapper<MobileNetwork>()
                                .in(MobileNetwork::getId, commonNetworkIds)
                );

                if (CollUtil.isEmpty(networks)) {
                    return new Page<>();
                }

                Map<Long, List<ProxySuite>> proxySuiteMap = new HashMap<>();
                List<ProxySuite> proxySuites = proxySuiteRepository.getService().list(
                        new LambdaQueryWrapper<ProxySuite>()
                                .in(ProxySuite::getProxyId, commonNetworkIds)
                );
                if (CollUtil.isNotEmpty(proxySuites)) {
                    proxySuiteMap = proxySuites.stream()
                            .collect(Collectors.groupingBy(ProxySuite::getProxyId));
                }

                Set<Long> suiteIds = proxySuiteMap.values().stream()
                        .flatMap(List::stream)
                        .map(ProxySuite::getSuiteId)
                        .collect(Collectors.toSet());

                Map<Long, MobileSuite> suiteMap = new HashMap<>();
                if (ObjectUtil.isNotEmpty(suiteIds)) {
                    List<MobileSuite> suites = mobileSuiteRepository.getService()
                            .list(new LambdaQueryWrapper<MobileSuite>()
                                    .in(MobileSuite::getId, suiteIds));
                    suiteMap = suites.stream()
                            .collect(Collectors.toMap(MobileSuite::getId, s -> s));
                }

                Map<Long, Boolean> networkLockMap = new HashMap<>();
                List<MobileNetworkAssociation> associations = mobileNetworkAssociationRepository.getService().list(
                        new LambdaQueryWrapper<MobileNetworkAssociation>()
                                .in(MobileNetworkAssociation::getNetworkId, commonNetworkIds)
                );

                Map<Long, List<UserNetwork>> networkUserMap = new HashMap<>();
                if (CollUtil.isNotEmpty(userNetworks)) {
                    networkUserMap = userNetworks.stream()
                            .collect(Collectors.groupingBy(UserNetwork::getNetworkId));
                }

                Set<String> allUserIds = new HashSet<>();
                if (CollUtil.isNotEmpty(userNetworks)) {
                    allUserIds.addAll(userNetworks.stream()
                            .map(UserNetwork::getUserId)
                            .filter(Objects::nonNull)
                            .map(String::valueOf)
                            .distinct()
                            .toList());
                }

                if (CollUtil.isNotEmpty(createdNetworks)) {
                    Set<String> creatorIds = createdNetworks.stream()
                            .map(network -> String.valueOf(network.getCreatorId()))
                            .filter(Objects::nonNull)
                            .collect(Collectors.toSet());
                    allUserIds.addAll(creatorIds);
                }

                List<String> userIdList = new ArrayList<>(allUserIds);

                Map<String, String> userIdToUserNameMap = new HashMap<>();
                Map<String, String> userIdToNickNameMap = new HashMap<>();
                Map<String, String> userIdToStatusMap = new HashMap<>();
                if (CollUtil.isNotEmpty(userIdList)) {
                    try {
//                        SysUserDTO sysUserDTO = new SysUserDTO();
//                        sysUserDTO.setUserIds(userIdList);
//                        SsoUserResponseVo ssoUserResponseVo = ssoClient.selectUserPage(sysUserDTO, SecurityUtils.getLoginUser().getToken());
                        SysUsers sysUsers = new SysUsers();
                        sysUsers.setUserIds(new ArrayList<>(userIdList));
                        List<SysUser> sysUserList = userService.selectUser(sysUsers);
                        if (ObjectUtil.isNotEmpty(sysUserList)) {
//                            List<SysUser> data = ssoUserResponseVo.getData();
//                            if (CollUtil.isNotEmpty(data)) {
                                userIdToUserNameMap = sysUserList.stream()
                                        .collect(Collectors.toMap(
                                                user -> String.valueOf(user.getUserId()),
                                                SysUser::getUserName,
                                                (v1, v2) -> v1
                                        ));
                                userIdToNickNameMap = sysUserList.stream()
                                        .collect(Collectors.toMap(
                                                user -> String.valueOf(user.getUserId()),
                                                SysUser::getNickName,
                                                (v1, v2) -> v1
                                        ));
                                userIdToStatusMap = sysUserList.stream()
                                        .collect(Collectors.toMap(
                                                user -> String.valueOf(user.getUserId()),
                                                SysUser::getStatus,
                                                (v1, v2) -> v1
                                        ));
//                            }
                        }
                    } catch (Exception e) {
                        log.error("访问 sso 查询用户失败: {}", e.getMessage());
                    }
                }

                DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

                Map<Long, List<ProxySuite>> finalProxySuiteMap = proxySuiteMap;
                Map<Long, MobileSuite> finalSuiteMap = suiteMap;
                Map<Long, List<UserNetwork>> finalNetworkUserMap = networkUserMap;
                Map<String, String> finalUserIdToUserNameMap = userIdToUserNameMap;
                Map<String, String> finalUserIdToNickNameMap = userIdToNickNameMap;
                Map<String, String> finalUserIdToStatusMap = userIdToStatusMap;

                List<NetworkVO> voList = networks.stream().map(network -> {
                    NetworkVO vo = new NetworkVO();

                    vo.setArea(network.getArea());
                    vo.setIp(network.getIp());
                    vo.setNetworkLink(network.getNetworkLink());
                    vo.setExpirationTime(network.getExpirationTime() != null
                            ? network.getExpirationTime().format(formatter) : null);
                    vo.setRemark(network.getRemark());
                    vo.setNetworkId(String.valueOf(network.getId()));

                    fillSuiteInfo(vo, finalProxySuiteMap.get(network.getId()), finalSuiteMap);

                    List<UserNetwork> networkUsers = finalNetworkUserMap.get(network.getId());
                    if (CollUtil.isNotEmpty(networkUsers)) {
                        List<UserInfoVO> userInfos = new ArrayList<>();

                        for (UserNetwork userNetwork : networkUsers) {
                            String userId = String.valueOf(userNetwork.getUserId());

                            UserInfoVO userInfo = new UserInfoVO();
                            userInfo.setUserId(userId);
                            userInfo.setUserName(finalUserIdToUserNameMap.getOrDefault(userId, userNetwork.getUserName()));
                            userInfo.setNickName(finalUserIdToNickNameMap.getOrDefault(userId, userNetwork.getNickName()));
                            userInfo.setStatus(finalUserIdToStatusMap.get(userId));
                            userInfos.add(userInfo);
                        }

                        vo.setUserInfos(userInfos);
                    } else {
                        UserInfoVO adminInfo = new UserInfoVO();
                        adminInfo.setUserId("1");
                        adminInfo.setUserName("admin");
                        adminInfo.setNickName("管理员");
                        adminInfo.setStatus("0");
                        vo.setUserInfos(Collections.singletonList(adminInfo));
                    }

                    return vo;
                }).toList();

                Page<NetworkVO> resultPage = new Page<>();
                resultPage.setRecords(voList);
                resultPage.setTotal(voList.size());

                return resultPage;
            }
        } else {
            Set<Long> networkIds = new HashSet<>();

            List<UserNetwork> userNetworks = userNetworkRepository.getService().list(
                    new LambdaQueryWrapper<UserNetwork>()
                            .in(UserNetwork::getUserId, userIds)
            );

            if (CollUtil.isNotEmpty(userNetworks)) {
                Set<Long> assignedNetworkIds = userNetworks.stream()
                        .map(UserNetwork::getNetworkId)
                        .collect(Collectors.toSet());
                networkIds.addAll(assignedNetworkIds);
            }

            List<MobileNetwork> createdNetworks = mobileNetworkRepository.getService().list(
                    new LambdaQueryWrapper<MobileNetwork>()
                            .in(MobileNetwork::getCreatorId, userIds)
            );

            if (CollUtil.isNotEmpty(createdNetworks)) {
                Set<Long> createdNetworkIds = createdNetworks.stream()
                        .map(MobileNetwork::getId)
                        .collect(Collectors.toSet());
                networkIds.addAll(createdNetworkIds);
            }

            if (CollUtil.isEmpty(networkIds)) {
                return new Page<>();
            }

            Map<Long, Set<Long>> userIdToAllNetworkIdsMap = new HashMap<>();
            for (Long userId : userIds) {
                Set<Long> userNetworkIdSet = new HashSet<>();

                List<UserNetwork> userAssignedNetworks = userNetworks.stream()
                        .filter(un -> un.getUserId().equals(userId))
                        .toList();
                if (CollUtil.isNotEmpty(userAssignedNetworks)) {
                    userNetworkIdSet.addAll(userAssignedNetworks.stream()
                            .map(UserNetwork::getNetworkId)
                            .collect(Collectors.toSet()));
                }

                List<MobileNetwork> userCreatedNetworks = createdNetworks.stream()
                        .filter(cn -> cn.getCreatorId().equals(userId))
                        .toList();
                if (CollUtil.isNotEmpty(userCreatedNetworks)) {
                    userNetworkIdSet.addAll(userCreatedNetworks.stream()
                            .map(MobileNetwork::getId)
                            .collect(Collectors.toSet()));
                }

                userIdToAllNetworkIdsMap.put(userId, userNetworkIdSet);
            }

            Set<Long> commonNetworkIds = null;
            for (Set<Long> networkIdSet : userIdToAllNetworkIdsMap.values()) {
                if (commonNetworkIds == null) {
                    commonNetworkIds = new HashSet<>(networkIdSet);
                } else {
                    commonNetworkIds.retainAll(networkIdSet);
                }
            }

            if (commonNetworkIds == null || commonNetworkIds.isEmpty()) {
                return new Page<>();
            }

            List<MobileNetwork> networks = mobileNetworkRepository.getService().list(
                    new LambdaQueryWrapper<MobileNetwork>()
                            .in(MobileNetwork::getId, commonNetworkIds)
            );

            if (CollUtil.isEmpty(networks)) {
                return new Page<>();
            }

            Map<Long, List<ProxySuite>> proxySuiteMap = new HashMap<>();
            List<ProxySuite> proxySuites = proxySuiteRepository.getService().list(
                    new LambdaQueryWrapper<ProxySuite>()
                            .in(ProxySuite::getProxyId, commonNetworkIds)
            );
            if (CollUtil.isNotEmpty(proxySuites)) {
                proxySuiteMap = proxySuites.stream()
                        .collect(Collectors.groupingBy(ProxySuite::getProxyId));
            }

            Set<Long> suiteIds = proxySuiteMap.values().stream()
                    .flatMap(List::stream)
                    .map(ProxySuite::getSuiteId)
                    .collect(Collectors.toSet());

            Map<Long, MobileSuite> suiteMap = new HashMap<>();
            if (ObjectUtil.isNotEmpty(suiteIds)) {
                List<MobileSuite> suites = mobileSuiteRepository.getService()
                        .list(new LambdaQueryWrapper<MobileSuite>()
                                .in(MobileSuite::getId, suiteIds));
                suiteMap = suites.stream()
                        .collect(Collectors.toMap(MobileSuite::getId, s -> s));
            }

            Map<Long, Boolean> networkLockMap = new HashMap<>();
            List<MobileNetworkAssociation> associations = mobileNetworkAssociationRepository.getService().list(
                    new LambdaQueryWrapper<MobileNetworkAssociation>()
                            .in(MobileNetworkAssociation::getNetworkId, commonNetworkIds)
            );

            if (CollUtil.isNotEmpty(associations)) {
                List<String> phoneIds = associations.stream()
                        .map(MobileNetworkAssociation::getPhoneId)
                        .filter(Objects::nonNull)
                        .distinct()
                        .toList();
            }

            Map<Long, List<UserNetwork>> networkUserMap = new HashMap<>();
            if (CollUtil.isNotEmpty(userNetworks)) {
                networkUserMap = userNetworks.stream()
                        .collect(Collectors.groupingBy(UserNetwork::getNetworkId));
            }

            Set<String> allUserIds = new HashSet<>();
            if (CollUtil.isNotEmpty(userNetworks)) {
                allUserIds.addAll(userNetworks.stream()
                        .map(UserNetwork::getUserId)
                        .filter(Objects::nonNull)
                        .map(String::valueOf)
                        .distinct()
                        .toList());
            }

            if (CollUtil.isNotEmpty(createdNetworks)) {
                Set<String> creatorIds = createdNetworks.stream()
                        .map(network -> String.valueOf(network.getCreatorId()))
                        .filter(Objects::nonNull)
                        .collect(Collectors.toSet());
                allUserIds.addAll(creatorIds);
            }

            List<String> userIdList = new ArrayList<>(allUserIds);

            Map<String, String> userIdToUserNameMap = new HashMap<>();
            Map<String, String> userIdToNickNameMap = new HashMap<>();
            Map<String, String> userIdToStatusMap = new HashMap<>();
            if (CollUtil.isNotEmpty(userIdList)) {
                try {
//                    SysUserDTO sysUserDTO = new SysUserDTO();
//                    sysUserDTO.setUserIds(userIdList);
//                    SsoUserResponseVo ssoUserResponseVo = ssoClient.selectUserPage(sysUserDTO, SecurityUtils.getLoginUser().getToken());
                    SysUsers sysUsers = new SysUsers();
                    sysUsers.setUserIds(new ArrayList<>(userIdList));
                    List<SysUser> sysUserList = userService.selectUser(sysUsers);
                    if (ObjectUtil.isNotEmpty(sysUserList)) {
//                        List<SysUser> data = ssoUserResponseVo.getData();
//                        if (CollUtil.isNotEmpty(data)) {
                            userIdToUserNameMap = sysUserList.stream()
                                    .collect(Collectors.toMap(
                                            user -> String.valueOf(user.getUserId()),
                                            SysUser::getUserName,
                                            (v1, v2) -> v1
                                    ));
                            userIdToNickNameMap = sysUserList.stream()
                                    .collect(Collectors.toMap(
                                            user -> String.valueOf(user.getUserId()),
                                            SysUser::getNickName,
                                            (v1, v2) -> v1
                                    ));
                            userIdToStatusMap = sysUserList.stream()
                                    .collect(Collectors.toMap(
                                            user -> String.valueOf(user.getUserId()),
                                            SysUser::getStatus,
                                            (v1, v2) -> v1
                                    ));
//                        }
                    }
                } catch (Exception e) {
                    log.error("访问 sso 查询用户失败: {}", e.getMessage());
                }
            }

            DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

            Map<Long, List<ProxySuite>> finalProxySuiteMap = proxySuiteMap;
            Map<Long, MobileSuite> finalSuiteMap = suiteMap;
            Map<Long, List<UserNetwork>> finalNetworkUserMap = networkUserMap;
            Map<String, String> finalUserIdToUserNameMap = userIdToUserNameMap;
            Map<String, String> finalUserIdToNickNameMap = userIdToNickNameMap;
            Map<String, String> finalUserIdToStatusMap = userIdToStatusMap;

            List<NetworkVO> voList = networks.stream().map(network -> {
                NetworkVO vo = new NetworkVO();

                vo.setArea(network.getArea());
                vo.setIp(network.getIp());
                vo.setNetworkLink(network.getNetworkLink());
                vo.setExpirationTime(network.getExpirationTime() != null
                        ? network.getExpirationTime().format(formatter) : null);
                vo.setRemark(network.getRemark());
                vo.setNetworkId(String.valueOf(network.getId()));

                fillSuiteInfo(vo, finalProxySuiteMap.get(network.getId()), finalSuiteMap);

                List<UserNetwork> networkUsers = finalNetworkUserMap.get(network.getId());
                if (CollUtil.isNotEmpty(networkUsers)) {
                    List<UserInfoVO> userInfos = new ArrayList<>();

                    for (UserNetwork userNetwork : networkUsers) {
                        String userId = String.valueOf(userNetwork.getUserId());

                        UserInfoVO userInfo = new UserInfoVO();
                        userInfo.setUserId(userId);
                        userInfo.setUserName(finalUserIdToUserNameMap.getOrDefault(userId, userNetwork.getUserName()));
                        userInfo.setNickName(finalUserIdToNickNameMap.getOrDefault(userId, userNetwork.getNickName()));
                        userInfo.setStatus(finalUserIdToStatusMap.get(userId));
                        userInfos.add(userInfo);
                    }

                    vo.setUserInfos(userInfos);
                } else {
                    UserInfoVO adminInfo = new UserInfoVO();
                    adminInfo.setUserId("1");
                    adminInfo.setUserName("admin");
                    adminInfo.setNickName("管理员");
                    adminInfo.setStatus("0");
                    vo.setUserInfos(Collections.singletonList(adminInfo));
                }

                return vo;
            }).toList();

            Page<NetworkVO> resultPage = new Page<>();
            resultPage.setRecords(voList);
            resultPage.setTotal(voList.size());

            return resultPage;
        }
    }





    /**
     * 根据代理id查询用户列表
     *
     * @param dto 参数
     * @return 用户列表
     */
    @Override
    public Page<ContainerUserVO> queryNetworkUserList(NetworkUserDTO dto) {
        List<Long> networkIdList = dto.getNetworkIds().stream().map(Long::valueOf).toList();

        List<UserNetwork> userNetworks = userNetworkRepository.getService().list(
                new LambdaQueryWrapper<UserNetwork>()
                        .in(UserNetwork::getNetworkId, networkIdList)
        );

        List<MobileNetwork> networks = mobileNetworkRepository.getService().list(
                new LambdaQueryWrapper<MobileNetwork>()
                        .in(MobileNetwork::getId, networkIdList)
        );

        Map<Long, Set<Long>> networkIdToUserIdsMap = new HashMap<>();

        for (UserNetwork un : userNetworks) {
            networkIdToUserIdsMap.computeIfAbsent(un.getNetworkId(), k -> new HashSet<>())
                    .add(un.getUserId());
        }

        for (MobileNetwork network : networks) {
            if (network.getCreatorId() != null) {
                networkIdToUserIdsMap.computeIfAbsent(network.getId(), k -> new HashSet<>())
                        .add(Long.valueOf(network.getCreatorId()));
            }
        }

        if (networkIdToUserIdsMap.isEmpty()) {
            Page<ContainerUserVO> page = new Page<>();
            page.setRecords(new ArrayList<>());
            return page;
        }

        Set<Long> commonUserIds = null;
        for (Set<Long> userIds : networkIdToUserIdsMap.values()) {
            if (commonUserIds == null) {
                commonUserIds = new HashSet<>(userIds);
            } else {
                commonUserIds.retainAll(userIds);
            }
        }

        Long adminUserId = 1L;
        if (commonUserIds == null || commonUserIds.isEmpty()) {
            Page<ContainerUserVO> page = new Page<>();
            ContainerUserVO adminVO = new ContainerUserVO();
            adminVO.setUserId("1");
            adminVO.setUserName("admin");
            adminVO.setNickName("管理员");
            adminVO.setStatus("0");
            page.setRecords(Collections.singletonList(adminVO));
            page.setTotal(1);
            return page;
        }
        commonUserIds.add(adminUserId);

        List<String> userIds = commonUserIds.stream()
                .map(String::valueOf)
                .distinct()
                .toList();

        Map<String, String> userIdToUserNameMap = new HashMap<>();
        Map<String, String> userIdToNickNameMap = new HashMap<>();
        Map<String, String> userIdToStatusMap = new HashMap<>();
        if (CollUtil.isNotEmpty(userIds)) {
            try {
//                SysUserDTO sysUserDTO = new SysUserDTO();
//                sysUserDTO.setUserIds(userIds);
//                SsoUserResponseVo ssoUserResponseVo = ssoClient.selectUserPage(sysUserDTO, SecurityUtils.getLoginUser().getToken());
                SysUsers sysUsers = new SysUsers();
                sysUsers.setUserIds(new ArrayList<>(userIds));
                List<SysUser> sysUserList = userService.selectUser(sysUsers);
                if (ObjectUtil.isNotEmpty(sysUserList)) {
//                    List<SysUser> data = ssoUserResponseVo.getData();
//                    if (CollUtil.isNotEmpty(data)) {
                        userIdToUserNameMap = sysUserList.stream()
                                .collect(Collectors.toMap(
                                        user -> String.valueOf(user.getUserId()),
                                        SysUser::getUserName,
                                        (v1, v2) -> v1
                                ));
                        userIdToNickNameMap = sysUserList.stream()
                                .collect(Collectors.toMap(
                                        user -> String.valueOf(user.getUserId()),
                                        SysUser::getNickName,
                                        (v1, v2) -> v1
                                ));
                        userIdToStatusMap = sysUserList.stream()
                                .collect(Collectors.toMap(
                                        user -> String.valueOf(user.getUserId()),
                                        SysUser::getStatus,
                                        (v1, v2) -> v1
                                ));
//                    }
                }
            } catch (Exception e) {
                log.error("访问 sso 查询用户失败: {}", e.getMessage());
            }
        }

        Map<String, String> finalUserIdToUserNameMap = userIdToUserNameMap;
        Map<String, String> finalUserIdToNickNameMap = userIdToNickNameMap;
        Map<String, String> finalUserIdToStatusMap = userIdToStatusMap;
        List<ContainerUserVO> result = commonUserIds.stream()
                .map(userId -> {
                    String userIdStr = String.valueOf(userId);
                    ContainerUserVO vo = new ContainerUserVO();
                    vo.setUserId(userIdStr);
                    vo.setUserName(finalUserIdToUserNameMap.getOrDefault(userIdStr, "用户" + userIdStr));
                    vo.setNickName(finalUserIdToNickNameMap.getOrDefault(userIdStr, "用户" + userIdStr));
                    vo.setStatus(finalUserIdToStatusMap.get(userIdStr));
                    return vo;
                })
                .collect(Collectors.toList());

        boolean hasAdmin = result.stream()
                .anyMatch(vo -> "1".equals(vo.getUserId()));

        if (!hasAdmin) {
            ContainerUserVO adminVO = new ContainerUserVO();
            adminVO.setUserId("1");
            adminVO.setUserName("admin");
            adminVO.setNickName("管理员");
            adminVO.setStatus("0");
            result.add(adminVO);
        }

        Page<ContainerUserVO> page = new Page<>();
        page.setRecords(result);
        page.setTotal(result.size());

        return page;
    }

    /**
     * 填充代理所属分组
     * <p>
     * 一个代理可以属于多个分组，这里把全部分组都填进去（分组id与分组名一一对应）。
     *
     * @param vo          待填充的 VO
     * @param proxySuites 代理与分组的关联关系
     * @param suiteMap    分组id -&gt; 分组
     */
    private void fillSuiteInfo(NetworkVO vo, List<ProxySuite> proxySuites, Map<Long, MobileSuite> suiteMap) {
        List<String> suiteIds = new ArrayList<>();
        List<String> suiteNames = new ArrayList<>();
        if (CollUtil.isNotEmpty(proxySuites)) {
            for (ProxySuite proxySuite : proxySuites) {
                MobileSuite suite = suiteMap.get(proxySuite.getSuiteId());
                if (suite != null) {
                    suiteIds.add(String.valueOf(suite.getId()));
                    suiteNames.add(suite.getSuiteName());
                }
            }
        }
        vo.setSuiteId(suiteIds);
        vo.setSuiteName(suiteNames);
    }

}

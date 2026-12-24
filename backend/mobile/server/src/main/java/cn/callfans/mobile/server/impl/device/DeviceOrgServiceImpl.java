package cn.callfans.mobile.server.impl.device;


import cn.callfans.commons.config.DB;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.utils.I18nUtils;
import cn.callfans.commons.utils.SecurityUtils;
import cn.callfans.mobile.api.entities.DeviceOrg;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.device.IDeviceOrgService;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.mobile.api.service.device.dto.UpdateDeviceOrgParam;
import cn.callfans.mobile.server.impl.device.mapper.DeviceOrgMapper;
import cn.hutool.core.util.StrUtil;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import jakarta.annotation.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

/**
 * <p>
 * 服务实现类
 * </p>
 *
 * @author zhuyakang
 * @since 2024-01-29
 */
@Service
@DS(DB.CS)
@Transactional(rollbackFor = Exception.class)
public class DeviceOrgServiceImpl extends ServiceImpl<DeviceOrgMapper, DeviceOrg> implements IDeviceOrgService {

    private static final Logger LOGGER = LoggerFactory.getLogger(DeviceOrgServiceImpl.class);

    @Resource
    private DeviceOrgMapper deviceOrgMapper;
    @Resource
    private IMobileDeviceService deviceService;


    @Override
    public List<DeviceOrg> getUserDeviceOrg(String userId) {
        return this.list(Wrappers.lambdaQuery(DeviceOrg.class).eq(DeviceOrg::getUserId, userId));
    }

    @Override
    public List<DeviceOrg> getUserDeviceOrgByUserIdAndNodeIp(String userId, String nodeIP) {
        return deviceOrgMapper.selectDeviceByUserIdAndNodeIp(userId, nodeIP);
    }

    @Override
    public Boolean updateDeviceOrg(UpdateDeviceOrgParam orgReq) {
        LOGGER.info("开始更新用户关联设备信息");

        if (orgReq.getBindDirection() != null && orgReq.getBindDirection()) {
            processContainerAssignUser(orgReq);
        } else {
            processUserAssignContainer(orgReq);
        }


        return true;
    }


    private void processUserAssignContainer(UpdateDeviceOrgParam orgReq) {
        LOGGER.info("用户分配容器模式");

        List<String> targetUserIds = new ArrayList<>();
        if (orgReq.getUserIds() != null && !orgReq.getUserIds().isEmpty()) {
            targetUserIds.addAll(orgReq.getUserIds());
        } else if (orgReq.getUserId() != null) {
            targetUserIds.add(orgReq.getUserId());
        }

        if (targetUserIds.isEmpty()) {
            LOGGER.warn("未指定用户ID");
            return;
        }

        // 自分配校验：覆盖 userIds 与单个 userId 两种入参（原实现只比单个 userId，传 userIds 可绕过）
        Long currentUserId = null;
        try {
            currentUserId = SecurityUtils.getUserId();
        } catch (Exception ignore) {
            // 无登录上下文（内部调用）时不拦，由上层鉴权保证
        }
        if (currentUserId != null && targetUserIds.contains(currentUserId.toString())) {
            throw new BusinessException(I18nUtils.getMessage("error.admin.resources.allocation"));
        }

        deviceOrgMapper.delete(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<DeviceOrg>()
                .in(DeviceOrg::getUserId, targetUserIds));

        List<DeviceOrg> deviceOrgs = new ArrayList<>();
        List<String> targetDeviceIds = new ArrayList<>();

        if (orgReq.isHasAll()) {
            List<MobileDevice> mobileDevices = deviceService.list();
            if (Objects.nonNull(mobileDevices)) {
                targetDeviceIds.addAll(mobileDevices.stream()
                        .map(mobileDevice -> mobileDevice.getId().toString())
                        .toList());
            }
        } else if (orgReq.getDeviceIds() != null && !orgReq.getDeviceIds().isEmpty()) {
            targetDeviceIds.addAll(orgReq.getDeviceIds());
        }

        if (!targetDeviceIds.isEmpty()) {
            for (String userId : targetUserIds) {
                for (String deviceId : targetDeviceIds) {
                    deviceOrgs.add(DeviceOrg.builder()
                            .userId(userId)
                            .deviceId(Long.valueOf(deviceId))
                            .isHasAll(orgReq.isHasAll())
                            .build());
                }
            }
            this.saveBatch(deviceOrgs);
        }

        LOGGER.info("用户分配容器结束");
    }

    private void processContainerAssignUser(UpdateDeviceOrgParam dto) {
        LOGGER.info("容器分配给用户模式");

        Set<String> keepUserIds = new HashSet<>(Optional.ofNullable(dto.getUserIds()).orElse(Collections.emptyList()));
        Set<String> delUserIds = new HashSet<>(Optional.ofNullable(dto.getDelIds())
                .orElse(Collections.emptyList()));

        // 无设备ID = 清空
        if (dto.getDeviceIds() == null || dto.getDeviceIds().isEmpty()) {
            if (!delUserIds.isEmpty()) {
                deviceOrgMapper.delete(new LambdaQueryWrapper<DeviceOrg>()
                        .in(DeviceOrg::getUserId, delUserIds));
            } else {
                deviceOrgMapper.delete(new LambdaQueryWrapper<DeviceOrg>()
                        .in(DeviceOrg::getUserId, keepUserIds));
            }
            return;
        }

        List<String> deviceIdsStr = dto.getDeviceIds();
        for (String deviceIdStr : deviceIdsStr) {
            Long deviceId = Long.valueOf(deviceIdStr);

            // 当前设备绑定的所有用户
            List<DeviceOrg> existingList = deviceOrgMapper.selectList(
                    new LambdaQueryWrapper<DeviceOrg>()
                            .eq(DeviceOrg::getDeviceId, deviceId)
            );

            // 要删除的：delUserIds 字符串匹配！！！
            List<Long> removeIds = existingList.stream()
                    .filter(item -> delUserIds.contains(item.getUserId())) // 字符串匹配
                    .map(DeviceOrg::getId)
                    .collect(Collectors.toList());

            // 要添加的
            Set<String> existingUserIds = existingList.stream()
                    .map(DeviceOrg::getUserId)
                    .collect(Collectors.toSet());

            List<DeviceOrg> addList = new ArrayList<>();
            for (String userId : keepUserIds) {
                if (!existingUserIds.contains(userId)) {
                    DeviceOrg org = DeviceOrg.builder()
                            .userId(userId) // 直接字符串！
                            .deviceId(deviceId)
                            .isHasAll(false)
                            .build();
                    addList.add(org);
                }
            }

            // 执行
            if (!removeIds.isEmpty()) {
                deviceOrgMapper.deleteBatchIds(removeIds);
                LOGGER.info("设备{} 移除用户绑定：{}", deviceId, removeIds);
            }
            if (!addList.isEmpty()) {
                this.saveBatch(addList);
                LOGGER.info("设备{} 新增用户绑定：{}", deviceId, addList.size());
            }
        }

        LOGGER.info("容器分配给用户结束");
    }
}

package cn.callfans.mobile.server.config.job;

import cn.callfans.mobile.api.entities.ArmNodes;
import cn.callfans.mobile.api.entities.ArmServer;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.enums.DeviceStateEnum;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.mobile.api.service.device.param.UpdateDeviceParam;
import cn.callfans.mobile.server.impl.arm.mapper.ArmNodesMapper;
import cn.callfans.mobile.server.impl.arm.mapper.ArmServerMapper;
import cn.callfans.mobile.server.impl.device.mapper.MobileDeviceMapper;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;

/**
 * 设备信息补全任务
 * <p>
 * 部分设备的 ROM 版本、品牌、型号、运营商、手机号在入库时为空（设备当时未就绪或读取失败），
 * 这里定期扫描在线节点，对存在缺失字段的节点重新同步一次设备信息（ADB 读取后写回设备表），
 * 平台容器池列表即可展示补全后的真实数据。
 */
@Component
@Slf4j
public class DeviceInfoFillJob {

    @Resource
    private ArmNodesMapper armNodesMapper;

    @Resource
    private ArmServerMapper armServerMapper;

    @Resource
    private MobileDeviceMapper mobileDeviceMapper;

    @Resource
    private IMobileDeviceService mobileDeviceService;

    @Scheduled(initialDelayString = "${callfans.device.info-fill-initial-delay-ms:300000}",
            fixedDelayString = "${callfans.device.info-fill-interval-ms:1800000}")
    public void fillMissingDeviceInfo() {
        List<ArmNodes> nodes = armNodesMapper.selectList(
                Wrappers.lambdaQuery(ArmNodes.class).eq(ArmNodes::getNodeState, DeviceStateEnum.ONLINE));
        if (CollUtil.isEmpty(nodes)) {
            log.info("设备信息补全：没有在线节点");
            return;
        }

        int syncedNodes = 0;
        for (ArmNodes node : nodes) {
            try {
                List<MobileDevice> devices = mobileDeviceMapper.selectList(
                        Wrappers.lambdaQuery(MobileDevice.class).eq(MobileDevice::getNodeId, node.getId()));
                long missing = devices.stream().filter(this::hasMissingInfo).count();
                if (missing == 0) {
                    continue;
                }
                ArmServer server = armServerMapper.selectById(node.getArmId());
                if (server == null) {
                    continue;
                }
                log.info("设备信息补全：节点[{}]有 {} 台设备信息缺失，开始同步", node.getNodeAddress(), missing);
                mobileDeviceService.updateDevicesFromNodes(UpdateDeviceParam.builder()
                        .nodeUser(server.getNodeUser())
                        .nodeId(node.getId())
                        .nodeIp(node.getNodeAddress())
                        .chip(server.getChipCode())
                        .nodeCode(node.getNodeCode())
                        .nodePassword(server.getNodePasswd())
                        .armId(node.getArmId())
                        .proxyIp(node.getNodeProxyIp())
                        .boardSn(node.getBoardSn())
                        .connIp(node.getNodeConnIp())
                        .originalMobile(devices)
                        .build());
                syncedNodes++;
            } catch (Exception e) {
                log.warn("设备信息补全：节点[{}]同步失败: {}", node.getNodeAddress(), e.getMessage());
            }
        }
        log.info("设备信息补全结束：本次同步 {} 个节点", syncedNodes);
    }

    /**
     * 判断设备是否存在需要补全的字段
     */
    private boolean hasMissingInfo(MobileDevice device) {
        if (Objects.isNull(device)) {
            return false;
        }
        return StrUtil.isBlank(device.getSystemVersion())
                || StrUtil.isBlank(device.getBrand())
                || StrUtil.isBlank(device.getModel())
                || StrUtil.isBlank(device.getNetOperator())
                || StrUtil.isBlank(device.getPhoneNumber());
    }
}
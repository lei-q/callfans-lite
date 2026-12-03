package cn.callfans.mobile.server.impl.forest.client;

import cn.callfans.mobile.api.entities.ArmNodes;
import cn.callfans.mobile.api.entities.ArmServer;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.enums.DeviceStateEnum;
import cn.callfans.mobile.api.service.arm.IArmServerService;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.mobile.server.impl.device.cloud.CloudDeviceRpaAddressResolver;
import cn.callfans.social.api.config.api.dto.forest.body.CloudBoardBody;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Slf4j
@Service
public class MobileRpaService {

    @Resource(name = "mobileRpaClient")
    private MobileRpaClient rpaClient;

    @Resource
    private IMobileDeviceService mobileDeviceService;

    @Resource
    private CloudDeviceRpaAddressResolver cloudDeviceRpaAddressResolver;

    @Resource
    private IArmServerService armServerService;

    @Value("${callfans.rpa.board.base-adb-port:5037}")
    private Integer baseAdbPort;

    @Value("${callfans.rpa.board.base-appium-port:24701}")
    private Integer baseAppiumPort;

    @Value("${callfans.rpa.board.max-phones:10}")
    private Integer maxPhones;

    public void syncNode(ArmNodes node) {
        try {
            CloudBoardBody body = buildBoardBody(node, resolveChipCode(node.getArmId()));
            rpaClient.updateBoard(body);
            log.info("同步节点[{}]到 cloud_phone 成功", node.getNodeAddress());
        } catch (Exception e) {
            log.error("同步节点[{}]到 cloud_phone 失败: {}", node.getNodeAddress(), e.getMessage());
        }
    }

    public void syncNodes(List<ArmNodes> nodes) {
        if (CollUtil.isEmpty(nodes)) {
            return;
        }
        // 同一批节点可能挂在同一台服务器下，芯片类型按服务器缓存，避免重复查库
        Map<Long, String> chipCodeCache = new HashMap<>();
        List<CloudBoardBody> boardList = nodes.stream()
                .map(node -> buildBoardBody(node, chipCodeOf(node.getArmId(), chipCodeCache)))
                .collect(Collectors.toList());
        try {
            rpaClient.updateBoards(boardList);
            log.info("批量同步[{}]个节点到 cloud_phone 成功", nodes.size());
        } catch (Exception e) {
            log.warn("批量同步节点到 cloud_phone 失败，尝试逐个同步: {}", e.getMessage());
            for (ArmNodes node : nodes) {
                syncNode(node);
            }
        }
    }

    public void deleteBoard(String boardId) {
        try {
            rpaClient.deleteBoard(boardId);
            log.info("删除 board[{}] 成功", boardId);
        } catch (Exception e) {
            log.error("删除 board[{}] 失败: {}", boardId, e.getMessage());
        }
    }

    public void deleteBoards(List<String> boardIds) {
        if (CollUtil.isEmpty(boardIds)) {
            return;
        }
        for (String boardId : boardIds) {
            deleteBoard(boardId);
        }
    }

    /**
     * 按节点构建整板注册内容（phones 为该节点下全部设备）。
     * <p>
     * 供 {@link RpaBoardRegistrationService} 复用，避免注册内容构造逻辑两处维护。
     */
    public CloudBoardBody buildBoardBody(ArmNodes node) {
        return buildBoardBody(node, resolveChipCode(node.getArmId()));
    }

    private CloudBoardBody buildBoardBody(ArmNodes node, String chipCode) {
        List<MobileDevice> devices = mobileDeviceService.list(
                new LambdaQueryWrapper<MobileDevice>().eq(MobileDevice::getNodeId, node.getId())
        );

        // 云机的 device_ip 是平台内网地址，RPA 路由不到，要用「执行 IP:ADB 隧道端口」
        boolean cloudArm = cloudDeviceRpaAddressResolver.isCloudArm(node.getArmId());
        List<String> phones = devices.stream()
                .map(d -> {
                    String cloudAddress = cloudArm ? cloudDeviceRpaAddressResolver.resolveCloud(d) : null;
                    return StrUtil.isNotBlank(cloudAddress) ? cloudAddress : d.getDeviceIp() + ":5555";
                })
                .collect(Collectors.toList());

        return CloudBoardBody.builder()
                .name("board-" + node.getId())
                .hostIp("127.0.0.1"/*node.getNodeAddress()*/)
                .adbPort(baseAdbPort + (node.getNodeCode() != null ? node.getNodeCode() : 0))
                .appiumPort(baseAppiumPort + (node.getNodeCode() != null ? node.getNodeCode() : 0))
                .maxPhones(maxPhones)
                .isActive(DeviceStateEnum.ONLINE.equals(node.getNodeState()))
                .chipCode(chipCode)
                .phones(phones)
                .build();
    }

    /**
     * 取节点所属服务器的芯片类型（ARM_3588 / CLOUD_PHONE 等）。
     * <p>
     * RPA 侧把该值落到手机表的 chip_code 字段，用来区分云机与实体机。
     *
     * @param armId 服务器 ID
     * @return 芯片类型，服务器不存在时返回 null
     */
    private String resolveChipCode(Long armId) {
        if (armId == null) {
            return null;
        }
        ArmServer armServer = armServerService.getById(armId);
        if (armServer == null || armServer.getChipCode() == null) {
            return null;
        }
        return armServer.getChipCode().name();
    }

    /**
     * 带缓存地取芯片类型，同一批节点里同一台服务器只查一次。
     *
     * @param armId  服务器 ID
     * @param cache  缓存
     * @return 芯片类型，服务器不存在时返回 null
     */
    private String chipCodeOf(Long armId, Map<Long, String> cache) {
        if (!cache.containsKey(armId)) {
            cache.put(armId, resolveChipCode(armId));
        }
        return cache.get(armId);
    }
}
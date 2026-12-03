package cn.callfans.mobile.server.impl.forest.client.cloud;

import cn.callfans.mobile.api.entities.ArmNodes;
import cn.callfans.mobile.api.enums.DeviceStateEnum;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudBoardQueryItem;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneQueryItem;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 云机节点服务。
 * <p>
 * 云机（{@code mobile_arm_server.chip_code = CLOUD_PHONE}）没有 BMC，节点（板卡）信息
 * 统一来自云 IaaS 开放平台，一块板卡对应 {@code mobile_arm_node} 一条记录：
 * <ul>
 *     <li>节点地址取板卡管理网 IP（{@code board.ipAddress}），与设备表的 node_ip 一致；</li>
 *     <li>核心板 SN 取板卡序列号（{@code board.serialNumber}），IP 对不上时按它兜底匹配；</li>
 *     <li>镜像数量取该板卡上的云机数量；</li>
 *     <li>节点状态跟随板卡上报的在线状态。</li>
 * </ul>
 * 重复同步时按核心板 SN、节点地址匹配已有节点并复用主键，保证只更新不新增。
 *
 * @author everyBody
 */
@Slf4j
@Service
public class CloudPhoneNodeService {

    /**
     * 云机节点名称前缀
     */
    static final String NODE_NAME_PREFIX = "板卡-";

    @Resource
    private CloudPhoneDeviceService cloudPhoneDeviceService;

    /**
     * 拉取云平台板卡并构建云机节点信息。
     *
     * @param armId         云机服务器 ID
     * @param existingNodes 该服务器下已有的节点，用于复用主键与节点编号
     * @return 节点列表（未匹配到已有节点时主键为空，落库时新增）
     */
    public List<ArmNodes> buildNodes(Long armId, List<ArmNodes> existingNodes) {
        List<CloudBoardQueryItem> boards = cloudPhoneDeviceService.listAllBoards();
        if (CollUtil.isEmpty(boards)) {
            log.warn("云平台未查询到板卡，云机服务器[{}]节点不做变更", armId);
            return new ArrayList<>();
        }
        Map<String, List<CloudPhoneQueryItem>> phonesByBoard =
                cloudPhoneDeviceService.groupPhonesByBoard(cloudPhoneDeviceService.listAllPhones());
        // 已有节点按核心板 SN、节点地址建索引，重复同步时复用主键，避免重复插入
        Map<String, ArmNodes> existingBySn = new HashMap<>();
        Map<String, ArmNodes> existingByAddress = new HashMap<>();
        for (ArmNodes node : CollUtil.isEmpty(existingNodes) ? List.<ArmNodes>of() : existingNodes) {
            if (StrUtil.isNotBlank(node.getBoardSn())) {
                existingBySn.put(node.getBoardSn().toLowerCase(), node);
            }
            if (StrUtil.isNotBlank(node.getNodeAddress())) {
                existingByAddress.put(node.getNodeAddress().toLowerCase(), node);
            }
        }
        List<ArmNodes> nodes = new ArrayList<>();
        for (CloudBoardQueryItem board : boards) {
            String boardIp = board.getIpAddress();
            String boardSn = board.getSerialNumber();
            if (StrUtil.isBlank(boardIp) && StrUtil.isBlank(boardSn)) {
                log.warn("云平台板卡[{}]没有 IP 也没有 SN，跳过", board.getBoardCode());
                continue;
            }
            ArmNodes existing = null;
            if (StrUtil.isNotBlank(boardSn)) {
                existing = existingBySn.get(boardSn.toLowerCase());
            }
            if (existing == null && StrUtil.isNotBlank(boardIp)) {
                existing = existingByAddress.get(boardIp.toLowerCase());
            }
            ArmNodes node = new ArmNodes();
            node.setArmId(armId);
            node.setNodeAddress(boardIp);
            node.setNodeMac(board.getMacAddress());
            node.setBoardSn(boardSn);
            node.setSystemName(board.getHostname());
            node.setSystemVersion(board.getOsVersion());
            node.setNodeState(Boolean.TRUE.equals(board.getOnline()) ? DeviceStateEnum.ONLINE : DeviceStateEnum.OFFLINE);
            // 节点下的设备数量即该板卡上的云机数量
            node.setImageNum(phonesByBoard.getOrDefault(board.getBoardCode(), List.of()).size());
            if (existing != null) {
                // 已存在的板卡复用主键与节点编号，重复同步只更新不新增
                node.setId(existing.getId());
                node.setNodeCode(existing.getNodeCode());
                node.setNodeName(StrUtil.isNotBlank(existing.getNodeName())
                        ? existing.getNodeName() : NODE_NAME_PREFIX + nodeKey(board));
            } else {
                node.setNodeName(NODE_NAME_PREFIX + nodeKey(board));
            }
            nodes.add(node);
        }
        log.info("云平台板卡数：[{}]，构建云机节点数：[{}]", boards.size(), nodes.size());
        return nodes;
    }

    /**
     * 板卡唯一标识，优先板卡编码，其次序列号，最后退到管理网 IP。
     *
     * @param board 板卡
     * @return 唯一标识
     */
    private String nodeKey(CloudBoardQueryItem board) {
        if (StrUtil.isNotBlank(board.getBoardCode())) {
            return board.getBoardCode();
        }
        if (StrUtil.isNotBlank(board.getSerialNumber())) {
            return board.getSerialNumber();
        }
        return board.getIpAddress();
    }
}

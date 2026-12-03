package cn.callfans.mobile.server.config.mq.consumer;

import cn.callfans.commons.config.DB;
import cn.callfans.commons.constants.TopicConstants;
import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.api.entities.ArmNodes;
import cn.callfans.mobile.api.entities.ArmServer;
import cn.callfans.mobile.api.service.arm.IArmNodesService;
import cn.callfans.mobile.api.service.arm.param.GetNodesParam;
import cn.callfans.mobile.server.config.mq.envet.ArmEvent;
import cn.callfans.mobile.server.config.mq.product.NodeMQProducer;
import cn.callfans.mobile.server.impl.arm.mapper.ArmServerMapper;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Slf4j
@Component
@DS(DB.CS)
public class ArmEventConsumer {

    @Resource
    private IArmNodesService armNodesService;
    @Resource
    private ArmServerMapper armServerMapper;
    @Resource
    private NodeMQProducer nodeMQProducer;

    @Async // Spring Event 默认在 Producer 发送的线程，通过 @Async 实现异步
    @EventListener
    public void onMessage(ArmEvent armEvent) {
        // 云机（chipCode = CLOUD_PHONE）没有 BMC，节点与设备都来自云 IaaS 开放平台，走云机同步分支
        if (ArmChipEnum.CLOUD_PHONE == armEvent.getChipCode()) {
            syncCloudPhoneNodes(armEvent);
            return;
        }
        List<ArmNodes> nodes;
        try {
            GetNodesParam build = GetNodesParam.builder().nodeUser(armEvent.getNodeUser()).nodePass(armEvent.getNodePasswd()).armId(armEvent.getId())
                    .armIp(armEvent.getAddress()).armPort(armEvent.getArmPort()).chip(armEvent.getChipCode()).build();
            nodes = armNodesService.getNodesByArmIp(build);
        } catch (BusinessException e) {
            log.error("获取节点信息失败");
            armServerMapper.update(Wrappers.lambdaUpdate(ArmServer.class).eq(ArmServer::getId, armEvent.getId())
                    .set(ArmServer::getSyncMsg, e.getMessage()));
            return;
        }
        switch (armEvent.getTopic()) {
            case TopicConstants.ARM_TOPIC_ADD:
                log.info("开始新增服务器:[{}]下节点信息", armEvent.getAddress());
                // 获取node节点信息
                if (armNodesService.saveLinkedBatch(armEvent.getChipCode(), nodes)) {
                    nodeMQProducer.sendNodeMessage(TopicConstants.NODE_TOPIC_ADD,  armEvent.getId(), armEvent.getChipCode(),
                            armEvent.getNodeUser(), armEvent.getNodePasswd());
                }
                break;
            case TopicConstants.ARM_TOPIC_UPDATE:
                log.info("开始更新arm下节点信息");
                this.saveOrUpdateBatchByNodeCode(nodes, armEvent.getId());
                if (null != nodes) {
                    nodeMQProducer.sendNodeMessage(TopicConstants.NODE_TOPIC_UPDATE,  armEvent.getId(), armEvent.getChipCode(),
                            armEvent.getNodeUser(), armEvent.getNodePasswd());
                }
                break;
            default:
                log.info("未知的ArmTopic：{}", armEvent.getTopic());
                break;
        }
        log.info("arm_listener处理信息完成");
    }

    /**
     * 同步云机服务器下的节点与云机设备信息。
     * <p>
     * 云机节点（板卡）来自云 IaaS 开放平台，节点写入 {@code mobile_arm_node}，
     * 板卡下的云机写入 {@code mobile_device}；重复同步只更新不新增。
     *
     * @param armEvent 云机服务器事件
     */
    private void syncCloudPhoneNodes(ArmEvent armEvent) {
        log.info("开始同步云机服务器[{}]下的节点与设备信息", armEvent.getId());
        try {
            armNodesService.syncCloudPhoneNodes(armEvent.getId());
        } catch (Exception e) {
            log.error("同步云机服务器[{}]节点信息失败", armEvent.getId(), e);
            armServerMapper.update(Wrappers.lambdaUpdate(ArmServer.class).eq(ArmServer::getId, armEvent.getId())
                    .set(ArmServer::getSyncMsg, e.getMessage()));
        }
    }

    /**
     * 根据NodeCode将最新的ip信息赋值到数据库先数据中
     * @param nowNodes 实时查询出的节点信息
     * @param armId 用于查询数据库现存储节点信息
     */
    private void saveOrUpdateBatchByNodeCode(List<ArmNodes> nowNodes, Long armId) {
        List<ArmNodes> updateDb = new ArrayList<>();

        List<ArmNodes> targetNodes = armNodesService.getBaseMapper().selectList(new LambdaQueryWrapper<ArmNodes>().eq(ArmNodes::getArmId, armId));
        if (nowNodes != null && !nowNodes.isEmpty()) {
            Map<String, ArmNodes> armNodesMap = nowNodes.stream().collect(Collectors.toMap(ArmNodes::getNodeName, armNodes -> armNodes));
            if (!armNodesMap.isEmpty()) {
                for (int i = 0; i < targetNodes.size(); i++) {
                    ArmNodes targetNode = targetNodes.get(i);
                    ArmNodes nodes = armNodesMap.get(targetNode.getNodeName());
                    armNodesMap.remove(targetNode.getNodeName());
                    if (nodes != null) {
                        if (!nodes.getNodeAddress().equals(targetNode.getNodeAddress())) {
                            targetNode.setNodeAddress(nodes.getNodeAddress());
                            updateDb.add(targetNode);
                        }
                    }
                }
            }
            if (!armNodesMap.isEmpty()) {
                for (Map.Entry<String, ArmNodes> stringArmNodesEntry : armNodesMap.entrySet()) {
                    updateDb.add(stringArmNodesEntry.getValue());
                }
            }
        } else {
            // 若arm变更IP但新ip无法获取节点信息，原节点则变更ip状态为0.0.0.0
            targetNodes.forEach(armNode -> armNode.setNodeAddress("0.0.0.0"));
            updateDb.addAll(targetNodes);
        }
        armNodesService.saveOrUpdateBatch(updateDb);
    }


}

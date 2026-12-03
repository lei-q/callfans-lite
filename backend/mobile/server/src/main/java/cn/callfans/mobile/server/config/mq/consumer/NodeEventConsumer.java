package cn.callfans.mobile.server.config.mq.consumer;

import cn.callfans.commons.config.DB;
import cn.callfans.mobile.server.impl.forest.client.NodeClient;
import cn.callfans.mobile.server.config.mq.envet.MountEvent;
import cn.callfans.mobile.server.config.mq.envet.NodeEvent;
import cn.callfans.mobile.server.config.mq.envet.dto.DisResourcesEventDTO;
import cn.callfans.mobile.server.impl.arm.mapper.ArmNodesMapper;
import cn.callfans.mobile.server.impl.mount.mapper.DiskResourcesRelationMapper;
import cn.callfans.mobile.api.entities.ArmNodes;
import cn.callfans.mobile.api.entities.DiskResourcesRelation;
import cn.callfans.mobile.api.enums.MountState;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.mobile.api.service.device.param.UpdateDeviceParam;
import cn.callfans.commons.constants.TopicConstants;
import cn.callfans.commons.exception.BusinessException;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.SftpException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;

import java.io.IOException;
import java.util.List;

import static cn.callfans.commons.constants.TopicConstants.NODE_MOUNT_INIT;

@Slf4j
@Component
@DS(DB.CS)
public class NodeEventConsumer {

    @Resource
    private IMobileDeviceService mobileDeviceService;
    @Resource
    private ArmNodesMapper armNodesMapper;
    @Resource(name = "mobile-thread")
    private ThreadPoolTaskExecutor threadPoolTaskExecutor;
    @Resource
    private DiskResourcesRelationMapper relationMapper;

    @Async // Spring Event 默认在 Producer 发送的线程，通过 @Async 实现异步
    @EventListener
    public void onMessage(NodeEvent nodeEvent) {
        List<ArmNodes> armNodes = armNodesMapper.selectList(new LambdaQueryWrapper<>(ArmNodes.class).eq(ArmNodes::getArmId, nodeEvent.getArmId()));
        switch (nodeEvent.getTopic()) {
            case TopicConstants.NODE_TOPIC_ADD:
                for (ArmNodes node : armNodes) {
//                    threadPoolTaskExecutor.submitListenable(() -> {
                        UpdateDeviceParam build = UpdateDeviceParam.builder().nodeUser(nodeEvent.getNodeUser())
                                .nodeId(node.getId()).nodeIp(node.getNodeAddress())
                                .nodeCode(node.getNodeCode()).nodePassword(nodeEvent.getNodePassword())
                                .armId(node.getArmId()).proxyIp(node.getNodeProxyIp())
                                .connIp(node.getNodeConnIp()).originalMobile(null).chip(nodeEvent.getChip())
                                .boardSn(node.getBoardSn())
                                .build();
                        try {
                            if (mobileDeviceService.updateDevicesFromNodes(build) >= 1) {
                                log.info("节点【{}：{}】更新成功", node.getNodeCode(), node.getNodeAddress());
                            }
                        } catch (IOException e) {
                            throw new BusinessException(e.getMessage());
                        }
//                    });
                }
                break;
            case TopicConstants.NODE_TOPIC_UPDATE:
                // 暂时不需要做处理
                break;
            default:
                log.info("未知的NodeTopic：{}", nodeEvent.getTopic());
                break;
        }
        log.info("node_listener信息处理完成");
    }


    @Async // Spring Event 默认在 Producer 发送的线程，通过 @Async 实现异步
    @EventListener
    public void onMessage(MountEvent mountEvent) throws JSchException, IOException {
        if (mountEvent.getTopic().equals(NODE_MOUNT_INIT)) {
            log.info("初始化挂载任务开始");
            DisResourcesEventDTO todoRelation = mountEvent.getTodoRelation();
            try {
                NodeClient.installMountServer(mountEvent.getDiskExecRemote(), todoRelation.getDiskResources().getMountDirectory());
            } catch (SftpException e) {
                log.error(e.getMessage());
            }
            // 节点安装nft-client
            DiskResourcesRelation diskResourcesRelation = todoRelation.getDiskResourcesRelation();
            try {
                diskResourcesRelation.setMountState(MountState.FAIL);
                Boolean b = NodeClient.installMountClient(mountEvent.getNodeExecRemote(), diskResourcesRelation.getMountDirectoryRoute(),
                        todoRelation.getDiskResourcesRelation().getMountLink());
                if (b) {
                    log.info("磁盘：{} 挂载 nft-client 成功", mountEvent.getNodeExecRemote().getHost());
                    diskResourcesRelation.setMountState(MountState.SUCCESS);
                }
            } catch (Exception e) {
                log.error(e.getMessage());
                diskResourcesRelation.setFailMsg(e.getMessage());
            }
            relationMapper.updateById(diskResourcesRelation);
            log.info("挂载任务结束");
        }
    }
}

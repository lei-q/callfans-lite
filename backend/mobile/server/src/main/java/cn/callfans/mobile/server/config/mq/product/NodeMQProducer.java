package cn.callfans.mobile.server.config.mq.product;

import cn.callfans.mobile.server.config.mq.envet.MountEvent;
import cn.callfans.mobile.server.config.mq.envet.NodeEvent;
import cn.callfans.commons.enums.ArmChipEnum;
import jakarta.annotation.Resource;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Component;

/**
 * @描述：节点消息 Producer
 * @創建人： Harman/Kardon
 * @創建時間：2024年10月16日 16:07
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Component
public class NodeMQProducer {

    @Resource
    private ApplicationContext applicationContext;

    /**
     * 发送节点更新消息
     * @param armId 服务器编号
     * @param chipCode 芯片编号
     * @param nodeUser 节点用户
     * @param nodePasswd 节点用户密码
     * @param topic add/update
     */
    public void sendNodeMessage(String topic, Long armId, ArmChipEnum chipCode, String nodeUser, String nodePasswd) {
        NodeEvent build = NodeEvent.builder().armId(armId).chip(chipCode)
                .nodeUser(nodeUser).nodePassword(nodePasswd).topic(topic)
                .build();
        applicationContext.publishEvent(build);
    }

    public void sendNodeMessage(MountEvent event) {
        applicationContext.publishEvent(event);
    }
}

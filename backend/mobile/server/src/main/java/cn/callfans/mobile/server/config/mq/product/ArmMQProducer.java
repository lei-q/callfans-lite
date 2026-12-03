package cn.callfans.mobile.server.config.mq.product;

import cn.callfans.mobile.server.config.mq.envet.ArmEvent;
import cn.callfans.commons.enums.ArmChipEnum;
import jakarta.annotation.Resource;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Component;

/**
 * @描述：服务器消息 producer
 * @創建人： Harman/Kardon
 * @創建時間：2024年10月16日 16:07
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Component
public class ArmMQProducer {

    @Resource
    private ApplicationContext applicationContext;

    /**
     * 发送服务器更新消息
     * @param armId 服务器编号
     * @param armIp 服务器地址
     * @param chipCode 芯片编号
     * @param nodeUser 节点用户
     * @param nodePasswd 节点用户密码
     * @param topic add/update
     * @param armPort 服务器BMC端口
     */
    public void sendArmMessage(String topic, Long armId, String armIp, ArmChipEnum chipCode, String nodeUser, String nodePasswd, String armPort) {
        ArmEvent build = ArmEvent.builder().id(armId).address(armIp).chipCode(chipCode)
                .nodeUser(nodeUser).nodePasswd(nodePasswd).topic(topic).armPort(armPort)
                .build();
        applicationContext.publishEvent(build);
    }
}

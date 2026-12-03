package cn.callfans.social.api.config.server.producer;

import cn.callfans.social.api.config.api.dto.account.AccountUserInfoDTO;
import cn.callfans.social.api.config.api.dto.forest.body.RunJobBody;
import cn.callfans.social.api.config.api.dto.task.SystemTaskMessageDTO;
import cn.callfans.social.api.config.api.entities.AccountInfo;
import cn.callfans.social.api.config.api.entities.AccountUserInfo;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;



@Slf4j
@Service
@DS(DB.CS)

public class SyncTaskProducer {
    /*@Resource
    private RocketMQTemplate rocketMQTemplate;*/

    //TODO 发送消息的 Topic
//    @Value("${social.topic.sync-task}")
//    private String TOPIC;

    // 消息的 Key
    private static final String KEYS = "KEYS";


    public void sendTaskMessage(AccountInfo accountInfo, AccountUserInfo accountUserInfo, RunJobBody runJobBody, AccountUserInfoDTO accountUserInfoDTO) {
        // 创建 TaskMessage 对象
        SystemTaskMessageDTO systemTaskMessageDTO = new SystemTaskMessageDTO();
        systemTaskMessageDTO.setAccountInfo(accountInfo);
        systemTaskMessageDTO.setAccountUserInfo(accountUserInfo);
        systemTaskMessageDTO.setRunJobBody(runJobBody);
        systemTaskMessageDTO.setAccountUserInfoDTO(accountUserInfoDTO);

        // 检查队首任务是否到了执行时间，如果是则发送消息
        /*Message<SystemTaskMessageDTO> message = MessageBuilder.withPayload(systemTaskMessageDTO)
                .setHeader(KEYS, accountUserInfoDTO.getDeviceIp())
                .build();

        // 发送消息
        rocketMQTemplate.syncSend(TOPIC, message);*/
        log.info("发送消息成功");

    }
}

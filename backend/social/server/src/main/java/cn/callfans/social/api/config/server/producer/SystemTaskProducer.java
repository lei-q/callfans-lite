package cn.callfans.social.api.config.server.producer;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.dto.forest.body.RunJobBody;
import cn.callfans.social.api.config.api.dto.task.SystemTaskMessageDTO;
import cn.callfans.social.api.config.api.dto.task.TaskDTO;
import cn.callfans.social.api.config.api.entities.DispatchJobTask;
import cn.callfans.social.api.config.api.entities.DynamicForm;
import cn.callfans.social.api.config.api.entities.SystemTask;
import cn.callfans.social.api.config.api.entities.SystemTaskLog;
import com.baomidou.dynamic.datasource.annotation.DS;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;


@Slf4j
@Service
@DS(DB.CS)
public class SystemTaskProducer {

    @Resource
    private ApplicationEventPublisher applicationEventPublisher;


    public void sendTaskMessage(TaskDTO taskDTO, SystemTask systemTask, RunJobBody runJobBody, String deviceId, DynamicForm dynamicForm, Long userId, SystemTaskLog systemTaskLog, DispatchJobTask dispatchJobTask) {
        // 创建 TaskMessage 对象
        SystemTaskMessageDTO systemTaskMessage = new SystemTaskMessageDTO();
        systemTaskMessage.setTaskDTo(taskDTO);
        systemTaskMessage.setSystemTask(systemTask);
        systemTaskMessage.setRunJobBody(runJobBody);
        systemTaskMessage.setDeviceId(deviceId);
        systemTaskMessage.setDynamicForm(dynamicForm);
        systemTaskMessage.setUserId(userId);
        systemTaskMessage.setSystemTaskLog(systemTaskLog);
        systemTaskMessage.setDispatchJobTask(dispatchJobTask);

        applicationEventPublisher.publishEvent(systemTaskMessage);
        log.info("发送消息成功");

    }
}

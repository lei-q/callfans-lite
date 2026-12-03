package cn.callfans.social.api.config.server.impl.dispatch.strategy;

import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.enums.ProjectBusinessEnum;
import cn.callfans.social.api.config.api.service.dispatch.EventExecutionStrategy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class ChatGroupExecutionStrategy implements EventExecutionStrategy {

    @Override
    public void execute(DispatchEvent event, DispatchProject project) {
        log.info("聊天群聊维护事件开始执行, eventId={}, projectId={}", event.getId(), project.getId());
    }

    @Override
    public boolean supports(DispatchEvent event, DispatchProject project) {
//        return ProjectBusinessEnum.CHAT_GROUP_MAINTENANCE == project.getBusiness();
        return true;
    }
}

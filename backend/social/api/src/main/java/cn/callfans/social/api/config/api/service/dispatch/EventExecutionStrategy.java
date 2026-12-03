package cn.callfans.social.api.config.api.service.dispatch;

import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.entities.DispatchProject;

public interface EventExecutionStrategy {

    void execute(DispatchEvent event, DispatchProject project);

    boolean supports(DispatchEvent event, DispatchProject project);
}

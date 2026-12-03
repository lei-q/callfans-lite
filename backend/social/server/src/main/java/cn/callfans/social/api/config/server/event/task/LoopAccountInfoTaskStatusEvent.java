package cn.callfans.social.api.config.server.event.task;

import com.gy.event.ApplicationDelayedEvent;

public class LoopAccountInfoTaskStatusEvent extends ApplicationDelayedEvent {
    public LoopAccountInfoTaskStatusEvent(AccountInfoTaskStatusEventSource source) {
        super(source);
    }
    public LoopAccountInfoTaskStatusEvent(AccountInfoTaskStatusEventSource source, long delaySeconds) {
        super(source, delaySeconds);
    }
}

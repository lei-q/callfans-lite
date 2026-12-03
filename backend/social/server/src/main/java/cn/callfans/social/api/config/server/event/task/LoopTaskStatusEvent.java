package cn.callfans.social.api.config.server.event.task;

import com.gy.event.ApplicationDelayedEvent;

public class LoopTaskStatusEvent extends ApplicationDelayedEvent {
    public LoopTaskStatusEvent(TaskStatusEventSource source) {
        super(source);
    }
    public LoopTaskStatusEvent(TaskStatusEventSource source, long delaySeconds) {
        super(source, delaySeconds);
    }
}

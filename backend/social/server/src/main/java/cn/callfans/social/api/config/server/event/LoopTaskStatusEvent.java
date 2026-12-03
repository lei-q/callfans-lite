package cn.callfans.social.api.config.server.event;

import cn.callfans.social.api.config.server.event.task.TaskStatusEventSource;
import com.gy.event.ApplicationDelayedEvent;


/**
 * 轮询发帖任务状态事件
 * @author lay
 */
public class LoopTaskStatusEvent extends ApplicationDelayedEvent {
    public LoopTaskStatusEvent(TaskStatusEventSource source) {
        super(source);
    }
    public LoopTaskStatusEvent(TaskStatusEventSource source, long delaySeconds) {
        super(source, delaySeconds);
    }
}

package cn.callfans.social.api.config.server.event;

import com.gy.event.ApplicationDelayedEvent;

import java.util.function.Consumer;

/**
 * 任务延时执行事件
 * @author lay
 */
public class PostTaskDelayedExecutionEvent extends ApplicationDelayedEvent {
    public PostTaskDelayedExecutionEvent(Consumer source) {
        super(source);
    }

    public PostTaskDelayedExecutionEvent(Consumer source, long delaySeconds) {
        super(source, delaySeconds);
    }
}

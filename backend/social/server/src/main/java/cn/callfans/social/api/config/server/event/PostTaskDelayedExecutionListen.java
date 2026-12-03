package cn.callfans.social.api.config.server.event;

import lombok.SneakyThrows;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.util.function.Consumer;

/**
 * 任务延时执行监听
 */
@Component
public class PostTaskDelayedExecutionListen {
    @SneakyThrows
    @Async("listenEventThreadPool")
    @EventListener
    public void listenPostTaskDelayedExecutionEvent(PostTaskDelayedExecutionEvent event) {

        Consumer consumer = (Consumer) event.getSource();

        consumer.accept(null);

    }
}

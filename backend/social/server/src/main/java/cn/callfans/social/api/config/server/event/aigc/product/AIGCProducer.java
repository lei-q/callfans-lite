package cn.callfans.social.api.config.server.event.aigc.product;

import cn.callfans.social.api.config.api.enums.AigcExecSource;
import cn.callfans.social.api.config.server.event.aigc.param.CancelTask;
import cn.callfans.social.api.config.server.event.aigc.param.StartTask;
import jakarta.annotation.Resource;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Component;

import static cn.callfans.social.api.config.api.enums.AigcExecSource.TEXT_LIBRARY;

/**
 * @描述：执行AIGC任务命令
 * @創建人： Harman/Kardon
 * @創建時間：2025年08月26日 14:04
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Component
public class AIGCProducer {

    @Resource
    private ApplicationContext applicationContext;

    /**
     * 发送开始执行ai任务消息
     * @param startTask 模板库
     */
    public void sendStartMessage(StartTask startTask) {
//        StartTask build = StartTask.builder().tempId(tempId).execSource(source).build();
        applicationContext.publishEvent(startTask);
    }

    /**
     * 发送取消执行ai任务消息
     * @param tempId 模板库编号
     */
    public void sendCancelMessage(Object execId, AigcExecSource source) {
        switch (source) {
            case TEMPLATE -> {
                CancelTask build = CancelTask.builder().tempId((Long) execId)
                        .build();
                applicationContext.publishEvent(build);
            }
            case TEXT_LIBRARY -> {
                CancelTask build = CancelTask.builder().textId(execId.toString())
                        .build();
                applicationContext.publishEvent(build);
            }
        }
    }
}

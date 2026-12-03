package cn.callfans.social.api.config.server.producer;

import cn.callfans.commons.utils.bean.PropertyUtils;
import cn.callfans.framework.cache.RedisUtil;
import cn.callfans.social.api.config.api.entities.AigcExecDetail;
import cn.callfans.social.api.config.api.entities.CancelAigcExecDetail;
import cn.callfans.social.api.config.api.entities.SyncAigcExecDetail;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.util.Objects;
/**
 * @描述：ai任务消息发送
 * @創建人： Harman/Kardon
 * @創建時間：2025年08月28日 10:11
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Slf4j
@Component
public class AigcTaskProducer {

    @Resource
    private RedisUtil redisUtil;

    /*@Resource
    private RocketMQTemplate rocketMQTemplate;*/

    @Value("${ai.task.start.topic:AI_TASK_START_TOPIC}")
    private String aiTaskStartTopic;
    @Value("${ai.task.sync.topic:AI_TASK_SYNC_TOPIC}")
    private String aiTaskSyncTopic;
    @Value("${ai.task.cancel.topic:AI_TASK_CANCEL_TOPIC}")
    private String aiTaskCancelTopic;
    @Resource
    private ApplicationEventPublisher applicationEventPublisher;

    /**
     * 发送开始ai任务执行消息
     * @param redisKey
     */
    public void sendStartMessage(String redisKey) {
        AigcExecDetail taskDetail = PropertyUtils.copy(redisUtil.get(redisKey), AigcExecDetail.class);
       /* Message<AigcExecDetail> message = MessageBuilder.withPayload(taskDetail).build();
        rocketMQTemplate.syncSend(aiTaskStartTopic, message);*/
        applicationEventPublisher.publishEvent(taskDetail);
    }

    /**
     * 发送同步ai任务执行消息
     * @param redisKey
     */
    public void sendSyncMessage(String redisKey, String componentId) throws InterruptedException {
        SyncAigcExecDetail detail = PropertyUtils.toBean(redisUtil.get(redisKey), SyncAigcExecDetail.class);
        if (Objects.nonNull(detail)) {
            applicationEventPublisher.publishEvent(detail);
        }
    }

    /**
     * 发送取消任务
     * @param redisKey
     */
    public void sendCancelMessage(String redisKey) {
        CancelAigcExecDetail detail = PropertyUtils.toBean(redisUtil.get(redisKey), CancelAigcExecDetail.class);
        if (Objects.nonNull(detail)) {
            applicationEventPublisher.publishEvent(detail);
        }
    }

}

package cn.callfans.social.api.config.server.consumer;

import cn.callfans.framework.cache.RedisUtil;
import cn.callfans.social.api.config.api.comfyui.client.runninghub.req.HubDefaultParam;
import cn.callfans.social.api.config.api.comfyui.client.runninghub.rlt.HubBaseResponse;
import cn.callfans.social.api.config.api.comfyui.enums.RunningHubError;
import cn.callfans.social.api.config.api.entities.CancelAigcExecDetail;
import cn.callfans.social.api.config.api.entities.TemplateExecutionRecord;
import cn.callfans.social.api.config.api.entities.TextLibrary;
import cn.callfans.social.api.config.api.enums.AigcExecSource;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.enums.TemplateStatusEnum;
import cn.callfans.social.api.config.api.repository.TemplateExecutionRecordRepository;
import cn.callfans.social.api.config.api.repository.TextLibraryRepository;
import cn.callfans.social.api.config.server.comfyui.client.ComfyuiClient;
import cn.callfans.social.api.config.server.comfyui.client.RunningHubClient;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import lombok.SneakyThrows;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Objects;

import static cn.hutool.json.JSONUtil.parse;

/**
 * @描述：ai任务消息取消
 * @創建人： Harman/Kardon
 * @創建時間：2025年08月28日 10:11
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Component
/*@RocketMQMessageListener( // 重点：添加 @RocketMQMessageListener 注解，声明消费的 topic
        topic ="${ai.task.cancel.topic:AI_TASK_CANCEL_TOPIC}",
        consumerGroup = "${ai.task.cancel.consumer-group:AI_TASK_CANCEL_GROUP}",
        messageModel = MessageModel.CLUSTERING // 设置为广播模式，保证每个实例都能收到消息
)*/
public class AigcTaskCancelConsumer /*implements RocketMQListener<AigcExecDetail> */{
    private static final Logger LOGGER = LoggerFactory.getLogger(AigcTaskCancelConsumer.class);
    @Resource
    private RedisUtil redisUtil;
    @Resource
    private TemplateExecutionRecordRepository templateExecutionRecordRepository;
    @Resource
    private RunningHubClient runningHubClient;
    @Resource
    private ComfyuiClient comfyuiClient;
    @Value("${callfans.runningHub.accKey:}")
    private String runningHunAccKey;
    @Resource
    private TextLibraryRepository textLibraryRepository;

    @EventListener
    @SneakyThrows
    public void onMessage(CancelAigcExecDetail message) {
        LOGGER.info("开始执行取消任务执行， {}", message.getTaskId());
        TemplateExecutionRecord record = templateExecutionRecordRepository.getById(message.getRecordId());
        CancelAigcExecDetail comfyuiTaskResult = null;
        switch (message.getEngineType()) {
            case RUNNING_HUB -> {
                comfyuiTaskResult = cancelRunningHubTask(message);
            }
            case COMFYUI -> {
                comfyuiTaskResult = cancelComfyuiTask(message);
            }
        }
        record.setEndTime(LocalDateTime.now());
        if (Objects.nonNull(comfyuiTaskResult)) {
//            redisUtil.del(message.getCacheKey());
            record.setExecutionStatus(TemplateStatusEnum.CANCEL);
            record.setEndTime(LocalDateTime.now());
            if (CollUtil.isNotEmpty(record.getExecDetail())) {
                record.getExecDetail().add(comfyuiTaskResult);
            } else {
                record.setExecDetail(new ArrayList<>());
                record.getExecDetail().add(comfyuiTaskResult);
            }
            updateCacheKey(comfyuiTaskResult.getCacheKey(), comfyuiTaskResult);
            record.setFailureReason("用户手动取消任务执行");
            if (templateExecutionRecordRepository.getService().updateById(record)) {
                if (AigcExecSource.TEXT_LIBRARY.name().equals(record.getExecSource())) {
                    // 维护文本库状态
                    TextLibrary text = textLibraryRepository.getById(record.getExecId());
                    if (Objects.nonNull(text)) {
                        text.setExecState(TaskStatusEnum.CANCEL.name());
                        text.setErrorMsg("用户手动取消任务");
                        textLibraryRepository.updateById(text);
                    }
                }
            }
        }
        LOGGER.info("取消任务结束");
    }

    /**
     * 取消comfyui任务
     * @param detail
     * @return
     */
    private CancelAigcExecDetail cancelComfyuiTask(CancelAigcExecDetail detail) {
        if (StrUtil.isNotEmpty(detail.getTaskId())) {
            comfyuiClient.interrupt();
        }
        detail.setComponentResultFlag(TaskStatusEnum.CANCEL);
        detail.setErrorMsg("用户手动取消任务");
        return detail;
    }

    /**
     * 取消runningHub任务
     * @param detail
     * @return
     */
    private CancelAigcExecDetail cancelRunningHubTask(CancelAigcExecDetail detail) {
        String errorMes = "runningHub未知的异常";
        if (StrUtil.isNotEmpty(detail.getTaskId())) {
            detail.setComponentResultFlag(TaskStatusEnum.CANCEL);
            detail.setErrorMsg("用户手动取消任务");
            HubBaseResponse cancel = runningHubClient.cancel(HubDefaultParam.builder().apiKey(runningHunAccKey).taskId(detail.getTaskId()).build());
            if (cancel.getCode() == 0) {
                // 取消成功
                return detail;
            }
            RunningHubError runningHubError = RunningHubError.getRunningHubError(cancel.getCode());
            if (Objects.nonNull(runningHubError)) {
                errorMes = runningHubError.getErrorMsg();
            }
        }
        throw new RuntimeException(errorMes);
    }

    /**
     * 更新缓存信息
     * @param cacheKey
     */
    private void updateCacheKey(String cacheKey, Object detail) {
        // 更新记录到同步缓存任务中
        redisUtil.del(cacheKey);
        redisUtil.set(cacheKey, parse(detail));
    }
}

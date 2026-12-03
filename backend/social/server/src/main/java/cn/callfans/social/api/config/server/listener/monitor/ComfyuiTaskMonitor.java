package cn.callfans.social.api.config.server.listener.monitor;

import cn.callfans.framework.cache.RedisUtil;
import cn.callfans.social.api.config.api.comfyui.client.rlt.PromptRlt;
import cn.callfans.social.api.config.server.comfyui.mq.envet.ComfyuiStartEvent;
import cn.callfans.social.api.config.server.comfyui.mq.envet.ComfyuiSyncEvent;
import cn.callfans.social.api.config.server.comfyui.websocket.event.AbstractEvent;
import cn.callfans.social.api.config.api.enums.ComfyuiTask;
import cn.callfans.social.api.config.api.enums.TemplateStatusEnum;
import cn.callfans.social.api.config.api.repository.TemplateExecutionRecordRepository;
import cn.callfans.social.api.config.api.repository.TemplateLibraryRepository;
import cn.callfans.social.api.config.api.repository.TextLibraryRepository;
import cn.callfans.social.api.config.api.entities.TemplateExecutionRecord;
import cn.callfans.social.api.config.api.entities.TemplateLibrary;
import cn.callfans.social.api.config.api.entities.TextLibrary;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import jakarta.annotation.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.lang.reflect.Field;
import java.time.LocalDateTime;
import java.util.Date;
import java.util.Map;
import java.util.Objects;

import static cn.callfans.social.api.config.server.comfyui.websocket.event.AbstractEvent.COMFYUI_LOCK;
import static cn.callfans.social.api.config.api.enums.TaskStatusEnum.*;
import static cn.callfans.social.api.config.api.utils.RedisKeyUtils.SYNC_TEXT_LIB_TEMPLATE;

/**
 * @描述：comfyui监听器
 * @創建人： Harman/Kardon
 * @創建時間：2025年05月14日 15:26
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Component
public class ComfyuiTaskMonitor {

    private static final Logger logger = LoggerFactory.getLogger(ComfyuiTaskMonitor.class);

    @Resource
    private TextLibraryRepository repository;
    @Resource
    private RedisUtil redisUtil;
    @Resource
    private TemplateExecutionRecordRepository templateRecordRepository;
    @Resource
    private TemplateLibraryRepository templateLibraryRepository;

    /**
     * 异步消费监听器信息
     * @param comfyuiEvent
     */
    @Async
    @EventListener
    public void onMessage(ComfyuiStartEvent comfyuiEvent) {
        logger.info("开始执行aigc文案生成，task：{}, id:{}", comfyuiEvent.getEvent().getComfyuiTask(), comfyuiEvent.getClientId());
        TextLibrary inQueueTask = repository.getById(comfyuiEvent.getClientId());
        AbstractEvent event = comfyuiEvent.getEvent();
        try {
            if (!event.aigcIsInRunning()) {
                logger.info("comfyui 开始执行任务：{}", JSONUtil.toJsonStr(inQueueTask));
                PromptRlt prompt = event.getComfyuiClient().prompt(comfyuiEvent.getPromptBody());
                logger.info("comfyui 返回结果 ：{}", JSONUtil.toJsonStr(prompt));

                if (CollUtil.isNotEmpty(prompt.getError())) {
                    logger.info("调用comfyui生成文案失败:{}", prompt.getError());
                    inQueueTask.setExecState(FAIL.getName());
                    inQueueTask.setErrorMsg(prompt.getError().toString());
                } else {
                    logger.info("调用aigc文案生成成功");
                    inQueueTask.setExecState(IN_EXECUTION.getName());
                    logger.info("调用 comfyui 任务成功：{}", prompt.getPrompt_id());
                    switch (event.getComfyuiTask()) {
                        case CUSTOM_SM -> {
                            inQueueTask.setPromptId(prompt.getPrompt_id());
                            inQueueTask.setQueueNum(prompt.getNumber());
                        }
                        case IMAGE_2_TEXT -> {
                            inQueueTask.setThirdPromptId(prompt.getPrompt_id());
                            inQueueTask.setThirdQueueNum(prompt.getNumber());
                        }
                        case TITLE_HASHTAGS_MAIN -> {
                            inQueueTask.setNextPromptId(prompt.getPrompt_id());
                            inQueueTask.setNextQueueNum(prompt.getNumber());
                        }
                    }
                }
            } else {
                redisUtil.del(COMFYUI_LOCK);
            }
        } catch (Exception e) {
            logger.info("调用 comfyui 任务失败：{}", e.getMessage());
            redisUtil.del(COMFYUI_LOCK);
            inQueueTask = repository.unlock(comfyuiEvent.getClientId());
            inQueueTask.setExecState(FAIL.getName());
            inQueueTask.setErrorMsg(e.getMessage());
            // 同步模板库执行记录状态
            String syncKey = SYNC_TEXT_LIB_TEMPLATE.concat(comfyuiEvent.getClientId());
            if (redisUtil.hasKey(syncKey)) {
                TemplateExecutionRecord byId = templateRecordRepository.getById(redisUtil.get(syncKey).toString());
                byId.setExecutionStatus(TemplateStatusEnum.FAIL);
                byId.setEndTime(LocalDateTime.now());
                if (templateRecordRepository.getService().updateById(byId)) {
                    redisUtil.del(syncKey);
                    TemplateLibrary templateLibrary = templateLibraryRepository.getById(byId.getTemplateLibraryId());
                    if (Objects.nonNull(templateLibrary)) {
                        templateLibraryRepository.getService().update(Wrappers.lambdaUpdate(TemplateLibrary.class)
                                .set(TemplateLibrary::getLastEndTime, LocalDateTime.now())
                                .eq(TemplateLibrary::getId, templateLibrary.getId()));
                    }
                }
            }
        } finally {
            logger.info("调用 comfyui 任务结束：{}", comfyuiEvent.getClientId());
            inQueueTask.setIsLock(false);
            repository.updateById(inQueueTask);
        }
    }

    /**
     * 异步消费监听器信息
     * @param comfyuiEvent
     */
    @Async
    @EventListener
    public void onComfyuiSyncMessage(ComfyuiSyncEvent comfyuiEvent) throws IllegalAccessException {
        this.syncComfyuiTask(ComfyuiSyncEvent.builder().event(comfyuiEvent.getEvent())
                .clientId(comfyuiEvent.getClientId())
                .promptId(comfyuiEvent.getPromptId())
                .queueNum(comfyuiEvent.getQueueNum()).build());
    }

    /**
     * 同步comfyui任务结果
     * @throws IllegalAccessException
     */
    private void syncComfyuiTask(ComfyuiSyncEvent syncEvent) throws IllegalAccessException {
        logger.info("开始同步aigc文案结果，task：{}, id:{}, aigc_prompt_id :{}", syncEvent.getEvent().getComfyuiTask(), syncEvent.getClientId(), syncEvent.getPromptId());
        TextLibrary startTextLibrary = repository.getById(syncEvent.getClientId());
        JSONObject obj = JSONUtil.createObj();
        obj.putByPath("data.prompt_id", syncEvent.getPromptId());
        syncEvent.getEvent().setClientId(syncEvent.getClientId());
        try {
            syncEvent.getEvent().callback(obj);
        } catch (Exception e) {
            logger.error("comfyui 服务异常，请检查");
            redisUtil.del(COMFYUI_LOCK);
            repository.unlock(syncEvent.getClientId());
            return;
        }
        if (syncEvent.getEvent().isError()) {
            redisUtil.del(COMFYUI_LOCK);
            startTextLibrary.setExecState(FAIL.getName());
            startTextLibrary.setIsLock(false);
            startTextLibrary.setErrorMsg("aigc生成文案失败: " + syncEvent.getEvent().getComfyuiTask().getTaskName());
            repository.updateById(startTextLibrary);
            return;
        }
        boolean inRunning = syncEvent.getEvent().aigcIsInRunning();
        Map<String, String> result = syncEvent.getEvent().getResult();
        if (result.isEmpty() && inRunning) {
            logger.info("aigc文案仍在执行中，task：{}, id:{}", syncEvent.getEvent().getComfyuiTask(), syncEvent.getClientId());
            repository.unlock(syncEvent.getClientId());
            return;
        } else if (!inRunning) {
            logger.info("aigc文案执行结束，task：{}, id:{}", syncEvent.getEvent().getComfyuiTask(), syncEvent.getClientId());
            redisUtil.del(COMFYUI_LOCK);
            if (result.isEmpty()) {
                logger.info("aigc文案仍在执行失败，task：{}, id:{}", syncEvent.getEvent().getComfyuiTask(), syncEvent.getClientId());
                startTextLibrary.setExecState(FAIL.getName());
                startTextLibrary.setIsLock(false);
                startTextLibrary.setErrorMsg("aigc 执行记录丢失");
                repository.updateById(startTextLibrary);
                return;
            }
        }
        try {
            logger.info("开始获取结果 result：{} ", JSONUtil.toJsonStr(result));
            for (Field filed : startTextLibrary.getClass().getDeclaredFields()) {
                if (result.containsKey(filed.getName())) {
                    filed.setAccessible(true);
                    filed.set(startTextLibrary, result.get(filed.getName()));
                }
            }
            startTextLibrary.setGenerationTime(new Date());
            startTextLibrary.setIsLock(false);
            startTextLibrary.setExecState(SUCCESS.getName());
        } catch (Exception e) {
           logger.error("读取aigc文案失败，{}:{}", startTextLibrary.getId(), e.getMessage());
            startTextLibrary.setExecState(FAIL.getName());
            startTextLibrary.setIsLock(false);
        } finally {
            if (syncEvent.getEvent().hasNext()) {
                startTextLibrary.setComfyuiTask(syncEvent.getEvent().getNext());
                if (ComfyuiTask.CREATE_IMAGE.equals(startTextLibrary.getComfyuiTask())) {
                    startTextLibrary.setExecState(IN_EXECUTION.getName());
                }
            }
            repository.updateBatchWithState(startTextLibrary);
        }
        if (syncEvent.getEvent().isKeepRunning()) {
            logger.info("开始执行下个任务，当前任务类型: {} ", syncEvent.getEvent().getComfyuiTask());
            syncEvent.getEvent().doNext();
        } else {
            // 同步模板库执行记录状态
            String syncKey = SYNC_TEXT_LIB_TEMPLATE.concat(syncEvent.getClientId());
            if (redisUtil.hasKey(syncKey)) {
                TemplateExecutionRecord byId = templateRecordRepository.getById(redisUtil.get(syncKey).toString());
                byId.setExecutionStatus(TemplateStatusEnum.SUCCESS);
                if (TemplateStatusEnum.FAIL.getName().equals(startTextLibrary.getExecState())) {
                    byId.setExecutionStatus(TemplateStatusEnum.FAIL);
                }
                byId.setEndTime(LocalDateTime.now());
                if (templateRecordRepository.getService().updateById(byId)) {
                    redisUtil.del(syncKey);
                    TemplateLibrary templateLibrary = templateLibraryRepository.getById(byId.getTemplateLibraryId());
                    if (Objects.nonNull(templateLibrary)) {
                        templateLibraryRepository.getService().update(Wrappers.lambdaUpdate(TemplateLibrary.class)
                                .set(TemplateLibrary::getLastEndTime, LocalDateTime.now())
                                .set(TemplateLibrary::getExecutionTimes, templateLibrary.getExecutionTimes()+1)
                                .eq(TemplateLibrary::getId, templateLibrary.getId()));
                    }
                }
            }
        }
        logger.info("当前任务类型{}:{} 成功结束", syncEvent.getEvent().getComfyuiTask(), syncEvent.getClientId());
    }
}

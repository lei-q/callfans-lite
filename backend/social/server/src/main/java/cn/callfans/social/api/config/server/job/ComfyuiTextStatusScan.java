package cn.callfans.social.api.config.server.job;

import cn.callfans.framework.cache.RedisUtil;
import cn.callfans.social.api.config.api.comfyui.dto.PromptBody;
import cn.callfans.social.api.config.api.dto.template.TemplateLibraryExecuteDTO;
import cn.callfans.social.api.config.api.entities.MaterialLibrary;
import cn.callfans.social.api.config.api.entities.TemplateExecutionRecord;
import cn.callfans.social.api.config.api.entities.TemplateLibrary;
import cn.callfans.social.api.config.api.entities.TextLibrary;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.enums.TemplateStatusEnum;
import cn.callfans.social.api.config.api.repository.MaterialLibraryRepository;
import cn.callfans.social.api.config.api.repository.TemplateExecutionRecordRepository;
import cn.callfans.social.api.config.api.repository.TemplateLibraryRepository;
import cn.callfans.social.api.config.api.repository.TextLibraryRepository;
import cn.callfans.social.api.config.api.service.template.TemplateService;
import cn.callfans.social.api.config.server.comfyui.mq.envet.ComfyuiStartEvent;
import cn.callfans.social.api.config.server.comfyui.mq.envet.ComfyuiSyncEvent;
import cn.callfans.social.api.config.server.comfyui.mq.product.ComfyuiTaskProduct;
import cn.callfans.social.api.config.server.comfyui.websocket.event.AbstractEvent;
import cn.callfans.social.api.config.server.comfyui.websocket.event.param.EventParam;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import jakarta.annotation.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;

import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static cn.callfans.commons.enums.BusinessStatus.FAIL;
import static cn.callfans.commons.enums.BusinessStatus.SUCCESS;
import static cn.callfans.social.api.config.api.enums.ComfyuiTask.CREATE_IMAGE;
import static cn.callfans.social.api.config.api.enums.ComfyuiTask.IMAGE_2_TEXT;
import static cn.callfans.social.api.config.api.enums.TaskStatusEnum.IN_QUEUE;
import static cn.callfans.social.api.config.api.enums.TextThemeSettings.L;
import static cn.callfans.social.api.config.api.enums.TextThemeSettings.R;
import static cn.callfans.social.api.config.server.comfyui.websocket.event.AbstractEvent.COMFYUI_LOCK;
import static cn.hutool.json.JSONUtil.parse;

/**
 * @描述：文本库状态扫描
 * @創建人： Harman/Kardon
 * @創建時間：2025年05月19日 10:02
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Component
public class ComfyuiTextStatusScan {

    private static final Logger logger = LoggerFactory.getLogger(ComfyuiTextStatusScan.class);

    @Value("${gy.oss.endpoint:http://minio-sc:9000}")
    private String minioAddress;
    @Resource
    private RedisUtil redisUtil;
    @Resource
    private TextLibraryRepository textLibraryRepository;
    @Resource
    private TemplateService templateService;
    @Resource
    private TemplateLibraryRepository templateLibraryRepository;
    @Resource
    private TemplateExecutionRecordRepository templateExecutionRecordRepository;
    @Resource
    private MaterialLibraryRepository materialService;
    @Resource
    private ComfyuiTaskProduct comfyuiTaskProduct;
    @Resource(name = "social-thread")
    private ThreadPoolTaskExecutor threadPool;

    /**
     * 扫描队列中文本库任务
     */
    @Scheduled(cron = "*/10 * * * * ?")
    public void in_queueScan() {
        logger.info("扫描队列中文本库任务");
        TextLibrary inQueueTask = textLibraryRepository.getOne(Wrappers.lambdaQuery(TextLibrary.class).eq(TextLibrary::getExecState, IN_QUEUE)
                        .eq(TextLibrary::getThemeSettings, R)
                        .eq(TextLibrary::getComfyuiTask, IMAGE_2_TEXT)
                        .eq(TextLibrary::getIsLock, false)
                .orderByAsc(TextLibrary::getCreateTime).last("LIMIT 1"));
        if (inQueueTask != null) {
            inQueueTask = textLibraryRepository.lock(inQueueTask.getId());
            inQueueTask = textLibraryRepository.clearComfyuiHistory(inQueueTask.getId(), inQueueTask.getSource());
            logger.info("任务开始执行");
            this.doComfyuiTask(inQueueTask);
        }
        logger.info("扫描队列中文本库任务结束");
    }

    /**IN_EXECUTION
     * 扫描执行中中文本库任务
     */
    @Scheduled(cron = "*/33 * * * * ?")
    public void in_executionScan() {
        logger.info("扫描执行中文本库任务");
        List<TextLibrary> runnings = textLibraryRepository.list(Wrappers.lambdaQuery(TextLibrary.class).eq(TextLibrary::getExecState, TaskStatusEnum.IN_EXECUTION)
                .eq(TextLibrary::getIsLock, false)
                .eq(TextLibrary::getThemeSettings, R)
                .eq(TextLibrary::getComfyuiTask, IMAGE_2_TEXT)
                .last("LIMIT 10"));
        if (runnings != null && !runnings.isEmpty()) {
            runnings.forEach(running -> {
                running = textLibraryRepository.lock(running.getId());
                String promptId = null; Integer queueNum = 0;  boolean keepRunning = true;
                switch (running.getComfyuiTask()) {
                    case CUSTOM_SM -> {
                        promptId = running.getPromptId();  queueNum = running.getQueueNum();
                        if (StrUtil.isBlank(running.getTopic())) keepRunning = false;
                    }
                    case IMAGE_2_TEXT -> {
                        promptId = running.getThirdPromptId();  queueNum = running.getThirdQueueNum();
                        /*if (L.equals(running.getThemeSettings()))*/  { keepRunning = false;}
                    }
                    case TITLE_HASHTAGS_MAIN -> {
                        promptId = running.getNextPromptId();  queueNum = running.getNextQueueNum();
                        /*if (R.equals(running.getThemeSettings()))*/ { keepRunning = false; }
                    }
                    case CREATE_IMAGE -> {
                        if (StrUtil.isBlank(running.getSource()) || !"AIGC".equalsIgnoreCase(running.getSource())) {
                            logger.info("忽略非AIGC生图任务{}", running.getId());
                            running = textLibraryRepository.unlock(running.getId());
                            running.setExecState(SUCCESS.name());
                            textLibraryRepository.updateById(running);
                            break;
                        }
                        TemplateExecutionRecord template = templateExecutionRecordRepository.getOne(Wrappers.lambdaQuery(TemplateExecutionRecord.class)
                                .eq(TemplateExecutionRecord::getExecSource, "textLibrary")
                                .eq(TemplateExecutionRecord::getExecId, running.getId().concat(running.getPromptId()))
                                .last("LIMIT 1"));
                        if (template == null) {
                            logger.info("文本库AIGC任务触发：{}", running.getId());
                            List<TemplateLibrary> one = templateLibraryRepository.selectProductTemplate();
                            TextLibrary finalInQueueTask = running;
                            threadPool.submitListenable(() -> {
                                TemplateLibrary templateLibrary = one.get(0);
                                List<Map<String, Object>> assembles = templateLibrary.getAssembles();
                                for (Map<String, Object> assemble : assembles) {
                                    if ("image".equals(assemble.get("assemblyType")) || "video".equals(assemble.get("assemblyType"))) {
                                        assembles.remove(assemble);
                                        assemble.put("templatePrompt", finalInQueueTask.getTopic());
                                        assembles.add(assemble);
                                    }
                                }
                                templateLibrary.setAssembles(assembles);
                                TemplateLibraryExecuteDTO execute = new TemplateLibraryExecuteDTO();
                                execute.setTemplateId(String.valueOf(templateLibrary.getId()));
                                execute.setExecSource("textLibrary");
                                execute.setExecId(finalInQueueTask.getId().concat(finalInQueueTask.getPromptId()));
                                execute.setTemplateLibrary(templateLibrary);
                                try {
                                    templateService.executeTemplate(execute);
                                } catch (Exception e) {
                                    finalInQueueTask.setExecState(FAIL.name());
                                    finalInQueueTask.setErrorMsg(e.getMessage());
                                    finalInQueueTask.setIsLock(false);
                                    textLibraryRepository.updateById(finalInQueueTask);
                                }
                                logger.info("模板库AIGC图片生成任务触发成功：{}", finalInQueueTask.getId());
                            });
                            running = textLibraryRepository.unlock(running.getId());
                        } else if (TemplateStatusEnum.SUCCESS.equals(template.getExecutionStatus())) {
                            List<MaterialLibrary> materials = materialService.getService().list(
                                    Wrappers.lambdaQuery(MaterialLibrary.class).eq(MaterialLibrary::getRecordId, template.getId())
                            );
                            running.setGenerationTime(new Date());
                            if (materials.isEmpty()) {
                                running.setExecState(TaskStatusEnum.FAIL.name());
                                running.setErrorMsg("未找到素材库生成文件");
                            } else {
                                running.setExecState(SUCCESS.name());
                                running.setTaskRef(materials.get(0).getFileUrl());
                            }
                            running.setIsLock(false);// 解锁
                            textLibraryRepository.updateById(running);
                        } else if (TemplateStatusEnum.FAIL.equals(template.getExecutionStatus())) {
                            running.setExecState(TaskStatusEnum.FAIL.name());
                            running.setErrorMsg("素材库生成文件失败");
                            running = textLibraryRepository.unlock(running.getId());
                            textLibraryRepository.updateById(running);
                        } else {
                            // 执行中什么都不做
                            running = textLibraryRepository.unlock(running.getId());
                        }
                    }
                }
                if (!CREATE_IMAGE.equals(running.getComfyuiTask())) {
                    // 同步任务信息，底层发送 http history接口
                    EventParam.EventParamBuilder customSmEventBuilder = EventParam.builder().textId(running.getId()).keepRunning(keepRunning)
                            .topic(running.getTopic()).taskRef(running.getTaskRef()).taskRef(running.getTaskRef()).minIoAddress(minioAddress)
                            .mainTextRef(running.getMainTextRef()).comfyuiTask(running.getComfyuiTask()).titleRef(running.getTaskRef());
                    AbstractEvent event = AbstractEvent.getEvent(customSmEventBuilder.build());
                    comfyuiTaskProduct.sendComfyuiSyncMessage(ComfyuiSyncEvent.builder()
                            .event(event)
                            .clientId(running.getId())
                            .queueNum(queueNum)
                            .promptId(promptId).build());
                }
            });
        }
        logger.info("扫描执行中文本库任务结束");
    }

    /**
     * 执行comfyui任务
     * @param inQueueTask 任务信息
     */
    public void doComfyuiTask(TextLibrary inQueueTask) {
        if (!redisUtil.hasKey(COMFYUI_LOCK) && redisUtil.set(COMFYUI_LOCK, inQueueTask.getId(), 10)) {
            EventParam.EventParamBuilder builder = EventParam.builder().textId(inQueueTask.getId())
                    .topic(inQueueTask.getTopic())
                    .taskRef(inQueueTask.getTaskRef()).minIoAddress(minioAddress)
                    .mainTextRef(inQueueTask.getMainTextRef());
            String eventReq; String reqName;
            if (L.equals(inQueueTask.getThemeSettings())) {
                reqName = "197.inputs.text";
                eventReq = inQueueTask.getTopic();
                if (StrUtil.isBlank(inQueueTask.getTopic())) {
                    eventReq =  inQueueTask.getMainText();
                }
            } else {
                if (inQueueTask.getTaskRef().endsWith("mp4") || inQueueTask.getTaskRef().endsWith("MP4")) {
                    reqName = "61.inputs.value";
                } else {
                    reqName = "19.inputs.value";
                }
                String[] split = inQueueTask.getTaskRef().split("/");
                eventReq = minioAddress.concat("/social-media/" + split[split.length -1]);
            }
            AbstractEvent event = AbstractEvent.getEvent(builder.comfyuiTask(inQueueTask.getComfyuiTask()).titleRef(inQueueTask.getTaskRef())
                    .keepRunning(true)
                    .build());
            PromptBody promptBody = new PromptBody();
            promptBody.setClient_id(inQueueTask.getId());
            promptBody.setApi("template");
            try {
                cn.hutool.json.JSON readJSON = parse(event.comfyScript());
                // 生成封面文案和关键字
                readJSON.putByPath(reqName, eventReq);
                promptBody.setPrompt(readJSON.toBean(HashMap.class));
                comfyuiTaskProduct.sendComfyuiStartMessage(ComfyuiStartEvent.builder()
                        .promptBody(promptBody).event(event)
                        .clientId(promptBody.getClient_id())
                        .build());
            } catch (Exception e) {
                logger.error("发生异常，e :{}", e.getMessage());
                inQueueTask.setExecState(TaskStatusEnum.FAIL.name());
                inQueueTask.setErrorMsg(e.getMessage());
                inQueueTask.setIsLock(false);
                textLibraryRepository.updateById(inQueueTask);
            }

        } else {
            textLibraryRepository.unlock(inQueueTask.getId());
        }
    }
}

package cn.callfans.social.api.config.server.consumer;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.utils.bean.PropertyUtils;
import cn.callfans.framework.cache.RedisUtil;
import cn.callfans.social.api.config.api.comfyui.client.rlt.PromptRlt;
import cn.callfans.social.api.config.api.comfyui.client.runninghub.req.HubTaskParam;
import cn.callfans.social.api.config.api.comfyui.client.runninghub.req.HubUploadParam;
import cn.callfans.social.api.config.api.comfyui.client.runninghub.rlt.HubBaseResponse;
import cn.callfans.social.api.config.api.comfyui.dto.PromptBody;
import cn.callfans.social.api.config.api.comfyui.enums.RunningHubError;
import cn.callfans.social.api.config.api.entities.*;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.enums.TemplateStatusEnum;
import cn.callfans.social.api.config.api.repository.ISystemComponentRepository;
import cn.callfans.social.api.config.api.repository.TemplateExecutionRecordRepository;
import cn.callfans.social.api.config.api.repository.TemplateLibraryRepository;
import cn.callfans.social.api.config.api.repository.TextLibraryRepository;
import cn.callfans.social.api.config.server.comfyui.client.ComfyuiClient;
import cn.callfans.social.api.config.server.comfyui.client.RunningHubClient;
import cn.callfans.social.api.config.server.utils.ImageConverter;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.date.DateUtil;
import cn.hutool.json.JSON;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.toolkit.ChainWrappers;
import jakarta.annotation.Resource;
import lombok.SneakyThrows;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.*;

import static cn.callfans.social.api.config.api.comfyui.client.runninghub.rlt.HubBaseResponse.RunningHubTaskStatus.SUCCESS;
import static cn.callfans.social.api.config.api.enums.AigcFileType.IMAGE;
import static cn.callfans.social.api.config.api.utils.RedisKeyUtils.AI_TASK_KEY;
import static cn.hutool.json.JSONUtil.parse;

/**
 * @描述：监听ai任务消息
 * @創建人： Harman/Kardon
 * @創建時間：2025年08月28日 10:11
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Component
/*@RocketMQMessageListener( // 重点：添加 @RocketMQMessageListener 注解，声明消费的 topic
        topic ="${ai.task.start.topic:AI_TASK_START_TOPIC}",
        consumerGroup = "${ai.task.start.consumer-group:AI_TASK_START_GROUP}",
        messageModel = MessageModel.CLUSTERING // 设置为广播模式，保证每个实例都能收到消息
)*/
public class AigcTaskStartConsumer /*implements RocketMQListener<AigcExecDetail>*/ {

    private static final Logger LOGGER = LoggerFactory.getLogger(AigcTaskStartConsumer.class);
    @Value("${callfans.profile.flag:uat}")
    private String profileFlag;
    @Value("${guyuan.oss.endpoint:http://172.25.1.239:9000/}")
    private String minioAddress;
    @Value("${callfans.runningHub.accKey:}")
    private String runningHubAccKey;
    @Resource
    private TemplateLibraryRepository libraryRepository;
    @Resource
    private TemplateExecutionRecordRepository templateExecutionRecordRepository;
    @Resource
    private RunningHubClient runningHubClient;
    @Resource
    private ComfyuiClient comfyuiClient;
    @Resource
    private ISystemComponentRepository componentRepository;
    @Resource
    private RedisUtil redisUtil;
    @Resource
    private TextLibraryRepository textLibraryRepository;

    @EventListener
    @SneakyThrows
    public void onMessage(AigcExecDetail message) {
        if (TaskStatusEnum.SUCCESS.equals(message.getComponentResultFlag()) ||
                TaskStatusEnum.FAIL.equals(message.getComponentResultFlag()) || TaskStatusEnum.CANCEL.equals(message.getComponentResultFlag())) {
            LOGGER.error("该任务消息存在重复消费的可能");
            return;
        }
        if (templateExecutionRecordRepository.getService().exists(Wrappers.lambdaQuery(TemplateExecutionRecord.class)
                .eq(TemplateExecutionRecord::getId, message.getRecordId())
                .eq(TemplateExecutionRecord::getExecutionStatus, TemplateStatusEnum.BE_EXECUTED))) {
            // 更新到表，是否为待执行状态
            ChainWrappers.lambdaUpdateChain(TemplateExecutionRecord.class)
                    .eq(TemplateExecutionRecord::getId, message.getRecordId())
                    .set(TemplateExecutionRecord::getActualTime, LocalDateTime.now())
                    .set(TemplateExecutionRecord::getExecutionStatus, TemplateStatusEnum.IN_EXECUTION)
                    .update();
        } else {
            LOGGER.error("待执行-【{}】记录不存在", message.getRecordId());
        }

        TemplateExecutionRecord record = templateExecutionRecordRepository.getById(message.getRecordId());
        // 获取需要执行的组件信息
        SystemComponent startComponent = componentRepository.getById(message.getComponentId());

        String aigcServerRes = null;
        switch (message.getEngineType()) {
            case COMFYUI -> {
                aigcServerRes = goComfyuiServer(startComponent, UUID.randomUUID().toString(), message.getParams(),
                        message.getCacheKey().split(":")[3]);
            }
            case RUNNING_HUB -> {
                aigcServerRes = goRunningHubServer(startComponent, message.getParams(),
                        message.getCacheKey().split(":")[3]);
            }
            default -> {
                aigcServerRes = "未知的comfyui类型";
            }
        }
        if (aigcServerRes.contains("SUCCESS")) {
            // 同步任务状态及信息
            message.setExecTime(DateUtil.date());
            message.setComponentResultFlag(TaskStatusEnum.IN_EXECUTION);
            if (aigcServerRes.contains(HubBaseResponse.RunningHubTaskStatus.QUEUED.name())) {
                message.setComponentResultFlag(TaskStatusEnum.IN_QUEUE);
                message.setErrorMsg(TaskStatusEnum.IN_QUEUE.getContent());
            }
            message.setTaskId(aigcServerRes.split(":")[1]);
            // 延迟同步任务信息
            updateCacheKey(message.getCacheKey(), PropertyUtils.copy(message, SyncAigcExecDetail.class));
            try {
                libraryRepository.sendSyncMsg(message.getCacheKey(), message.getId());
            } catch (InterruptedException e) {
                LOGGER.error("发送同步请求失败：{}", e.getMessage());
            }
        } else {
            // 处理失败
            message.setExecTime(DateUtil.date());
            message.setComponentResultFlag(TaskStatusEnum.FAIL);
            message.setErrorMsg(aigcServerRes);
            if (CollUtil.isEmpty(record.getExecDetail())) {
                record.setExecDetail(List.of(message));
            } else {
                record.getExecDetail().add(message);
            }
            // 更新到表
            if (ChainWrappers.lambdaUpdateChain(TemplateExecutionRecord.class)
                    .set(TemplateExecutionRecord::getEndTime, LocalDateTime.now())
                    .set(TemplateExecutionRecord::getExecutionStatus, TemplateStatusEnum.FAIL)
                    .eq(TemplateExecutionRecord::getId, message.getRecordId())
                    .update()) {
                LOGGER.info("变更任务执行记录状态成功：【{}】开始变更缓存数据", message.getRecordId());
                updateCacheKey(message.getCacheKey(), message);
            }
            updateTextLibrary(record.getExecId(), TemplateStatusEnum.FAIL, message.getErrorMsg().toString(), record.getTemplateLibraryId());
        }
    }

    /**
     * 执行本地comfyui任务
     * @param component
     * @param clientId
     * @param params
     * @param bp 批次号
     * @return
     */
    private String goComfyuiServer(SystemComponent component, String clientId, List<Map<String, Object>> params, String bp) {
        PromptBody promptBody = new PromptBody();
        promptBody.setClient_id(clientId);
        promptBody.setApi("template");
        JSON readJSON = parse(component.getComponentJson());
        PromptRlt prompt;
        try {
            // 生成封面文案和关键字
            for (Map<String, Object> param : params) {
                JSONArray objects = JSONUtil.parseArray(param.get("fieldValue"));
                String reqName = param.get("workflowNodeId").toString().concat(".".concat(param.get("fieldName").toString()));
                List<String> paramValues = new ArrayList<>();
                for (Object object : objects) {
                    String value = object.toString();
                    if (!value.contains("component:TEXT#") && !value.contains("component:IMAGE#")) {
                       paramValues.add(value);
                    } /*else if(!value.contains("component:VIDEO#")) {
                    }*/ else {
                        // 需要获取对应组件下的值
                        this.getEndComponentId(value, bp, paramValues);
//                        String[] split = object.toString().split(":");
//                        String componentId = split[split.length - 1];
//                        String pertTaskKey = profileFlag.concat(":" + AI_TASK_KEY.concat(bp+":").concat(componentId));
//                        LOGGER.info("查找引用的组件信息key：【{}】", pertTaskKey);
//                        AigcExecDetail pertComponentDetail = PropertyUtils.toBean(redisUtil.get(pertTaskKey), AigcExecDetail.class);
//                        if (pertComponentDetail == null) {
//                            throw new BusinessException("缓存组件信息丢失");
//                        }
//                        // 获取参数名
//                        String paramName = split[1].split("#")[1];
//                        // 先判断上次执行入参是否再存
//                        List<Map<String, Object>> pertParams = pertComponentDetail.getParams();
//                        pertParams.forEach(pertParam -> {
//                            if (paramName.equals(pertParam.get("paramName").toString())) {
//                                paramValues.addAll((List)pertParam.get("fieldValue"));
//                            }
//                        });
//                        List<Map<String, String>> responseConfigs = pertComponentDetail.getResponseConfigs();
//                        responseConfigs.forEach(pertParam -> {
//                            if (paramName.equals(pertParam.get("paramName"))) {
//                                Map<String, List<String>> componentResult = pertComponentDetail.getComponentResult();
//                                if (CollUtil.isEmpty(componentResult)) throw new BusinessException("待执行组件结果为空");
//                                componentResult.keySet().forEach(key -> {
//                                    List<String> strings = componentResult.get(key);
//                                    if (CollUtil.isEmpty(strings)) throw new BusinessException("待执行组件结果为空");
//                                   if (paramName.equals(key) && IMAGE.name().equals(key)) {
//                                       for (String string : strings) {
//                                           String[] split1 = string.split("/");
//                                           paramValues.add(minioAddress.concat("social-media/" +split1[split1.length - 1]));
//                                       }
//                                   } else if (paramName.equals(key)) {
//                                       paramValues.addAll(strings);
//                                   }
//                                });
//
//                            }
//                        });
                    }
                }
                if (CollUtil.isNotEmpty(paramValues) && paramValues.size() == 1) {
                    readJSON.putByPath(reqName, paramValues.get(0));
                } else {
                    readJSON.putByPath(reqName, paramValues.toString());
                }
            }
            promptBody.setPrompt(readJSON.toBean(HashMap.class));
            prompt = comfyuiClient.prompt(promptBody);
        } catch (Exception e) {
            LOGGER.error(e.getMessage(), e);
            return e.getMessage();
        }
        if (CollUtil.isNotEmpty(prompt.getError())) {
            LOGGER.info("调用comfyui生成失败:{}", prompt.getError());
            return "调用comfyui生成失败";
        }
        LOGGER.info("调用 comfyui 任务成功：{}", prompt.getPrompt_id());
        return "SUCCESS:" +prompt.getPrompt_id();
    }

    /**
     * 执行runningHub任务
     * @param startComponent
     * @param params
     * @param bp 批次号
     * @return
     */
    private String goRunningHubServer(SystemComponent startComponent, List<Map<String, Object>> params, String bp) {
        List<HubTaskParam.NodeInfo> nodeInfoList = new ArrayList<>();
        params.forEach(param -> {
            String fileType = param.get("paramName").toString();
            if (IMAGE.name().equals(fileType.toUpperCase())) {
                List<String> objects = (List<String>)param.get("fieldValue");
                for (String object : objects) {
                    String[] split = object.split("/");
                    String innerFilepath = minioAddress.concat("social-media/" + split[split.length - 1]);
                    try {
                        HubBaseResponse baseResponse = uploadImageToRunninghub(innerFilepath, split[split.length - 1]);
                        if (baseResponse.getCode() != 0) {
                            throw new BusinessException(baseResponse.getMsg());
                        }
                        HubBaseResponse.GetUploadResponse uploadResponse = baseResponse.getUploadResponse();
                        String fileName = uploadResponse.getFileName();
                        nodeInfoList.add(HubTaskParam.NodeInfo.builder()
                                .nodeId(param.get("workflowNodeId").toString()).fieldName(param.get("fieldName").toString())
                                .fieldValue(fileName).build());
                    } catch (Exception e) {
                        LOGGER.error(e.getMessage(), e);
                        throw new BusinessException(e.getMessage());
                    }
                }
            } else {
                String fileValue = param.get("fieldValue").toString();
                List<String> results = new ArrayList<>();
                if (fileValue.contains("component#")) {
                    getEndComponentId(fileValue, bp, results);
                } else {
                    results.add(fileValue);
                }
                nodeInfoList.add(HubTaskParam.NodeInfo.builder()
                        .nodeId(param.get("workflowNodeId").toString()).fieldName(param.get("fieldName").toString())
                        .fieldValue(String.valueOf(results)).build());
            }
        });
        LOGGER.info("请求runninghub 入参信息component [{}]：[{}]", startComponent.getComponentName() , com.alibaba.fastjson.JSON.toJSONString(nodeInfoList));
        HubTaskParam build = HubTaskParam.builder().apiKey(runningHubAccKey)
                .workflowId(startComponent.getWorkflowId()).nodeInfoList(nodeInfoList).build();
        HubBaseResponse hubBaseResponse = new HubBaseResponse();
        try {
            hubBaseResponse = runningHubClient.create(build);
            if (hubBaseResponse.getCode() == 0) {
                // 成功
                HubBaseResponse.CreateTaskResponse data = hubBaseResponse.getCreateTaskResponse();
                LOGGER.info("请求runninghub 成功，响应信息component [{}]：[{}]", startComponent.getComponentName() , data.getTaskId());
                return data.getTaskStatus().concat(":") + data.getTaskId();
            }
            RunningHubError runningHubError = RunningHubError.getRunningHubError(hubBaseResponse.getCode());
            if (runningHubError != null) {
                // 若匹配到错误信息则返回对应错误中文信息
                hubBaseResponse.setMsg(runningHubError.getErrorMsg());
                LOGGER.info("请求runninghub 失败，响应信息component [{}]：[{}]", startComponent.getComponentName(), runningHubError.getErrorMsg());

            }
        } catch (Exception e) {
            hubBaseResponse.setMsg(e.getMessage());
        }
        // 失败
        return hubBaseResponse.getMsg();
    }

    /**
     * 将网络文件上传至runningHub
     * @param filepath
     * @param fileName
     * @throws IOException
     */
    private HubBaseResponse uploadImageToRunninghub(String filepath, String fileName) throws IOException {
        MultipartFile multipartFile = ImageConverter.convertToMultipartFile(filepath, fileName);
        File tempFile = File.createTempFile("file-", fileName);
        multipartFile.transferTo(tempFile);
        HubUploadParam image = HubUploadParam.builder().apiKey(runningHubAccKey)
                .file(tempFile)
                .fileType("image")
                .build();
        HubBaseResponse upload = runningHubClient.upload(image.getApiKey(), image.getFile(), image.getFileType());
        // 3. 删除临时文件
        Files.deleteIfExists(Paths.get(tempFile.getAbsolutePath()));
        return upload;
    }

    /**
     * 更新缓存信息
     * @param detail
     */
    private void updateCacheKey(String cacheKay, Object detail) {
        // 更新记录到同步缓存任务中
        redisUtil.del(cacheKay);
        redisUtil.set(cacheKay, parse(detail));
    }

    /**
     * 获取最后一位componentId
     * @param value 目前是三种值  文字/component:IMAGE#/component:TEXT#
     * @param bp 批次号
     * @param results 结果集
     */
    private void getEndComponentId(String value, String bp, List<String> results) {
        // 需要获取对应组件下的值
        String[] split = value.split(":");
        String componentId = split[split.length - 1];
        String pertTaskKey = profileFlag.concat(":" + AI_TASK_KEY.concat(bp+":").concat(componentId));
        AigcExecDetail pertComponentDetail = PropertyUtils.toBean(redisUtil.get(pertTaskKey), AigcExecDetail.class);
        if (pertComponentDetail == null) {
            throw new BusinessException("缓存组件信息丢失");
        }
        // 获取参数名
        String paramName = split[1].split("#")[1];
        // 先判断上次执行入参是否再存
        List<Map<String, Object>> pertParams = pertComponentDetail.getParams();
        pertParams.forEach(pertParam -> {
            if (paramName.equals(pertParam.get("paramName").toString())) {
                List<String> objects = (List<String>)pertParam.get("fieldValue");
                for (String s : objects) {
                    if (!s.contains(":TEXT#")) {
                        // 如果是文字可直接返回文字标识
                        results.add(value);
                    } else {
                        this.getEndComponentId(s, bp, results);
                    }
                }
            }
        });
        List<Map<String, String>> responseConfigs = pertComponentDetail.getResponseConfigs();
        responseConfigs.forEach(pertParam -> {
            if (paramName.equals(pertParam.get("paramName"))) {
                Map<String, List<String>> componentResult = pertComponentDetail.getComponentResult();
                if (CollUtil.isEmpty(componentResult)) throw new BusinessException("待执行组件结果为空");
                componentResult.keySet().forEach(key -> {
                    List<String> strings = componentResult.get(key);
                    if (CollUtil.isEmpty(strings)) throw new BusinessException("待执行组件结果为空");
                    if (paramName.equals(key) && IMAGE.name().equals(key)) {
                        for (String string : strings) {
                            String[] split1 = string.split("/");
                            results.add(minioAddress.concat("social-media/" +split1[split1.length - 1]));
                        }
                    } else if (paramName.equals(key)) {
                        results.addAll(strings);
                    }
                });

            }
        });
    }


    /**
     * 维护文本库状态
     * @param textId
     * @param status
     * @param errorMsg
     */
    private void updateTextLibrary(String textId, TemplateStatusEnum status, String errorMsg, String templateId) {
        TemplateLibrary template = libraryRepository.getById(templateId);
        // 维护文本库状态
        TextLibrary text = textLibraryRepository.getById(textId);
        if (Objects.nonNull(text)) {
            switch (status) {
                case SUCCESS ->{
                    text.setExecState(SUCCESS.name());
                    text.setSuiteName(Objects.nonNull(template)?template.getTemplateName():"默认分组");
                    text.setGenerationTime(new Date());
                    text.setId(textId);
                }
                case FAIL -> {
                    text.setExecState(TemplateStatusEnum.FAIL.getName());
                    text.setSuiteName(Objects.nonNull(template)?template.getTemplateName():"默认分组");
                    text.setErrorMsg(errorMsg);
                }
                default -> {
                    LOGGER.info("未知的文本库状态“{}”", text.getId());
                }
            }
            textLibraryRepository.updateById(text);
        }
    }
}

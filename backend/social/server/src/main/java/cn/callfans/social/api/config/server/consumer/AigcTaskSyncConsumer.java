package cn.callfans.social.api.config.server.consumer;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.utils.bean.PropertyUtils;
import cn.callfans.framework.cache.RedisUtil;
import cn.callfans.social.api.config.api.comfyui.client.runninghub.req.HubDefaultParam;
import cn.callfans.social.api.config.api.comfyui.client.runninghub.rlt.HubBaseResponse;
import cn.callfans.social.api.config.api.comfyui.dto.PromptHistory;
import cn.callfans.social.api.config.api.dto.material.folder.MaterialFolderAddDTO;
import cn.callfans.social.api.config.api.dto.material.folder.MaterialFolderFindDTO;
import cn.callfans.social.api.config.api.dto.material.folder.MaterialFolderSaveDTO;
import cn.callfans.social.api.config.api.dto.text.TextLibUpdDTO;
import cn.callfans.social.api.config.api.entities.*;
import cn.callfans.social.api.config.api.enums.AigcFileType;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.enums.TextThemeSettings;
import cn.callfans.social.api.config.api.repository.MaterialLibraryRepository;
import cn.callfans.social.api.config.api.repository.TemplateExecutionRecordRepository;
import cn.callfans.social.api.config.api.repository.TemplateLibraryRepository;
import cn.callfans.social.api.config.api.repository.TextLibraryRepository;
import cn.callfans.social.api.config.api.service.material.FolderService;
import cn.callfans.social.api.config.api.vo.material.folder.MaterialFolderVO;
import cn.callfans.social.api.config.server.comfyui.client.ComfyuiClient;
import cn.callfans.social.api.config.server.comfyui.client.RunningHubClient;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.gy.oss.OssUtil;
import com.gy.oss.config.OssConfig;
import jakarta.annotation.Resource;
import lombok.SneakyThrows;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.TimeUnit;

import static cn.callfans.social.api.config.api.enums.AigcExecSource.TEXT_LIBRARY;
import static cn.callfans.social.api.config.api.enums.AigcFileType.IMAGE;
import static cn.callfans.social.api.config.api.enums.TemplateStatusEnum.*;
import static cn.callfans.social.api.config.api.utils.RedisKeyUtils.AI_TASK_KEY;
import static cn.hutool.json.JSONUtil.parse;

/**
 * @描述：ai任务消息同步
 * @創建人： Harman/Kardon
 * @創建時間：2025年08月28日 10:11
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Component
//@RocketMQMessageListener( // 重点：添加 @RocketMQMessageListener 注解，声明消费的 topic
//        topic ="${ai.task.sync.topic:AI_TASK_SYNC_TOPIC}",
//        consumerGroup = "${ai.task.sync.consumer-group:AI_TASK_SYNC_GROUP}",
//        messageModel = MessageModel.CLUSTERING // 设置为广播模式，保证每个实例都能收到消息
//)
public class AigcTaskSyncConsumer/* implements RocketMQListener<AigcExecDetail>*/ {
    private static final Logger LOGGER = LoggerFactory.getLogger(AigcTaskSyncConsumer.class);
    private static final String BUCKET_NAME = "social/oss/view/";
    @Resource
    private RedisUtil redisUtil;
    @Resource
    private TemplateLibraryRepository libraryRepository;
    @Resource
    private TemplateExecutionRecordRepository templateExecutionRecordRepository;
    @Resource
    private RunningHubClient runningHubClient;
    @Resource
    private ComfyuiClient comfyuiClient;
    @Value("${callfans.runningHub.accKey:}")
    private String runningHunAccKey;
    @Value("${callfans.profile.flag:uat}")
    private String profileFlag;
    @Resource
    private OssUtil minioClient;
    @Resource
    private OssConfig ossConfig;
    @Resource
    private MaterialLibraryRepository materialLibraryRepository;
    @Resource
    private TextLibraryRepository textLibraryRepository;
    @Resource
    private FolderService folderService;

    @EventListener
    @SneakyThrows
    public void onMessage(SyncAigcExecDetail message) {
        LOGGER.info("开始执行同步任务");
        TemplateExecutionRecord record = templateExecutionRecordRepository.getById(message.getRecordId());
        if (Objects.isNull(record) ||CANCEL.equals(record.getExecutionStatus())) {
            LOGGER.info("用户已经取消任务执行");
            return;
        }
        SyncAigcExecDetail comfyuiTaskResult = null;
        switch (message.getEngineType()) {
            case RUNNING_HUB -> {
                comfyuiTaskResult = getRunningHubTaskResult(message);
            }
            case COMFYUI -> {
                comfyuiTaskResult = getComfyuiTaskResult(message);
            }
        }
        boolean isEnd = true;
        if (TaskStatusEnum.SUCCESS.equals(comfyuiTaskResult.getComponentResultFlag())) {
            this.updateCacheKey(message.getCacheKey(), message);
            if (CollUtil.isEmpty(record.getExecDetail())) {
                record.setExecDetail(new ArrayList<>());
            }
            record.getExecDetail().add(message);
            if (!message.getTarget().startsWith("end")) {
                String taskKey = profileFlag.concat(":" + AI_TASK_KEY + record.getBp().concat(":".concat(message.getTarget())));
                if (TaskStatusEnum.SUCCESS.equals(comfyuiTaskResult.getComponentResultFlag())) {
                    if (redisUtil.hasKey(taskKey)) {
                        this.doNextComponent(taskKey);
                        isEnd = false;
                    } else {
                        AigcExecDetail build = AigcExecDetail.builder()
                                .aigcExecSource(message.getAigcExecSource())
                                .tempId(message.getTempId())
                                .cacheKey(taskKey)
                                .componentId(message.getTarget())
                                .componentResultFlag(TaskStatusEnum.FAIL)
                                .errorMsg("组件信息配置错误，请检查").build();
                        record.getExecDetail().add(build);
                        record.setExecutionStatus(FAIL);
                        record.setEndTime(LocalDateTime.now());
                        this.updateCacheKey(message.getCacheKey(), build);
                    }
                }
            } else {
                // 执行到结尾，变更记录为成功
                record.setEndTime(LocalDateTime.now());
                record.setExecutionStatus(SUCCESS);
                if (TaskStatusEnum.FAIL.equals(message.getComponentResultFlag())) {
                    record.setExecutionStatus(FAIL);
                }
                record.setVersion(templateExecutionRecordRepository.getById(message.getRecordId()).getVersion());
            }
            templateExecutionRecordRepository.getService().updateById(record);
            this.updateTemplateLastEndTime(record.getTemplateLibraryId(), record.getEndTime());
            if (TEXT_LIBRARY.name().equals(record.getExecSource())) {
                this.updateTextLibrary(record.getExecId(), message.getComponentResultFlag(), record.getExecutionStatus().getContent(), record.getTemplateLibraryId(), isEnd);
            }
            return;
        } else if (TaskStatusEnum.IN_EXECUTION.equals(comfyuiTaskResult.getComponentResultFlag())){
            // 增加超时判断
            long between = ChronoUnit.MINUTES.between(record.getStartTime(), LocalDateTime.now());
            if (between < 10) {
                // 执行中等待
                updateCacheKey(message.getCacheKey(), message);
                libraryRepository.sendSyncMsg(message.getCacheKey(), message.getId());
                return;
            } else {
                // 若单个组件执行超时则任务失败
                comfyuiTaskResult.setComponentResultFlag(TaskStatusEnum.TIMEOUT);
                message.setComponentResultFlag(TaskStatusEnum.FAIL);
                message.setErrorMsg(comfyuiTaskResult.getComponentResultFlag().getContent());
            }
        } else if (TaskStatusEnum.IN_QUEUE.equals(comfyuiTaskResult.getComponentResultFlag())){
            // 队列中维护
            updateCacheKey(message.getCacheKey(), message);
            libraryRepository.sendSyncMsg(message.getCacheKey(), message.getId());
            return;
        }
        // 失败兜底
        record.setExecutionStatus(FAIL);
        record.setEndTime(LocalDateTime.now());
        if (CollUtil.isEmpty(record.getExecDetail())) record.setExecDetail(new ArrayList<>());
        record.getExecDetail().add(message);
        if (templateExecutionRecordRepository.getService().updateById(record)){
            // 维护失败的缓存信息
            updateCacheKey(message.getCacheKey(), message);
        }
        this.updateTemplateLastEndTime(record.getTemplateLibraryId(), record.getEndTime());
        if (TEXT_LIBRARY.name().equals(record.getExecSource())) {
            // 维护文本库状态
            this.updateTextLibrary(record.getExecId(), message.getComponentResultFlag(), record.getExecutionStatus().getContent(), record.getTemplateLibraryId(), isEnd);
        }
        // 删除后续任务缓存信息
        delTaskCache(message.getCacheKey(), record.getBp());
    }


    /**
     * 获取本地comfyui的执行结果
     * @param detail 缓存信息
     * @return 维护完成后的缓存信息
     */
    private SyncAigcExecDetail getComfyuiTaskResult(SyncAigcExecDetail detail) {
        List<Map<String, String>> responseConfigs = detail.getResponseConfigs();
        PromptHistory history;
        try {
            history = comfyuiClient.history(detail.getTaskId());
        } catch (Exception e) {
            LOGGER.error("调用aigc历史记录失败，稍后重试");
            detail.setComponentResultFlag(TaskStatusEnum.FAIL);
            detail.setErrorMsg(e.getMessage());
            throw new RuntimeException(e.getMessage());
        }
        if (Objects.isNull(history) || history.isEmpty()) {
            // 运行中
            detail.setComponentResultFlag(TaskStatusEnum.IN_EXECUTION);
            return detail;
        }
        AigcFileType fileType = AigcFileType.convert(detail.getFileType());
        JSONObject structure = JSONUtil.parseObj(history.get(detail.getTaskId()));
        JSONObject status =  structure.get("status", JSONObject.class);
        if (null != status) {
            if (!status.get("completed", Boolean.class) && "error".equals(status.get("status_str", String.class))) {
               detail.setComponentResultFlag(TaskStatusEnum.FAIL);
               detail.setErrorMsg("comfyui 执行任务异常....");
               return detail;
            }
            try {
                JSONObject outputs = JSONUtil.parseObj(structure.get("outputs"));
                switch (Objects.requireNonNull(fileType)) {
                    case IMAGE -> {
                        responseConfigs.forEach(config -> {
                            Map<String, List<String>> comfyuiReturn = new HashMap<>();
                            JSONObject imageInfo = outputs.get(config.get("workflowResponseNodeId"), JSONObject.class);
                            JSONArray workflowNodeParams = imageInfo.get(config.get("workflowNodeParams"), JSONArray.class);
                            String imageUrl = JSONUtil.parse(workflowNodeParams.get(0)).getByPath("image_url", String.class);
                            // 获取文件名并存储素材库
                            String imageSocialUrl = execConvertAndSave(imageUrl,
                                    "material_library".equals(config.get("associatedEvent")) ||
                                    TEXT_LIBRARY.equals(detail.getAigcExecSource()), detail.getTempId(),
                                    detail.getRecordId());
                            // 社媒本地地址路径
                            comfyuiReturn.put(fileType.name(), List.of(imageSocialUrl));
                            detail.setComponentResult(comfyuiReturn);
                            detail.setErrorMsg(TaskStatusEnum.SUCCESS.getContent());
                            if ("text_library".equals(config.get("associatedEvent"))) {
                                detail.setErrorMsg("响应结果关联事件配置错误");
                            }
                        });

                    }
                    case TEXT -> {
                        Map<String, String> textLib = new HashMap<>();
                        responseConfigs.forEach(config -> {
                            JSONObject workflowResponseNodeId = outputs.get(config.get("workflowResponseNodeId"), JSONObject.class);
                            LOGGER.info("comfyui返回结果信息：【{}】", JSONUtil.parse(workflowResponseNodeId));
                            JSONArray values = workflowResponseNodeId.get(config.get("workflowNodeParams"), JSONArray.class);
                            List<String> singleResp = new ArrayList<>();
                            for (Object object : values) {
                                String value = object.toString();
                                if (StrUtil.isNotBlank(value)) {
                                    singleResp.add(value);
                                }
                            }
                            textLib.put(config.get("paramName"), config.get("associatedEvent") +":" + singleResp);
                            if ("material_library".equals(config.get("associatedEvent"))) {
                                detail.setErrorMsg("响应结果关联事件配置错误");
                            }
                        });
                        // 保存值
                        Map<String, List<String>> detailsMap = new HashMap<>();
                        TextLibUpdDTO db = new TextLibUpdDTO();
                        // 根据文本库主键ID指定维护更新某条，若为空则新增
                        if (Objects.nonNull(detail.getTextId())) {
                            TextLibrary dbInfo = textLibraryRepository.getById(detail.getTextId());
                            db = PropertyUtils.copy(dbInfo, TextLibUpdDTO.class);
                        }
                        db.setTextId(detail.getTextId());
                        for (Field declaredField : db.getClass().getDeclaredFields()) {
                            String var = textLib.get(declaredField.getName());
                            if (StrUtil.isNotBlank(var) && (var.contains("text_library") || TEXT_LIBRARY.equals(detail.getAigcExecSource()))) {
                                String textLibrary = var.replace("text_library:[", "").replace("]", "")
                                        .replace("none:[", "");
                                if (StrUtil.isNotEmpty(textLibrary)) {
                                    addToDetailMap(detailsMap, declaredField.getName(), textLibrary);
                                }
                            }
                            for (Map<String, Object> param : detail.getParams()) {
                                if (declaredField.getName().equals(param.get("paramName"))) {
                                    JSONArray objects = JSONUtil.parseArray(param.get("fieldValue"));
                                    for (Object object : objects) {
                                        String value  = object.toString();
                                        String replace = value.replace("[", "").replace("]", "").replace("\"", "");
                                        if (!value.contains("component")) {
                                            if (!value.contains(":TEXT#")) {
                                                addToDetailMap(detailsMap, declaredField.getName(), replace);
                                            }
                                        } else if(value.contains("component:IMAGE#")) {
                                            addToDetailMap(detailsMap, IMAGE.name(), replace);
                                        }else {
                                            this.getEndComponentValue(value, detailsMap, detail, declaredField.getName());
                                        }
                                    }

                                }
                            }
                            if (CollUtil.isNotEmpty(detailsMap)) {
                                List<String> strings = detailsMap.get(declaredField.getName());
                                if (CollUtil.isNotEmpty(strings)) {
                                    declaredField.setAccessible(true);
                                    declaredField.set(db, strings.toString().replace("[", "").replace("]", "").replace("\"", ""));
                                }
                            }
                        }
                        if (Objects.isNull(detail.getErrorMsg())) detail.setErrorMsg(TaskStatusEnum.SUCCESS.getContent());
                        detail.setComponentResult(detailsMap);
                        if (!detailsMap.isEmpty()) {
                            if (StrUtil.isBlank(db.getTextId())) {
                                TemplateLibrary template = libraryRepository.getById(detail.getTempId());
                                db.setAigcId(template.getId().toString());
                                db.setComponentParam(template.getAssembles());
                                db.setSuiteName(Objects.nonNull(template)?template.getTemplateName():"默认分组");
                                db.setExecState(TaskStatusEnum.SUCCESS.name());
                            }
                            if (StrUtil.isNotBlank(db.getTextId())) {
                                db.setExecState(TaskStatusEnum.IN_EXECUTION.name());
                                if (detail.getTarget().startsWith("end")) {
                                    db.setExecState(TaskStatusEnum.SUCCESS.name());
                                }
                            }
                            db.setThemeSettings(TextThemeSettings.L);
                            db.setSource("AIGC");
                            db.setGenerationTime(LocalDateTime.now());
                            textLibraryRepository.addOrUpdateTextLibrary(db);
                        }
                    }
                    case AUDIO, VIDEO -> {
                        // 音频或视频
                    }
                }
                detail.setComponentResultFlag(TaskStatusEnum.SUCCESS);
            } catch (Exception e) {
                detail.setComponentResultFlag(TaskStatusEnum.FAIL);
                detail.setErrorMsg(e.getMessage());
                return detail;
            }
        }
        return detail;
    }

    /**
     * 获取最后一位componentId
     * @param value 目前是三种值  文字/component:IMAGE#/component:TEXT#
     * @param declaredName 字段名
     * @param detail 任务详情
     * @param detailsMap 字段对应信息详情
     */
    private void getEndComponentValue(String value, Map<String, List<String>> detailsMap, SyncAigcExecDetail detail, String declaredName) {
        // 需要获取对应组件下的值
        // 需要获取对应组件下的值
        String[] split =value.split(":");
        String componentId = split[split.length - 1];
        String pertTaskKey = profileFlag.concat(":" + AI_TASK_KEY.concat(detail.getCacheKey().split(":")[3] + ":").concat(componentId));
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
                for (String fieldValue : objects) {
                    if (!fieldValue.contains(":TEXT#")) {
                        // 如果是文字可直接返回文字标识
                        fieldValue = fieldValue.replace("[", "").replace("]", "").replace("\"", "");
                        addToDetailMap(detailsMap, declaredName, fieldValue);
                    } else {
                        this.getEndComponentValue(fieldValue, detailsMap, detail, declaredName);
                    }
                }
            }
        });
        List<Map<String, String>> otherResponseConfigs = pertComponentDetail.getResponseConfigs();
        otherResponseConfigs.forEach(pertParam -> {
            if (paramName.equals(pertParam.get("paramName"))) {
                Map<String, List<String>> componentResult = pertComponentDetail.getComponentResult();
                if (CollUtil.isNotEmpty(componentResult)) {
                    List<String> s1 = componentResult.get(paramName);
                    addToDetailMap(detailsMap, declaredName, s1);
                }
            }
        });
    }

    /**
     * 获取任务执行结果
     * @param detail
     * @return
     */
    private SyncAigcExecDetail getRunningHubTaskResult(SyncAigcExecDetail detail) throws Exception {
        HubDefaultParam param = HubDefaultParam.builder().apiKey(runningHunAccKey).taskId(detail.getTaskId()).build();
        List<Map<String, String>> responseConfigs = detail.getResponseConfigs();
        if (CollUtil.isEmpty(responseConfigs)) {
            detail.setComponentResultFlag(TaskStatusEnum.FAIL);
            detail.setErrorMsg("未配置响应结果");
            return detail;
        }
        HubBaseResponse status = runningHubClient.status(param);
        HubBaseResponse.RunningHubTaskStatus convert = HubBaseResponse.RunningHubTaskStatus.convert(status.getData().toString());
         if (convert.isSuccess()) {
             // runningHub 任务执行成功获取结果
             HubBaseResponse outputs = runningHubClient.outputs(param);
             if (outputs.getCode() == 0) {
                detail.setComponentResultFlag(TaskStatusEnum.SUCCESS);
                detail.setErrorMsg(SUCCESS.getValue());
                AigcFileType fileType = AigcFileType.convert(detail.getFileType());
                Map<String, List<String>> runningHubReturn = new HashMap<>();
                switch (Objects.requireNonNull(fileType)) {
                    case IMAGE,DOCUMENT,VIDEO,AUDIO -> {
                        String fileUrl = outputs.getTaskResponse().getFileUrl();
                        if (StrUtil.isNotBlank(fileUrl)) {
                            String[] split = outputs.getTaskResponse().getFileUrl().split("/");
                            String fileName = split[split.length - 1];
                            // 上传minio
                            this.uploadViaTempFile(fileUrl, fileName);
                            // 社媒本地地址路径
                            String socialFileUrl = BUCKET_NAME.concat(fileName);
                            addToDetailMap(runningHubReturn, fileType.name(), socialFileUrl);
                            // 素材库
                            if ("material_library".equals(responseConfigs.get(0).get("associatedEvent")) || TEXT_LIBRARY.equals(detail.getAigcExecSource())) {
                                runningHubSaveMaterialLibrary(fileName, socialFileUrl, outputs.getTaskResponse().getFileType(), detail.getTempId());
                            }
                        }
                        else {
                            // 处理结果信息为空
                            detail.setErrorMsg("runninghub生成结果信息为空，请检查工作流");
                        }
                    }
                    case TEXT -> {

                    }
                }
                detail.setComponentResult(runningHubReturn);
                return detail;
            } else if (convert.isFailed()) {
                 detail.setComponentResultFlag(TaskStatusEnum.FAIL);
                 return detail;
             }
        }
         if (convert.isRunning()) {
             detail.setComponentResultFlag(TaskStatusEnum.IN_EXECUTION);
             detail.setErrorMsg(IN_EXECUTION.getContent());
             return detail;
         }
        detail.setComponentResultFlag(TaskStatusEnum.IN_QUEUE);
        detail.setErrorMsg(TaskStatusEnum.IN_QUEUE.getContent());
        return detail;
    }

    /**
     * 执行下一个组件
     * @param cacheKey 下一个执行任务
     */
    private void doNextComponent(String cacheKey) {
        libraryRepository.sendStartMsg(cacheKey);
    }

    /**
     * 下载网络图片
     */
    private static InputStream downloadImage(String imageUrl) throws IOException {
        // HTTP 客户端配置
        OkHttpClient httpClient = new OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .build();
        Request request = new Request.Builder()
                .url(imageUrl)
                .header("User-Agent", "Mozilla/5.0")
                .build();
        Response response = httpClient.newCall(request).execute();
        if (!response.isSuccessful()) {
            throw new IOException("下载失败: " + response.code() + " - " + response.message());
        }
        // 验证内容类型
        String contentType = response.header("Content-Type");
        if (contentType == null || !contentType.startsWith("image/")) {
            throw new IOException("URL指向的不是图片资源: " + contentType);
        }
        return response.body().byteStream();
    }

    /**
     * 替代方案：先下载到本地再上传（大文件推荐）
     */
    public void uploadViaTempFile(String imageUrl, String objectName) throws Exception {
        // 1. 下载到临时文件
        String tempFilePath = downloadToTempFile(imageUrl);
        // 2. 初始化MinIO客户端上传文件
        minioClient.uploadFile(ossConfig.getBucketName(), objectName, tempFilePath);
        // 3. 删除临时文件
        Files.deleteIfExists(Paths.get(tempFilePath));
    }

    private static String downloadToTempFile(String imageUrl) throws IOException {
        InputStream in = downloadImage(imageUrl);
        Path tempFile = Files.createTempFile("minio-upload", ".tmp");
        Files.copy(in, tempFile, StandardCopyOption.REPLACE_EXISTING);
        return tempFile.toString();
    }

    /**
     * 存储到素材库
     * @param fileName
     * @param socialFileUrl
     * @param fileType
     */
    private void runningHubSaveMaterialLibrary(String fileName, String socialFileUrl, String fileType, Long templateId) {
        // 素材库
        MaterialLibrary materialLibrary = MaterialLibrary.builder()
                .fileName(fileName)
                .fileUrl(socialFileUrl)
                .fileDimension(fileType)
                .fileSize(String.format("%.2f MB", (double) 10 / (1024 * 1024)))
                .fileType(fileType)
                .build();
        materialLibraryRepository.save(materialLibrary);
        this.buildSuite(materialLibrary, templateId);
    }

    /**
     * 创建素材库分组
     * @param materialLibrary
     * @param templateId 模板库Id
     */
    private void buildSuite(MaterialLibrary materialLibrary, Long templateId) {
        TemplateLibrary template = libraryRepository.getById(templateId);
        // 检查文件夹是否存在
        List<MaterialFolderVO> materialFolder = folderService.findMaterialFolder(MaterialFolderFindDTO.builder()
                .folderName(Objects.nonNull(template) ? template.getTemplateName() : String.valueOf(templateId)).parentId(0L)
                .build());
        String folderId;
        if (CollUtil.isEmpty(materialFolder)) {
            MaterialFolderSaveDTO saveDto = new MaterialFolderSaveDTO();
            saveDto.setFolderName(Objects.nonNull(template) ? template.getTemplateName() : String.valueOf(templateId));
            saveDto.setParentId("0");
            folderId = folderService.saveMaterialFolder(saveDto).getId();
        } else {
            folderId = materialFolder.get(0).getId();
        }
        // 建立素材与文件夹关联关系
        folderService.saveFolderByMaterial(MaterialFolderAddDTO.builder()
                .folderIds(List.of(folderId))
                .materialIds(List.of(materialLibrary.getId().toString()))
                .build());
    }

    private String execConvertAndSave(String image, Boolean saveFlag, Long templateId, Long recordId) {
        // 图片生成成功后继续处理
        MaterialLibrary materialLibrary = new MaterialLibrary();

        // 提取文件名
        String cleanedUrl = image.trim().replaceAll("^\"|\"$", "");
        String[] split = cleanedUrl.split("/");
        String fileName = split[split.length - 1].split("\\?")[0];
        String[] split1 = fileName.split("\\.");
//                    materialLibrary.setFileDimension(assembly.getFileSize());
        // 获取文件大小
        String fileStatusInfo = minioClient.getFileStatusInfo(ossConfig.getBucketName(), fileName);
        if (fileStatusInfo.startsWith("ObjectStat")) {
            fileStatusInfo = fileStatusInfo.substring("ObjectStat".length());
        }
        int sizeIndex = fileStatusInfo.indexOf("size=");
        if (sizeIndex != -1) {
            int startIndex = sizeIndex + "size=".length();
            int endIndex = fileStatusInfo.indexOf(",", startIndex);
            if (endIndex == -1) {
                endIndex = fileStatusInfo.length() - 1;
            }
            String sizeStr = fileStatusInfo.substring(startIndex, endIndex);
            try {
                long size = Long.parseLong(sizeStr);
                double sizeInMB = size / (1024.0 * 1024.0);
                materialLibrary.setFileSize(String.format("%.2f MB", sizeInMB));
            } catch (NumberFormatException e) {
                LOGGER.error("文件大小解析失败: {}", e.getMessage());
            }
        }
        materialLibrary.setFileUrl(BUCKET_NAME.concat(fileName));
        materialLibrary.setFileName(fileName);
        materialLibrary.setFileType(split1.length > 1 ? split1[1] : "");
        materialLibrary.setRecordId(recordId);
        if (saveFlag) {
            // 保存至数据库
            materialLibraryRepository.save(materialLibrary);
            this.buildSuite(materialLibrary, templateId);
        }
        return materialLibrary.getFileUrl();
    }

    /**
     * 更新缓存信息
     * @param detail
     */
    private void updateCacheKey(String cacheKay, Object detail) {
        // 更新记录到同步缓存任务中
        if (redisUtil.hasKey(cacheKay)) {
            redisUtil.del(cacheKay);
        }
        redisUtil.set(cacheKay, parse(detail));
    }

    /**
     * 维护模板库最后执行时间字段
     * @param tempId
     * @param lastEndTime
     */
    private void updateTemplateLastEndTime(String tempId, LocalDateTime lastEndTime) {
        if (StrUtil.isNotBlank(tempId) && !"0".equals(tempId)) {
            libraryRepository.getService().updateById(TemplateLibrary.builder()
                    .id(Long.valueOf(tempId)).lastEndTime(lastEndTime)
                    .build());
        }
    }

    /**
     * 维护文本库状态
     * @param textId
     * @param status
     * @param errorMsg
     */
    private void updateTextLibrary(String textId, TaskStatusEnum status, String errorMsg, String templateId, Boolean isEnd) {
        TemplateLibrary template = libraryRepository.getById(templateId);
        // 维护文本库状态
        TextLibrary text = textLibraryRepository.getById(textId);
        if (Objects.nonNull(text)) {
            switch (status) {
                case SUCCESS ->{
                    if (isEnd) {
                        text.setExecState(SUCCESS.name());
                    }
                    text.setSuiteName(Objects.nonNull(template)?template.getTemplateName():"默认分组");
                    text.setGenerationTime(new Date());
                    text.setId(textId);
                }
                case FAIL -> {
                    text.setExecState(FAIL.getName());
                    text.setSuiteName(Objects.nonNull(template)?template.getTemplateName():"默认分组");
                    text.setErrorMsg(errorMsg);
                }
            }
            textLibraryRepository.updateById(text);
        }
    }

    /**
     * 循环删除缓存种待执行任务
     * @param taskKey
     * @param bp
     */
    private void delTaskCache(String taskKey, String bp) {
        if (redisUtil.hasKey(taskKey)) {
            AigcExecDetail copy = PropertyUtils.copy(redisUtil.get(taskKey), AigcExecDetail.class);
//            redisUtil.del(taskKey);
            while (!copy.getTarget().startsWith("end")) {
                String nextTaskKey = profileFlag.concat(":" + AI_TASK_KEY + bp.concat(":".concat(copy.getTarget())));
                delTaskCache(nextTaskKey, bp);
            }
        }
    }

    /**
     * 将结果补充到返回值后
     * @param detailMap
     * @param key
     * @param value
     */
    private void addToDetailMap(Map<String, List<String>> detailMap, String key, String value) {
        if (!detailMap.containsKey(key)) {
            detailMap.put(key, List.of(value));
        } else {
            List<String> strings = new ArrayList<>(detailMap.get(key));
            strings.add(value);
            detailMap.put(key, strings) ;
        }
    }
    /**
     * 将结果补充到返回值后
     * @param detailMap
     * @param key
     * @param values
     */
    private void addToDetailMap(Map<String, List<String>> detailMap, String key, List<String> values) {
        if (!detailMap.containsKey(key)) {
            detailMap.put(key, values);
        } else {
            List<String> strings = new ArrayList<>(detailMap.get(key));
            strings.addAll(values);
            detailMap.put(key, strings) ;
        }
    }
}

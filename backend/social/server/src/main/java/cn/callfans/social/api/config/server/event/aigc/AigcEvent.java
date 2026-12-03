package cn.callfans.social.api.config.server.event.aigc;

import cn.callfans.commons.utils.bean.PropertyUtils;
import cn.callfans.framework.cache.RedisUtil;
import cn.callfans.social.api.config.api.entities.AigcExecDetail;
import cn.callfans.social.api.config.api.entities.CancelAigcExecDetail;
import cn.callfans.social.api.config.api.entities.TemplateExecutionRecord;
import cn.callfans.social.api.config.api.entities.TextLibrary;
import cn.callfans.social.api.config.api.enums.AigcFileType;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.enums.TemplateStatusEnum;
import cn.callfans.social.api.config.api.repository.TemplateExecutionRecordRepository;
import cn.callfans.social.api.config.api.repository.TemplateLibraryRepository;
import cn.callfans.social.api.config.api.repository.TextLibraryRepository;
import cn.callfans.social.api.config.api.utils.RedisKeyUtils;
import cn.callfans.social.api.config.server.event.aigc.param.CancelTask;
import cn.callfans.social.api.config.server.event.aigc.param.StartTask;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.date.DateUtil;
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.http.HttpUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONUtil;
import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.toolkit.ChainWrappers;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.lang.reflect.Field;
import java.time.LocalDateTime;
import java.util.*;

import static cn.callfans.social.api.config.api.enums.AigcExecSource.TEXT_LIBRARY;
import static cn.callfans.social.api.config.api.enums.EngineType.getByValue;

/**
 * @描述：aigc相关任务触发
 * @創建人： Harman/Kardon
 * @創建時間：2025年08月26日 11:07
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Slf4j
@Component
public class AigcEvent {

    @Value("${callfans.profile.flag:uat}")
    private String profileFlag;
    @Value("${callfans.ai.task.start.flag:start-node}")
    private String startFlag;
    @Value("${gy.oss.endpoint:http://172.25.1.239:9000}")
    private String minioAddress;
    @Resource
    private TemplateLibraryRepository templateLibraryRepository;
    @Resource
    private TemplateExecutionRecordRepository templateExecutionRecordRepository;
    @Resource
    private RedisUtil redisUtil;
    @Resource
    private TextLibraryRepository textLibraryRepository;

    /**
     * 开始任务
     * @param startTask
     */
    @Async("listenEventThreadPool")
    @EventListener
    public void onMessage(StartTask startTask) {
        log.info("收到开始任务：{}", JSON.toJSONString(startTask));
        // 初始化执行记录
        TemplateExecutionRecord record = new TemplateExecutionRecord();
        record.setId(IdUtil.getSnowflakeNextId());
        record.setTemplateLibraryId(String.valueOf(startTask.getTempId()));
        record.setExecutionStatus(TemplateStatusEnum.BE_EXECUTED);
        record.setStartTime(LocalDateTime.now());
        record.setExecSource(startTask.getExecSource().name());
        record.setExecId(startTask.getExecId());
        record.setBp(UUID.randomUUID().toString().replaceAll("-", "").substring(0, 8));
        record.setAssembles(startTask.getAssembles());
        // 保存执行中记录
        templateExecutionRecordRepository.saveOrUpdate(record);
        // 开始执行任务
        List<Map<String, Object>> startComponents = record.getAssembles().stream().filter(assemble -> "dag-dynamic-config".equals(assemble.get("shape").toString())).toList();
        // 组件配置信息
        Map<String, Map<String, Object>> startComponentConfigMap = new HashMap<>();
        // 组件数据信息
        Map<String, JSONArray> startComponentMap = new HashMap<>();
        // 存放需要执行的component key值
        List<Map<String, Object>> reqComponentMaps = new ArrayList<>();
        // 获取入参信息
        startComponents.forEach(component -> {
            Map<String, Object> singleCmponentConfigMap = new HashMap<>();
            // 获取入参信息
            startComponentMap.put(component.get("id").toString(), JSONUtil.parseArray(JSONUtil.parse(component.get("data")).getByPath("workflowRequest")));
            // 获取执行的component key
            Map<String, Object> reqComponentMap = new HashMap<>();
            reqComponentMap.put("id", component.get("id").toString());
            reqComponentMaps.add(reqComponentMap);
            // 获取组件信息
            getComponentConfig(component, singleCmponentConfigMap);
            startComponentConfigMap.put(component.get("id").toString(), singleCmponentConfigMap);
        });
        record.setWorkflowRequest(reqComponentMaps);
        // 获取小组件信息
        List<Map<String,Object>> littleComponents = record.getAssembles().stream().filter(assemble -> StrUtil.equalsAny(String.valueOf(assemble.get("shape"))
                , "dag-image", "dag-textbox", "dag-video", "dag-audio", "dag-document")).toList();
        Map<String, Object> paramData = new HashMap<>();
        if (CollUtil.isNotEmpty(littleComponents)) {
            // 将小组件转型 List -> Map
            littleComponents.forEach(littleComponent-> paramData.put(littleComponent.get("id").toString(), littleComponent.get("data")));
            record.setWorkflowParam(List.of(paramData));
        }
        // 拆解组件拼装参数与数据关联 ex: 19.input.text -> 艳阳高照
        try {
            startComponentMap.forEach((key, value) -> {
                List<Map<String, Object>> workflowParamMap = new ArrayList<>();
                value.forEach(json -> {
                    cn.hutool.json.JSON connectComponent = JSONUtil.parse(json);
                    // 获取组件入参信息
                    workflowParamMap.add(getWorkflowParamName(connectComponent, paramData));
                });
                // redis key 批次号+
                String taskKey = profileFlag.concat(":" + RedisKeyUtils.AI_TASK_KEY + record.getBp().concat(":".concat(key)));
                // 入缓存
                Map<String, Object> configMap = startComponentConfigMap.get(key);
                AigcExecDetail build = AigcExecDetail.builder().componentResultFlag(TaskStatusEnum.BE_EXECUTED)
                        .createTime(DateUtil.date()).componentName(configMap.get("componentName").toString())
                        .componentId(configMap.get("componentId").toString())
                        .engineType(getByValue(String.valueOf(configMap.get("engineType")))).source(String.valueOf(configMap.get("source")))
                        .target(String.valueOf(configMap.get("target"))).fileType(String.valueOf(configMap.get("fileType")))
                        .componentType(String.valueOf(configMap.get("componentType"))).params(workflowParamMap).cacheKey(taskKey)
                        .responseConfigs(PropertyUtils.copy(configMap.get("responseConfigs"), List.class))
                        .tempId(startTask.getTempId()).textId(record.getExecId()).recordId(record.getId()).aigcExecSource(startTask.getExecSource())
                        .id(key).build();
                redisUtil.set(taskKey, JSON.toJSON(build));
                if (startFlag.equals(configMap.get("source"))) {
                    // 初始化头部第一次准备执行信息
                    templateLibraryRepository.sendStartMsg(taskKey);
                }
            });
        } catch (Exception e) {
            log.error("初始化任务信息异常，任务结束");
            record.setExecutionStatus(TemplateStatusEnum.FAIL);
            record.setFailureReason(e.getMessage());
            record.setEndTime(LocalDateTime.now());
            if (TEXT_LIBRARY.name().equals(record.getExecSource())) {
                ChainWrappers.lambdaUpdateChain(TextLibrary.class)
                        .set(TextLibrary::getExecState, TemplateStatusEnum.FAIL.name())
                        .set(TextLibrary::getErrorMsg, e.getMessage())
                        .eq(TextLibrary::getId, record.getExecId())
                        .update();
            }
        }
        // 更新到表
//        templateExecutionRecordRepository.updateById(record);
    }

    /**
     * 取消任务
     * @param cancelTask
     */
    @Async
    @EventListener
    public void onMessage(CancelTask cancelTask) {
        log.info("收到取消任务：{}", JSON.toJSONString(cancelTask));
        if (StrUtil.isNotBlank(cancelTask.getTextId())) {
            // 取消文本库信息
            textLibraryRepository.getService().update(Wrappers.lambdaUpdate(TextLibrary.class)
                    .eq(TextLibrary::getId, cancelTask.getTextId())
                    .set(TextLibrary::getExecState, TaskStatusEnum.CANCEL.getName()));
        }
        List<TemplateExecutionRecord> inExecList = templateExecutionRecordRepository.list(Wrappers.<TemplateExecutionRecord>lambdaQuery()
                .eq(Objects.nonNull(cancelTask.getTempId()), TemplateExecutionRecord::getTemplateLibraryId, cancelTask.getTempId())
                .eq(Objects.nonNull(cancelTask.getTextId()), TemplateExecutionRecord::getExecId, cancelTask.getTextId())
                        .and(i -> i.eq(TemplateExecutionRecord::getExecutionStatus, TemplateStatusEnum.IN_EXECUTION))
                .or().eq(TemplateExecutionRecord::getExecutionStatus, TemplateStatusEnum.BE_EXECUTED));
        if (CollUtil.isNotEmpty(inExecList)) {
            templateExecutionRecordRepository.getService().update(Wrappers.lambdaUpdate(TemplateExecutionRecord.class)
                            .eq(TemplateExecutionRecord::getTemplateLibraryId, cancelTask.getTempId())
                    .and(i -> i.eq(TemplateExecutionRecord::getExecutionStatus, TemplateStatusEnum.IN_EXECUTION))
                    .or().eq(TemplateExecutionRecord::getExecutionStatus, TemplateStatusEnum.BE_EXECUTED)
                    .set(TemplateExecutionRecord::getExecutionStatus, TemplateStatusEnum.CANCEL));
            inExecList.forEach(one -> {
                List<Map<String, Object>> workflowRequest = one.getWorkflowRequest();
                if (CollUtil.isNotEmpty(workflowRequest)) {
                    workflowRequest.forEach(i -> i.keySet().forEach((key) -> {
                        String taskKey = profileFlag.concat(":" + RedisKeyUtils.AI_TASK_KEY + one.getBp().concat(":".concat(String.valueOf(i.get(key)))));
                        if (redisUtil.hasKey(taskKey)) {
                            CancelAigcExecDetail detail = PropertyUtils.toBean(redisUtil.get(taskKey), CancelAigcExecDetail.class);
                            detail.setComponentResultFlag(TaskStatusEnum.CANCEL);
                            detail.setErrorMsg("用户手动取消任务");
                            redisUtil.del(taskKey);
                            redisUtil.set(taskKey, JSON.toJSON(detail));
                            // 取消AIGC任务
                            templateLibraryRepository.cancelTask(detail.getCacheKey());
                        }
                    }));
                }
            });
        }
    }

    /**
     * 获取组件参数名
     * @param connectComponent 组件数据
     * @return
     */
    private Map<String, Object> getWorkflowParamName(cn.hutool.json.JSON connectComponent, Map<String, Object> paramData) {
        Map<String, Object> result = new HashMap<>();
        String workflowNodeId = connectComponent.getByPath("workflowNodeId", String.class);
        String workflowNodeParams = connectComponent.getByPath("workflowNodeParams", String.class);
        if (StrUtil.isNotBlank(workflowNodeParams) && StrUtil.isNotBlank(workflowNodeId)) {
            result.put("workflowNodeId", workflowNodeId);
            result.put("paramName", connectComponent.getByPath("paramName", String.class));
            result.put("fieldName", workflowNodeParams);
            // 获取参数值
            result.put("fieldValue", getWorkflowParamValue(connectComponent, paramData));
        }
        return result;
    }

    /**
     * 获取组件请求数据
     * @param connectComponent 组件数据
     * @param paramData 小组件数据
     * @return
     */
    private List<String> getWorkflowParamValue(cn.hutool.json.JSON connectComponent, Map<String, Object> paramData) {
        List<String> returns = new ArrayList<>();
        String type = connectComponent.getByPath("type", String.class);
        switch (type) {
            // 其他默认值 下拉框、单选框、复选框
            case "dropdown", "radio", "checkbox" -> {
                returns.add(connectComponent.getByPath("value", String.class));
            }
            // 文本框
            case "text" -> {
                // 前端将文本类型、小组件类型、文本库类型的入参信息全部丢在了value中，需要判断取值
                JSONArray textValues = new JSONArray();
                try {
                    textValues = connectComponent.getByPath("value", JSONArray.class);
                } catch (Exception e) {
                    log.info("忽略空值");
                }
                getParamValue(returns, textValues);
            }
            // 小组件
            case "widget" -> {
                JSONArray widgetValues = connectComponent.getByPath("widgetValue", JSONArray.class);
                if (Objects.isNull(widgetValues) || widgetValues.isEmpty()) return returns;
                // 根据组件标记的小组件id取得小组件数值
                widgetValues.forEach(widgetValue -> {
                    cn.hutool.json.JSON parse = JSONUtil.parse(paramData.get(widgetValue.toString()));
                    if (Objects.nonNull(parse)) {
                        AigcFileType aigcFile = AigcFileType.convert(parse.getByPath("type", String.class));
                        switch (Objects.requireNonNull(aigcFile)) {
                            case IMAGE, AUDIO -> {
                                returns.add(parse.getByPath("url", String.class));
                            }
                            case VIDEO -> {
                                String url = parse.getByPath("url", String.class);
                                String[] split = url.split("/");
                                returns.add(minioAddress.concat("/social-media/" + split[split.length - 1]));
                            }
                            case TEXT -> {
                                JSONArray textValues = JSONUtil.parseArray(parse.getByPath("value"));
                                getParamValue(returns, textValues);
                            }
                            case DOCUMENT -> {
                                String url = parse.getByPath("url", String.class);
                                if (url.endsWith(".txt")) {
                                    returns.add(HttpUtil.get(url));
                                } else {
                                    returns.add(url);
                                }
                            }
                        }
                    }
                });
            }
        }
        return returns;
    }

    /**
     * 获取小组件中文本值
     * @param returns
     * @param textValues
     */
    private void getParamValue(List<String> returns, JSONArray textValues) {
        textValues.forEach(value -> {
            cn.hutool.json.JSON textValue = JSONUtil.parse(value);
            String textType = textValue.getByPath("textType", String.class);
            switch (textType) {
                case "text" -> {
                    returns.add(textValue.getByPath("value", String.class));
                }
                case "component" -> {
                    // 若为其他组件的参数值则需要处理数据格式(组件类型:TEXT#参数英文名:组件ID
                    // 例如：component:TEXT#mainText:f1839f25-21ee-4f2f-a18d-8c31cc6c30ae),方便后续组件对应取值
                    returns.add(textType.concat(":"+ textValue.getByPath("value", String.class))
                            .concat(":" + textValue.getByPath("componentId", String.class)));
                }
                case "textLibrary" -> {
                    // 文本库类型取fieldValue
                    String columnValue = textValue.getByPath("value", String.class);
                    if (columnValue.contains(".")) {
                        // 取固定值
                        returns.add(textValue.getByPath("fieldValue", String.class));
                    } else {
                        // 取随机值
                        QueryWrapper<TextLibrary> qw = new QueryWrapper<TextLibrary>().select(convertToSnakeCase(columnValue));
                        qw.isNotNull(convertToSnakeCase(columnValue));
                        qw.last("order by RAND() limit 1");
                        TextLibrary library = textLibraryRepository.getMapper().selectOne(qw);
                        try {
                            if (library != null) {
                                Field[] fields = library.getClass().getDeclaredFields();
                                for (Field field : fields) {
                                    if (columnValue.equals(field.getName())) {
                                        field.setAccessible(true);
                                        Object objectValue = field.get(library);
                                        if (Objects.nonNull(objectValue) && StrUtil.isNotBlank(objectValue.toString())) {
                                            returns.add(objectValue.toString());
                                            break;
                                        }
                                    }
                                }
                            }
                        } catch (IllegalAccessException e) {
                            log.error(e.getMessage());
                        }
                    }
                }
            }
        });
    }

    /**
     * 获取组件配置信息
     * @param component
     * @param configMap
     */
    private void getComponentConfig(Map<String, Object> component, Map<String, Object> configMap) {
        configMap.put("componentName", component.get("componentName").toString());

        cn.hutool.json.JSON parse = JSONUtil.parse(component.get("data"));
        configMap.put("source", parse.getByPath("source", String.class));
        configMap.put("target", parse.getByPath("target", String.class));

        cn.hutool.json.JSON componentConfigJson = JSONUtil.parse(parse.getByPath("config"));
        configMap.put("componentId", componentConfigJson.getByPath("id", String.class));
        configMap.put("componentType", componentConfigJson.getByPath("componentType", String.class));
        configMap.put("engineType", componentConfigJson.getByPath("engineType", String.class));
        configMap.put("fileType", componentConfigJson.getByPath("componentType", String.class));
        JSONArray workflowResponse = componentConfigJson.getByPath("workflowResponse", JSONArray.class);
        List<Map<String, String>> responseConfigMap = new ArrayList<>();
        if (workflowResponse != null) {
            workflowResponse.forEach(config -> {
                cn.hutool.json.JSON bean = JSONUtil.parse(config);
                Map<String, String> responseMap = new HashMap<>();
                responseMap.put("workflowResponseNodeId", bean.getByPath("workflowNodeId", String.class));
                responseMap.put("workflowNodeParams", bean.getByPath("workflowNodeParams", String.class));
                responseMap.put("associatedEvent", bean.getByPath("associatedEvent", String.class));
                responseMap.put("paramName", bean.getByPath("paramName", String.class));
                responseConfigMap.add(responseMap);
            });
        }
        configMap.put("responseConfigs", responseConfigMap);
    }


    /**
     * 驼峰转下划线
     * @param input
     * @return
     */
    private String convertToSnakeCase(String input) {
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            // 如果当前字符是大写并且不是首字符，则在它前面添加一个下划线
            if (Character.isUpperCase(c) && i > 0) {
                result.append("_");
            }
            // 将大写字符转换为小写，并添加到结果字符串中
            result.append(Character.toLowerCase(c));
        }
        return result.toString();
    }
}

package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.framework.cache.RedisUtil;
import cn.callfans.commons.utils.bean.PropertyUtils;
import cn.callfans.social.api.config.server.event.aigc.product.AIGCProducer;
import cn.callfans.social.api.config.server.comfyui.client.ComfyuiClient;
import cn.callfans.social.api.config.api.enums.AigcExecSource;
import cn.callfans.social.api.config.api.enums.TemplateStatusEnum;
import cn.callfans.social.api.config.api.enums.TextLibState;
import cn.callfans.social.api.config.api.dto.text.TextLibBatchDTO;
import cn.callfans.social.api.config.api.dto.text.TextLibPageDTO;
import cn.callfans.social.api.config.api.dto.text.TextLibUpdDTO;
import cn.callfans.social.api.config.server.event.aigc.param.StartTask;
import cn.callfans.social.api.config.api.annotation.ColumnStateValid;
import cn.callfans.social.api.config.api.repository.TemplateExecutionRecordRepository;
import cn.callfans.social.api.config.api.repository.TemplateLibraryRepository;
import cn.callfans.social.api.config.api.repository.TextLibraryRepository;
import cn.callfans.social.api.config.api.vo.text.TextLibDetailVo;
import cn.callfans.social.api.config.api.vo.text.TextPageVo;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.entities.TemplateExecutionRecord;
import cn.callfans.social.api.config.api.entities.TemplateLibrary;
import cn.callfans.social.api.config.api.entities.TextLibrary;
import cn.callfans.social.api.config.api.service.ISystemComponentService;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.alibaba.fastjson2.JSON;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.service.IService;
import jakarta.annotation.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

import java.lang.reflect.Field;
import java.time.LocalDateTime;
import java.util.*;

import static cn.callfans.social.api.config.server.comfyui.websocket.event.AbstractEvent.COMFYUI_LOCK;
import static cn.callfans.social.api.config.api.enums.ComfyuiTask.CUSTOM_SM;
import static cn.callfans.social.api.config.api.enums.ComfyuiTask.IMAGE_2_TEXT;
import static cn.callfans.social.api.config.api.enums.TaskStatusEnum.*;
import static cn.callfans.social.api.config.api.enums.TextLibState.DISABLED;
import static cn.callfans.social.api.config.api.enums.TextLibState.ENABLE;
import static cn.callfans.social.api.config.api.enums.TextThemeSettings.L;
import static cn.callfans.social.api.config.api.enums.TextThemeSettings.R;
import static cn.callfans.social.api.config.api.utils.RedisKeyUtils.SYNC_TEXT_LIB_TEMPLATE;

/**
 * @描述：仓储服务实现
 * @創建人： Harman/Kardon
 * @創建時間：2025年05月08日 9:43
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Service
@DS(DB.CS)

public class TextLibraryRepositoryImpl extends BaseRepositoryImpl<TextLibrary> implements TextLibraryRepository {

    private static final Logger logger = LoggerFactory.getLogger(TextLibraryRepositoryImpl.class);
    @Resource
    private ComfyuiClient comfyuiClient;
    @Resource
    private RedisUtil redisUtil;
    @Resource
    private TemplateExecutionRecordRepository recordRepository;
    @Resource
    private TemplateLibraryRepository templateLibraryRepository;
    @Resource
    private ISystemComponentService systemComponentService;
    @Resource
    private AIGCProducer aigcProducer;

    @Resource
    private MessageSource messageSource;

    @Override
    public Boolean cancelTextLibraryByIds(List<String> ids) {
        logger.info("开始批量取消comfyui任务");
        List<TextLibrary> textLibraries = this.getService().listByIds(ids);
        List<TextLibrary> cancelTasks = new ArrayList<>();
        boolean aigcLock = redisUtil.hasKey(COMFYUI_LOCK);
        for (TextLibrary textLibrary : textLibraries) {
            if (R.equals(textLibrary.getThemeSettings())) {
                if (aigcLock && redisUtil.get(COMFYUI_LOCK).equals(textLibrary.getId())) {
                    redisUtil.del(COMFYUI_LOCK);
                }
                if (redisUtil.hasKey(SYNC_TEXT_LIB_TEMPLATE.concat(textLibrary.getId()))) {
                    TemplateExecutionRecord byId = recordRepository.getService().getById(redisUtil.get(SYNC_TEXT_LIB_TEMPLATE.concat(textLibrary.getId())).toString());
                    if (Objects.nonNull(byId)) {
                        recordRepository.getService().update(Wrappers.lambdaUpdate(TemplateExecutionRecord.class)
                                .set(TemplateExecutionRecord::getExecutionStatus, TemplateStatusEnum.CANCEL)
                                .set(TemplateExecutionRecord::getEndTime, LocalDateTime.now())
                                .eq(TemplateExecutionRecord::getId, byId.getId()));
                    }
                    TemplateLibrary templateLibrary = templateLibraryRepository.getById(byId.getTemplateLibraryId());
                    if (Objects.nonNull(templateLibrary)) {
                        templateLibraryRepository.getService().update(Wrappers.lambdaUpdate(TemplateLibrary.class)
                                .set(TemplateLibrary::getExecutionTimes, templateLibrary.getExecutionTimes() +1)
                                .set(TemplateLibrary::getLastEndTime, LocalDateTime.now())
                                .eq(TemplateLibrary::getId, templateLibrary.getId()));
                    }
                    redisUtil.del(SYNC_TEXT_LIB_TEMPLATE.concat(textLibrary.getId()));
                }
                textLibrary.setIsLock(false);
                if (IN_QUEUE.name().equals(textLibrary.getExecState())) {
                    textLibrary.setExecState(CANCEL.getName());
                }
                if (IN_EXECUTION.name().equals(textLibrary.getExecState())) {
                    try {
                        comfyuiClient.interrupt();
                    } catch (Exception e){
                        logger.error("comfyui 服务异常：{}", e.getMessage());
                    }
                    textLibrary.setExecState(CANCEL.getName());
                }
                cancelTasks.add(textLibrary);
            } else {
                aigcProducer.sendCancelMessage(textLibrary.getId(), AigcExecSource.TEXT_LIBRARY);
//                templateLibraryRepository.cancelTask(one.getTemplateLibraryId());
            }
        }
        logger.info("取消任务成功");
        return this.updateBatch(cancelTasks);
    }

    @Override
    public Boolean startTextLibraryByIds(List<String> ids) {
        List<TextLibrary> startTextLibraries = this.getMapper().selectList(Wrappers.lambdaQuery(TextLibrary.class)
                .in(TextLibrary::getId, ids).notIn(TextLibrary::getExecState, IN_EXECUTION, IN_QUEUE));
        boolean canNotRunning = startTextLibraries.removeIf(textLibrary -> (textLibrary.getState().equals(DISABLED)
                || textLibrary.getExecState().equals(IN_EXECUTION.name()) || textLibrary.getExecState().equals(IN_QUEUE.name())));
        startTextLibraries.forEach(lib -> {
            if (L.equals(lib.getThemeSettings())) {
                if (null == lib.getComponentParam() || lib.getComponentParam().isEmpty()) {
                    String message = messageSource.getMessage("text.library.no.binding.aigc.task",
                            null, "未绑定AIGC任务，请绑定后重试", LocaleContextHolder.getLocale());
                    throw new BusinessException(message);
                }
                lib.setComfyuiTask(CUSTOM_SM);
                lib.setExecState(IN_EXECUTION.name());
                List<Map<String, Object>> componentParam = new ArrayList<>();
                if (Objects.nonNull(lib.getComponentParam())) {
                    componentParam = lib.getComponentParam();
                }
                StartTask build = StartTask.builder().execId(lib.getId())
                        .execSource(AigcExecSource.TEXT_LIBRARY).assembles(componentParam).build();
                build.setTempId(lib.getAigcId());
                aigcProducer.sendStartMessage(build);
            } else if (R.equals(lib.getThemeSettings())) {
                // 若向左👈则需要执行识图或视频旁白工作流
                lib.setComfyuiTask(IMAGE_2_TEXT);
                lib.setExecState(IN_QUEUE.name());
            }
        });
        this.getService().saveOrUpdateBatch(startTextLibraries);
        return canNotRunning;
    }

    @Override
    public Boolean modifyTextLibraryState(TextLibState textLibState, List<String> textIds) {
        logger.info("开始维护文本库状态");
        if (DISABLED.equals(textLibState) && this.getService().exists(Wrappers.lambdaQuery(TextLibrary.class).in(TextLibrary::getId, textIds).and(
                i -> i.eq(TextLibrary::getExecState, IN_EXECUTION.name()).or().eq(TextLibrary::getExecState, IN_QUEUE.name())))) {
            String message = messageSource.getMessage("text.library.executing.queue.retry",
                    null, "文本库中存在执行中或队列中状态，请等待任务结束后重试", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        List<TextLibrary> textLibraries = this.getService().listByIds(textIds);
        textLibraries.removeIf(textLibrary -> textLibrary.getState() == textLibState);
        textLibraries.forEach(textLibrary -> textLibrary.setState(textLibState));
        logger.info("维护文本库状态成功");
        // 使用 SQL 批量更新绕过乐观锁检查
        return this.getService().update(Wrappers.<TextLibrary>lambdaUpdate()
                .set(TextLibrary::getState, textLibState)
                .in(TextLibrary::getId, textIds));
    }

    @Override
    public String addOrUpdateTextLibrary(TextLibUpdDTO textLibrary) {
        logger.info("开始新增或编辑文本库信息：{}", JSON.toJSON(textLibrary));
        String textId;
        if (StrUtil.isBlank(textLibrary.getTextId())) {
            // 新增
            TextLibrary entity = textLibrary.toEntity();
            entity.setId(UUID.randomUUID().toString().replace("-", "").substring(0, 8));
            entity.setColumnState(handleColumnState(textLibrary));
            this.getMapper().insert(entity);
            textId = entity.getId();
        } else {
            // 编辑
            TextLibrary library = this.getMapper().selectById(textLibrary.getTextId());
            if (library == null) throw new BusinessException("文本库信息不存在");
            TextLibrary dbText = PropertyUtils.copy(textLibrary.toEntity(), TextLibrary.class);
            if (CollUtil.isEmpty(dbText.getComponentParam()) || dbText.getComponentParam().isEmpty()) {
                dbText.setSource(null);
            }
            dbText.setId(library.getId());
            this.getMapper().updateById(dbText);
            textId = library.getId();
        }
        logger.info("更新文本库信息成功");
        return textId;
    }

    @Override
    public Boolean deleteTextLibraryByIds(List<String> ids) {
        logger.info("开始删除文本库信息");
        if (this.getService().exists(Wrappers.lambdaQuery(TextLibrary.class).in(TextLibrary::getId, ids).and(
                i -> i.eq(TextLibrary::getExecState, IN_EXECUTION.name()).or().eq(TextLibrary::getExecState, IN_QUEUE.name())))) {
            String message = messageSource.getMessage("text.library.executing.queue.retry",
                    null, "文本库中存在执行中或队列中状态，请等待任务结束后重试", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        logger.info("批量删除文本库成功");
        return this.getService().removeByIds(ids);
    }

    @Override
    public IPage<TextPageVo> pageTextLibrary(TextLibPageDTO dto) {
        LocalDateTime startTime = null;
        LocalDateTime endTime = null;
        if (dto.getGenerationTimeRange() != null) {
            startTime = dto.getGenerationTimeRange().get(0);
            endTime = dto.getGenerationTimeRange().get(1);
        }

        LambdaQueryWrapper<TextLibrary> wrapper = Wrappers.lambdaQuery(TextLibrary.class)
                .like(StrUtil.isNotBlank(dto.getKeyWord()), TextLibrary::getKeyWords, dto.getKeyWord())
                .like(StrUtil.isNotBlank(dto.getTitle()), TextLibrary::getTitle, dto.getTitle())
                .like(StrUtil.isNotBlank(dto.getTag()), TextLibrary::getHashTags, dto.getTag())
                .like(StrUtil.isNotBlank(dto.getSuiteName()), TextLibrary::getSuiteName, dto.getSuiteName())
                .eq(!Objects.isNull(dto.getExecState()), TextLibrary::getExecState, dto.getExecState())
                .eq(!Objects.isNull(dto.getState()), TextLibrary::getState, dto.getState())
                .ge(null != startTime, TextLibrary::getGenerationTime, startTime)
                .le(null != endTime, TextLibrary::getGenerationTime, endTime)
                .notIn(Boolean.TRUE.equals(dto.getIsEnd()), TextLibrary::getExecState, IN_EXECUTION, IN_QUEUE, BE_EXECUTED);

        // 添加mixField混合查询条件
        if (StrUtil.isNotBlank(dto.getMixField())) {
            String mixValue = dto.getMixField().trim();
            wrapper.and(w -> w.like(TextLibrary::getTitle, mixValue)
                    .or().like(TextLibrary::getTopic, mixValue)
                    .or().like(TextLibrary::getHashTags, mixValue)
                    .or().like(TextLibrary::getMainText, mixValue)
                    .or().like(TextLibrary::getMainText, mixValue)
                    .or().like(TextLibrary::getKeyWords, mixValue)
                    .or().like(TextLibrary::getCoverText, mixValue));
        }
        // 分页时排除大字段信息，仅仅在详情时展示
        wrapper.select(TextLibrary.class, info -> !info.getColumn().equals("component_param"));

        wrapper.last(dto.orders().isEmpty(),
                "order by CASE when generation_time is null THEN 1 else 2 END, generation_time DESC, id desc");

        IPage<TextPageVo> textPageVoIPage = this.pageList(dto, wrapper, records -> JSONUtil.toBean(JSONUtil.parseObj(records), TextPageVo.class));
        textPageVoIPage.getRecords().forEach(record -> {
            if (IN_EXECUTION.name().equals(record.getExecState())) record.setGenerationTime(null);
            if (StrUtil.isNotBlank(record.getAigcId())) {
                TemplateLibrary template = templateLibraryRepository.getById(record.getAigcId());
                if (Objects.nonNull(template)) {
                    record.setAigcName(template.getTemplateName());
                }
            }
        });
        return textPageVoIPage;
    }

    @Override
    public TextLibDetailVo detailTextLibraryById(String id) {
        TextLibrary detail = this.getById(id);
        TextLibDetailVo copy = PropertyUtils.copy(detail, TextLibDetailVo.class);

        if (StrUtil.isNotBlank(copy.getAigcId())) {
            TemplateLibrary template = templateLibraryRepository.getById(copy.getAigcId());
            if (Objects.nonNull(template)) {
                String localizedTemplateName = getLocalizedTemplateName(template.getTemplateName());
                copy.setAigcName(localizedTemplateName);
            }
        }

        List<Map<String, Object>> maps = processAssemblesForI18n(copy.getComponentParam());
        copy.setComponentParam(maps);

        return copy;
    }

    /**
     * 处理模板节点中的国际化文本
     *
     * @param assembles 模板节点集合
     * @return 处理后的模板节点集合
     */
    private List<Map<String, Object>> processAssemblesForI18n(List<Map<String, Object>> assembles) {
        if (assembles == null) {
            return null;
        }

        List<Map<String, Object>> result = new ArrayList<>();

        for (Map<String, Object> assemble : assembles) {
            Map<String, Object> processedNode = deepCopy(assemble);

            i18nNodeText(processedNode);

            result.add(processedNode);
        }

        return result;
    }

    @SuppressWarnings("unchecked")
    private void i18nNodeText(Map<String, Object> node) {
        if (node.containsKey("attrs")) {
            Map<String, Object> attrs = (Map<String, Object>) node.get("attrs");
            if (attrs.containsKey("label")) {
                Map<String, Object> label = (Map<String, Object>) attrs.get("label");
                if (label.containsKey("text")) {
                    String originalText = (String) label.get("text");
                    label.put("text", getLocalizedFlowchartText(originalText));
                }
            }
        }

        if (node.containsKey("data")) {
            Object dataObj = node.get("data");
            if (dataObj instanceof Map) {
                Map<String, Object> data = (Map<String, Object>) dataObj;
                if (data.containsKey("label")) {
                    Object labelVal = data.get("label");
                    if (labelVal instanceof String) {
                        data.put("label", getLocalizedFlowchartText((String) labelVal));
                    }
                }
                if (data.containsKey("data")) {
                    Object innerDataObj = data.get("data");
                    if (innerDataObj instanceof Map) {
                        Map<String, Object> innerData = (Map<String, Object>) innerDataObj;
                        if (innerData.containsKey("name")) {
                            Object nameVal = innerData.get("name");
                            if (nameVal instanceof String) {
                                innerData.put("name", getLocalizedFlowchartText((String) nameVal));
                            }
                        }
                        if (innerData.containsKey("text")) {
                            Object textVal = innerData.get("text");
                            if (textVal instanceof String) {
                                innerData.put("text", getLocalizedFlowchartText((String) textVal));
                            }
                        }
                    }
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> deepCopy(Map<String, Object> original) {
        if (original == null) {
            return null;
        }
        Map<String, Object> copy = new LinkedHashMap<>(original.size());
        for (Map.Entry<String, Object> entry : original.entrySet()) {
            copy.put(entry.getKey(), deepCopyValue(entry.getValue()));
        }
        return copy;
    }

    @SuppressWarnings("unchecked")
    private Object deepCopyValue(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Map) {
            return deepCopy((Map<String, Object>) value);
        }
        if (value instanceof List) {
            return deepCopyList((List<Object>) value);
        }
        return value;
    }


    @SuppressWarnings("unchecked")
    private List<Object> deepCopyList(List<Object> originalList) {
        if (originalList == null) {
            return null;
        }
        List<Object> copyList = new ArrayList<>(originalList.size());
        for (Object item : originalList) {
            copyList.add(deepCopyValue(item));
        }
        return copyList;
    }

    /**
     * 获取流程图节点的国际化文本
     *
     * @param originalText 原始文本
     * @return 国际化后的文本
     */
    private String getLocalizedFlowchartText(String originalText) {
        if (originalText == null) {
            return originalText;
        }

        String messageKey = null;

        // 检查是否为开始节点（支持简体中文、繁体中文、英文）
        if (isStartNodeType(originalText)) {
            messageKey = "flowchart.node.start";
        }
        // 检查是否为结束节点（支持简体中文、繁体中文、英文）
        else if (isEndNodeType(originalText)) {
            messageKey = "flowchart.node.end";
        } else {
            // 如果不是预定义的节点文本，直接返回原文本
            return originalText;
        }

        try {
            // 使用国际化资源获取当前语言环境下的翻译文本
            return messageSource.getMessage(
                    messageKey,
                    null,
                    originalText, // 如果找不到对应的消息，使用原始文本作为默认值
                    LocaleContextHolder.getLocale()
            );
        } catch (Exception e) {
            logger.warn("获取国际化流程图文本失败，使用默认文本: {}", originalText, e);
            return originalText;
        }
    }

    private boolean isStartNodeType(String text) {
        if (text == null) {
            return false;
        }

        // 统一转换为小写并去除首尾空白进行比较
        String normalizedText = text.toLowerCase().trim();

        // 包含简体中文、繁体中文、英文的开始节点文本
        String[] startVariants = {
                "start",      // 英文
                "begin",      // 英文
                "开始",       // 简体中文
                "開始",       // 繁体中文
                "start".toLowerCase(),
                "begin".toLowerCase()
        };

        for (String variant : startVariants) {
            if (normalizedText.equals(variant.toLowerCase())) {
                return true;
            }
        }

        return false;
    }
    private boolean isEndNodeType(String text) {
        if (text == null) {
            return false;
        }

        // 统一转换为小写并去除首尾空白进行比较
        String normalizedText = text.toLowerCase().trim();

        // 包含简体中文、繁体中文、英文的结束节点文本
        String[] endVariants = {
                "end",        // 英文
                "finish",     // 英文
                "结束",       // 简体中文
                "結束",       // 繁体中文
                "end".toLowerCase(),
                "finish".toLowerCase()
        };

        for (String variant : endVariants) {
            if (normalizedText.equals(variant.toLowerCase())) {
                return true;
            }
        }

        return false;
    }
    /**
     * 获取国际化处理后的模板名称
     *
     * @param originalName 原始模板名称
     * @return 国际化处理后的模板名称
     */
    private String getLocalizedTemplateName(String originalName) {
        if (originalName == null) {
            return originalName;
        }

        String messageKey = null;

        // 检查是否为开始相关的名称（支持简体中文、繁体中文、英文）
        if (isStartTemplateName(originalName)) {
            messageKey = "flowchart.node.start";
        }
        // 检查是否为结束相关的名称（支持简体中文、繁体中文、英文）
        else if (isEndTemplateName(originalName)) {
            messageKey = "flowchart.node.end";
        } else {
            // 如果不是预定义的名称，直接返回原文本
            return originalName;
        }

        try {
            // 使用国际化资源获取当前语言环境下的翻译文本
            return messageSource.getMessage(
                    messageKey,
                    null,
                    originalName, // 如果找不到对应的消息，使用原始文本作为默认值
                    LocaleContextHolder.getLocale()
            );
        } catch (Exception e) {
            logger.warn("获取国际化模板名称失败，使用默认名称: {}", originalName, e);
            return originalName;
        }
    }

    /**
     * 判断文本是否为开始相关的模板名称（支持简体中文、繁体中文、英文）
     *
     * @param text 待检测文本
     * @return 是否为开始相关的模板名称
     */
    private boolean isStartTemplateName(String text) {
        if (text == null) {
            return false;
        }

        // 统一转换为小写并去除首尾空白进行比较
        String normalizedText = text.toLowerCase().trim();

        // 包含简体中文、繁体中文、英文的开始相关名称
        String[] startVariants = {
                "start",      // 英文
                "begin",      // 英文
                "开始",       // 简体中文
                "開始",       // 繁体中文
                "start".toLowerCase(),
                "begin".toLowerCase()
        };

        for (String variant : startVariants) {
            if (normalizedText.equals(variant.toLowerCase())) {
                return true;
            }
        }

        return false;
    }

    /**
     * 判断文本是否为结束相关的模板名称（支持简体中文、繁体中文、英文）
     *
     * @param text 待检测文本
     * @return 是否为结束相关的模板名称
     */
    private boolean isEndTemplateName(String text) {
        if (text == null) {
            return false;
        }

        // 统一转换为小写并去除首尾空白进行比较
        String normalizedText = text.toLowerCase().trim();

        // 包含简体中文、繁体中文、英文的结束相关名称
        String[] endVariants = {
                "end",        // 英文
                "finish",     // 英文
                "结束",       // 简体中文
                "結束",       // 繁体中文
                "end".toLowerCase(),
                "finish".toLowerCase()
        };

        for (String variant : endVariants) {
            if (normalizedText.equals(variant.toLowerCase())) {
                return true;
            }
        }

        return false;
    }


    @Override
    public List<TextLibDetailVo> detailListById(String id) {
        List<TextLibrary> list = this.list(Wrappers.lambdaQuery(TextLibrary.class).like(TextLibrary::getId, id));
        return PropertyUtils.copy(list, TextLibDetailVo.class);
    }

    @Override
    public void batchUpdateTextLibrary(TextLibBatchDTO dto) {
        List<TextLibrary> upDbs = new ArrayList<>();
        dto.getTextLibs().forEach(vo -> {
            if (StrUtil.isNotBlank(vo.getTextId())) {
                TextLibrary textLibrary = this.getMapper().selectById(vo.getTextId());
                textLibrary.setTaskRef(vo.getFilePath());
                textLibrary.setSource(dto.getSource());
                upDbs.add(textLibrary);
            }
        });
        if (!upDbs.isEmpty()) {
            this.updateBatch(upDbs);
        }
    }



    @Override
    public BaseMapper<TextLibrary> getMapper() {
        return buildMapper(TextLibrary.class);
    }

    @Override
    public IService<TextLibrary> getService() {
        return buildService(TextLibrary.class);
    }

    private Map<String, String> handleColumnState(TextLibUpdDTO textLibrary) {
        Map<String, String> columStateMap = new HashMap<>();
        for (Field declaredField : textLibrary.getClass().getDeclaredFields()) {
            if (declaredField.isAnnotationPresent(ColumnStateValid.class)) {
                columStateMap.put(declaredField.getName(), ENABLE.name());
            }
        }
        return columStateMap;
    }

    @Override
    public boolean updateBatchWithState(TextLibrary upDb) throws IllegalAccessException {
        for (Field field : upDb.getClass().getDeclaredFields()) {
            if (DISABLED.name().equals(upDb.getColumnState().get(field.getName()))) {
                field.setAccessible(true);
                field.set(upDb, null);
            }
        }
        return this.updateById(upDb) == 1;
    }


    @Override
    public TextLibrary clearComfyuiHistory(String textId, String source) {
        this.getService().update(Wrappers.lambdaUpdate(TextLibrary.class)
                .set(TextLibrary::getPromptId, null).set(TextLibrary::getQueueNum, null)
                .set(TextLibrary::getNextPromptId, null).set(TextLibrary::getNextQueueNum, null)
                .set(TextLibrary::getThirdPromptId, null).set(TextLibrary::getThirdQueueNum, null)
                .set(TextLibrary::getErrorMsg, null).set(TextLibrary::getGenerationTime, null)
                .eq(TextLibrary::getId, textId).eq(TextLibrary::getIsLock, true));
        return this.getService().getById(textId);
    }

    @Override
    public TextLibrary lock(String textId) {
        if (!this.getService().update(Wrappers.lambdaUpdate(TextLibrary.class)
                .set(TextLibrary::getIsLock, true).eq(TextLibrary::getId, textId).eq(TextLibrary::getIsLock, false))) {
            String message = messageSource.getMessage("database.lock.exception",
                    null, "数据库加锁异常", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        return this.getService().getById(textId);
    }

    @Override
    public TextLibrary unlock(String textId) {
        if (!this.getService().update(Wrappers.lambdaUpdate(TextLibrary.class)
                .set(TextLibrary::getIsLock, false).eq(TextLibrary::getId, textId)/*.eq(TextLibrary::getIsLock, true)*/)) {
            String message = messageSource.getMessage("database.unlock.exception",
                    null, "数据库解锁异常", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        return this.getService().getById(textId);
    }

}

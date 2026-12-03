package cn.callfans.social.api.config.server.impl.template;

import cn.callfans.framework.job.CallfansJobService;
import cn.callfans.framework.job.req.JobInfo;
import cn.callfans.social.api.config.server.event.aigc.product.AIGCProducer;
import cn.callfans.commons.utils.EmptyUtil;
import cn.callfans.social.api.config.server.comfyui.websocket.event.HuoShanImageOCREvent;
import cn.callfans.social.api.config.api.enums.*;
import cn.callfans.social.api.config.api.dto.template.*;
import cn.callfans.social.api.config.server.event.aigc.param.StartTask;
import cn.callfans.social.api.config.api.repository.TemplateExecutionRecordRepository;
import cn.callfans.social.api.config.api.repository.TemplateLibraryRepository;
import cn.callfans.social.api.config.api.repository.TextLibraryRepository;
import cn.callfans.social.api.config.api.service.template.TemplateService;
import cn.callfans.social.api.config.api.vo.template.TemplateAddVO;
import cn.callfans.social.api.config.api.vo.template.TemplateLibraryVO;
import cn.callfans.framework.aspectj.DataScopeAspect;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.entities.*;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.ReflectUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.toolkit.ChainWrappers;
import com.xxl.job.core.biz.model.ReturnT;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.CompletableFuture;



@Service
@DS(DB.CS)

@Slf4j
public class TemplateServiceImpl implements TemplateService {

    @Resource
    private TemplateLibraryRepository templateLibraryRepository;

    @Resource
    private TemplateExecutionRecordRepository templateExecutionRecordRepository;

    @Resource
    private CallfansJobService callfansJobService;

    @Resource
    private AIGCProducer aigcProducer;

//    @Value("${image}")
//    private String image;
    @Resource
    private TextLibraryRepository textLibraryRepository;
    
    @Resource
    private MessageSource messageSource;



    @Value("${callfans.job.groupId}")
    private Integer jobGroup;

    /**
     * 构建查询条件
     *
     * @param templateLibraryPageDTO 查询条件
     * @return queryWrapper
     */
    private QueryWrapper<TemplateLibrary> queryWrapper(TemplateLibraryPageDTO templateLibraryPageDTO) {
        QueryWrapper<TemplateLibrary> queryWrapper = new QueryWrapper<>();

        // 模板名称
        if (EmptyUtil.isNotNullOrEmpty(templateLibraryPageDTO.getTemplateName())) {
            queryWrapper.lambda()
                    .like(TemplateLibrary::getTemplateName, templateLibraryPageDTO.getTemplateName());
        }

        // 模板状态
        if (EmptyUtil.isNotNullOrEmpty(templateLibraryPageDTO.getTemplateStatus())) {
            queryWrapper.lambda()
                    .eq(TemplateLibrary::getTemplateStatus, templateLibraryPageDTO.getTemplateStatus());
        }

        // lastEndTime
        List<LocalDateTime> lastEndTime = templateLibraryPageDTO.getLastEndTime();
        if (lastEndTime != null && lastEndTime.size() >= 2) {
            queryWrapper.lambda()
                    .between(TemplateLibrary::getLastEndTime, lastEndTime.get(0), lastEndTime.get(1));
        }

        // 添加排序条件
        queryWrapper.lambda()
                .orderByDesc(TemplateLibrary::getCreateTime);

        return queryWrapper;
    }

    /**
     * 模板库分页查询
     *
     * @param templateLibraryPageDTO 查询条件
     * @return 结果
     */
    @Override
    public Page<TemplateLibraryVO> findPage(TemplateLibraryPageDTO templateLibraryPageDTO) {

        Map<String, String> params = (Map<String, String>) ReflectUtil.getFieldValue(templateLibraryPageDTO, DataScopeAspect.PARAMS);
        if (CollUtil.isEmpty(params)) {
            params = new HashMap<>();
        }
        // 构建分页对象
        Page<TemplateLibrary> templateLibraryPage = new Page<>(templateLibraryPageDTO.getCurrent(), templateLibraryPageDTO.getSize());
        // 构建查询条件
        QueryWrapper<TemplateLibrary> queryWrapper = queryWrapper(templateLibraryPageDTO);
        queryWrapper.apply(CollUtil.isNotEmpty(params), params.get(DataScopeAspect.DATA_SCOPE));
        // 查询
        Page<TemplateLibrary> page = templateLibraryRepository.getService().page(templateLibraryPage, queryWrapper);

        // 将 TemplateLibrary 转换为 TemplateLibraryVO
        return (Page<TemplateLibraryVO>) page.convert(templateLibrary -> {
            // 对模板节点进行国际化处理
            List<Map<String, Object>> processedAssembles = processAssemblesForI18n(templateLibrary.getAssembles());

            return
                    TemplateLibraryVO.builder()
                            .id(templateLibrary.getId().toString())
                            .templateName(templateLibrary.getTemplateName())
                            .templateStatus(templateLibrary.getTemplateStatus())
                            .triggerTime(templateLibrary.getTriggerTime())
                            .lastEndTime(templateLibrary.getLastEndTime())
                            .executionTimes(
                                    (int) templateExecutionRecordRepository.getService().count(Wrappers.lambdaQuery(TemplateExecutionRecord.class)
                                            .eq(TemplateExecutionRecord::getTemplateLibraryId, templateLibrary.getId()))
                                    /*templateLibrary.getExecutionTimes()*/)
                            .assembles(processedAssembles)
                            .connections(templateLibrary.getConnections())
                            .build();
        });
    }

    /**
     * 批量删除模板库
     *
     * @param templateLibraryDelDTO 参数
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteTemplateLibrary(TemplateLibraryDelDTO templateLibraryDelDTO) {
        // 模板库id集合
        List<String> templateLibraryIds = templateLibraryDelDTO.getTemplateLibraryIds();
        // 查询模板库
        List<TemplateLibrary> templateLibraries = templateLibraryRepository.getService().listByIds(templateLibraryIds);
        if (EmptyUtil.isNullOrEmpty(templateLibraries)) {
            String message = messageSource.getMessage("template.library.not.exists",
                    null, "模板库不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        // 启用的模板不能删除
        if (templateLibraries.stream().anyMatch(templateLibrary -> templateLibrary.getTemplateStatus().equals(1))) {
            String message = messageSource.getMessage("template.cannot.delete.enabled",
                    null, "启用的模板不能删除", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        // 文本库配置模板不能删除
//        if (templateLibraries.stream().anyMatch(templateLibrary -> "PRODUCT".equals(templateLibrary.getTemplateType()))) {
//            throw new BusinessException("文本库配置模板不能删除");
//        }
        // 校验模板库执行记录是否存在
        List<TemplateExecutionRecord> templateExecutionRecords = templateExecutionRecordRepository.list(new LambdaQueryWrapper<TemplateExecutionRecord>().in(TemplateExecutionRecord::getTemplateLibraryId, templateLibraryIds));
        if (EmptyUtil.isNotNullOrEmpty(templateExecutionRecords)) {

            // 执行中的模板不能删除 抛异常提示具体是哪个模板名称在执行
            templateExecutionRecordRepository.list(new LambdaQueryWrapper<TemplateExecutionRecord>().in(TemplateExecutionRecord::getTemplateLibraryId, templateLibraryDelDTO.getTemplateLibraryIds())).forEach(templateExecutionRecord -> {
                templateLibraries.forEach(templateLibrary -> {
                    if (templateExecutionRecord.getExecutionStatus().equals(TemplateStatusEnum.IN_EXECUTION)) {
                        String message = messageSource.getMessage("template.cannot.delete.executing",
                                new Object[]{templateLibrary.getTemplateName()},
                                "模板：" + templateLibrary.getTemplateName() + "正在执行中，不能删除", LocaleContextHolder.getLocale());
                        throw new BusinessException(message);
                    }
                });
            });
            // 删除模板库执行记录
            boolean res = templateExecutionRecordRepository.getService().removeBatchByIds(templateExecutionRecords.stream().map(TemplateExecutionRecord::getId).toList());
            if (!res) {
                String message = messageSource.getMessage("template.execution.record.delete.fail",
                        null, "模板库执行记录删除失败", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }
        }
        // 制空文本库AIGC标识
        if (textLibraryRepository.getService().exists(Wrappers.lambdaQuery(TextLibrary.class)
                .in(TextLibrary::getAigcId, templateLibraryIds))) {
            ChainWrappers.lambdaUpdateChain(TextLibrary.class)
                    .set(TextLibrary::getAigcId, null)
                    .set(TextLibrary::getSource, null)
                    .set(TextLibrary::getComponentParam, null)
                    .in(TextLibrary::getAigcId, templateLibraryIds)
                    .update();
        }
        // 删除模板库
        boolean result = templateLibraryRepository.getService().removeBatchByIds(templateLibraries);
        if (!result) {
            String message = messageSource.getMessage("template.delete.fail",
                    null, "模板库删除失败", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        try {
            templateLibraries.forEach(templateLibrary -> {
                // 删除callfansJob的任务
                callfansJobService.stop(templateLibrary.getJobId());
                callfansJobService.remove((templateLibrary.getJobId()));
            });
        } catch (Exception e) {
            log.error("删除job平台任务失败：{}", e.getMessage());
            String message = messageSource.getMessage("template.job.delete.fail",
                    null, "删除job平台任务失败", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

    }

    /**
     * 批量修改模板库状态-开启
     *
     * @param templateLibraryUpdateBatchStatusDTO 修改条件
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void openBatchStatus(TemplateLibraryUpdateBatchStatusDTO templateLibraryUpdateBatchStatusDTO) {
        // 查询模板库
        List<TemplateLibrary> templateLibraries = templateLibraryRepository.getService().listByIds(templateLibraryUpdateBatchStatusDTO.getTemplateLibraryIds());
        if (EmptyUtil.isNullOrEmpty(templateLibraries)) {
            String message = messageSource.getMessage("template.library.not.exists",
                    null, "模板库不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        // 状态是0则启用callfansJob平台的任务
        templateLibraries.forEach(templateLibrary -> {
            if (EmptyUtil.isNotNullOrEmpty(templateLibrary.getJobId())) {
                try {
                   callfansJobService.start(templateLibrary.getJobId());
                } catch (Exception e) {
                    log.error("停用job平台任务失败：{}", e.getMessage());
//                    throw new BusinessException("停用job平台任务失败");
                }
            }
        });
        // 修改模板库状态
        List<TemplateLibrary> templateLibraryList = templateLibraries.stream().peek(templateLibrary ->
                templateLibrary.setTemplateStatus(1)).toList();

        boolean result = templateLibraryRepository.getService().updateBatchById(templateLibraryList);
        if (!result) {
            String message = messageSource.getMessage("template.open.batch.status.fail",
                    null, "禁用模板库失败", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
    }

    /**
     * 批量修改模板库状态-关闭
     *
     * @param templateLibraryUpdateBatchStatusDTO 修改条件
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void closeBatchStatus(TemplateLibraryUpdateBatchStatusDTO templateLibraryUpdateBatchStatusDTO) {
        // 查询模板库
        List<TemplateLibrary> templateLibraries = templateLibraryRepository.getService().listByIds(templateLibraryUpdateBatchStatusDTO.getTemplateLibraryIds());
        if (EmptyUtil.isNullOrEmpty(templateLibraries)) {
            String message = messageSource.getMessage("template.library.not.exists",
                    null, "模板不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        // 判断任务的状态
        List<TemplateExecutionRecord> executingRecords = templateExecutionRecordRepository.list(
                new LambdaQueryWrapper<TemplateExecutionRecord>()
                        .in(TemplateExecutionRecord::getTemplateLibraryId, templateLibraryUpdateBatchStatusDTO.getTemplateLibraryIds())
                        .eq(TemplateExecutionRecord::getExecutionStatus, TemplateStatusEnum.IN_EXECUTION)
        );

        if (!executingRecords.isEmpty()) {
            for (TemplateExecutionRecord record : executingRecords) {
                Optional<TemplateLibrary> executingTemplate = templateLibraries.stream()
                        .filter(templateLibrary -> templateLibrary.getId().toString().equals(record.getTemplateLibraryId()))
                        .findFirst();

                if (executingTemplate.isPresent()) {
                    String message = messageSource.getMessage("template.cannot.disable.executing",
                            new Object[]{executingTemplate.get().getTemplateName()},
                            "模板：" + executingTemplate.get().getTemplateName() + " 正在执行中，不能禁用", LocaleContextHolder.getLocale());
                    throw new BusinessException(message);
                }
            }
        }
        // 状态是1则停用callfansJob平台的任务
        templateLibraries.forEach(templateLibrary -> {
            if (EmptyUtil.isNotNullOrEmpty(templateLibrary.getJobId())) {
                try {
                    callfansJobService.stop(templateLibrary.getJobId());
                } catch (Exception e) {
                    log.error("停用job平台任务失败：{}", e.getMessage());
//                    throw new BusinessException("停用job平台任务失败");
                }
            }
        });
        // 修改模板库状态
        List<TemplateLibrary> templateLibraryList = templateLibraries.stream().peek(templateLibrary ->
                templateLibrary.setTemplateStatus(0)).toList();

        boolean result = templateLibraryRepository.getService().updateBatchById(templateLibraryList);
        if (!result) {
            String message = messageSource.getMessage("template.close.batch.status.fail",
                    null, "启用模板失败", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
    }

    /**
     * 新增模板库
     *
     * @param templateLibrarySaveDTO 新增条件
     */
    @Override
    public TemplateAddVO saveTemplateLibrary(TemplateLibrarySaveDTO templateLibrarySaveDTO) {
        // 保存模板库
        TemplateLibrary templateLibrary = saveTemplate(templateLibrarySaveDTO);
        //TODO 保存callfansJob平台任务
//        ReturnT<String> add = saveCallFansJob(templateLibrarySaveDTO, templateLibrary);
//        templateLibrary.setJobId(Integer.parseInt(add.getContent()));
        // 更新模板库
        templateLibraryRepository.getService().updateById(templateLibrary);

        return BeanUtil.toBean(templateLibrary, TemplateAddVO.class);
    }

    /**
     * 保存callfansJob平台任务
     *
     * @param templateLibrarySaveDTO 模板参数
     * @param templateLibrary        模板库
     * @return jobId
     */
    // TODO
    private ReturnT<String> saveCallFansJob(TemplateLibrarySaveDTO templateLibrarySaveDTO, TemplateLibrary templateLibrary) {
        // 模板库对接callfansJob
        JobInfo jobInfo = JobInfo.builder().author("callfans-sma").jobGroup(jobGroup).jobDesc(templateLibrarySaveDTO.getTemplateName())
                .scheduleType("CRON").glueType("BEAN").executorHandler("TemplateExecute").executorRouteStrategy("FIRST")
                .misfireStrategy("DO_NOTHING").executorBlockStrategy("SERIAL_EXECUTION")
                .glueRemark("GLUE代码初始化").build();
        jobInfo.setScheduleConf(templateLibrary.getCronExpr());
        jobInfo.setExecutorParam(templateLibrary.getId().toString());
        jobInfo.setJobDesc(templateLibrarySaveDTO.getTemplateName());
        // 更新callfans—job
        ReturnT<String> add = null;
        try {
            add = callfansJobService.add(jobInfo);
            callfansJobService.start(Integer.parseInt(add.getContent()));
            log.info("新建callfansJob 任务完成：{}", JSONUtil.toJsonStr(add));
        } catch (Exception e) {
            log.error("新建callfansJob任务或启用callfansJob任务失败：{}", e.getMessage());
//            throw new BusinessException("新建callfansJob任务或启用callfansJob任务失败");
        }
        return add;
    }

    /**
     * 保存模板库
     *
     * @param templateLibrarySaveDTO 保存条件
     * @return TemplateLibrary
     */
    private TemplateLibrary saveTemplate(TemplateLibrarySaveDTO templateLibrarySaveDTO) {
        String hour = templateLibrarySaveDTO.getTriggerTime();
        if (EmptyUtil.isNullOrEmpty(hour)) {
            String message = messageSource.getMessage("template.trigger.time.required",
                    null, "触发时间不能为空", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        // 校验名称不能重复
        List<TemplateLibrary> templateLibraryList = templateLibraryRepository.getService().list(
                new LambdaQueryWrapper<TemplateLibrary>()
                        .eq(TemplateLibrary::getTemplateName, templateLibrarySaveDTO.getTemplateName()));
        if (EmptyUtil.isNotNullOrEmpty(templateLibraryList)) {
            String message = messageSource.getMessage("template.name.duplicate",
                    null, "模板名称不能重复", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        TemplateLibrary templateLibrary = TemplateLibrary.builder()
                .templateName(templateLibrarySaveDTO.getTemplateName())
                .triggerTime(templateLibrarySaveDTO.getTriggerTime())
                .assembles(templateLibrarySaveDTO.getAssembles())
                .connections(templateLibrarySaveDTO.getConnections())
                .templateStatus(1)
                // 将时间转成cron表达式
                .cronExpr(String.format("0 0 %d * * ?", Integer.parseInt(hour)))
                .build();
        boolean result = templateLibraryRepository.getService().save(templateLibrary);
        if (!result) {
            String message = messageSource.getMessage("template.save.fail",
                    null, "模板库保存失败", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        return templateLibrary;
    }

    /**
     * 根据id查询模板库
     *
     * @param id id
     * @return 结果
     */
    @Override
    public TemplateLibraryVO getTemplateLibraryById(String id) {
        TemplateLibrary templateLibrary = templateLibraryRepository.getService().getById(id);
        if (EmptyUtil.isNullOrEmpty(templateLibrary)) {
            return null;
//            throw new BusinessException("模板库不存在");
        }

        // 对模板节点进行国际化处理
        List<Map<String, Object>> processedAssembles = processAssemblesForI18n(templateLibrary.getAssembles());

        return TemplateLibraryVO.builder()
                .id(templateLibrary.getId().toString())
                .templateName(templateLibrary.getTemplateName())
                .triggerTime(String.valueOf(templateLibrary.getTriggerTime()))
                .templateStatus(templateLibrary.getTemplateStatus())
                .assembles(processedAssembles)
                .connections(templateLibrary.getConnections())
                .build();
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
            Map<String, Object> processedNode = new HashMap<>(assemble);

            // 检查并处理节点属性
            if (processedNode.containsKey("attrs")) {
                Map<String, Object> attrs = (Map<String, Object>) processedNode.get("attrs");

                // 检查并处理标签属性
                if (attrs.containsKey("label")) {
                    Map<String, Object> label = (Map<String, Object>) attrs.get("label");

                    // 检查并处理文本内容
                    if (label.containsKey("text")) {
                        String originalText = (String) label.get("text");

                        // 根据原始文本获取国际化翻译
                        String localizedText = getLocalizedFlowchartText(originalText);
                        label.put("text", localizedText);
                    }
                }
            }

            result.add(processedNode);
        }

        return result;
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
            log.warn("获取国际化文本失败，使用默认文本: {}", originalText, e);
            return originalText;
        }

    }

    /**
     * 判断文本是否为开始节点类型（支持简体中文、繁体中文、英文）
     *
     * @param text 待检测文本
     * @return 是否为开始节点
     */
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

    /**
     * 判断文本是否为结束节点类型（支持简体中文、繁体中文、英文）
     *
     * @param text 待检测文本
     * @return 是否为结束节点
     */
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
     * 修改模板库
     *
     * @param templateLibraryUpdateDTO 修改条件
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public TemplateAddVO updateTemplateLibraryById(TemplateLibraryUpdateDTO templateLibraryUpdateDTO) {
        TemplateLibrary templateLibrary = templateLibraryRepository.getService().getById(templateLibraryUpdateDTO.getTemplateLibraryId());
        if (EmptyUtil.isNullOrEmpty(templateLibrary)) {
            String message = messageSource.getMessage("template.library.not.exists",
                    null, "模板库不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        // 校验名称不能重复 但是不能是自己的名称
        List<TemplateLibrary> templateLibraryList = templateLibraryRepository.getService().list(
                new LambdaQueryWrapper<TemplateLibrary>()
                        .eq(TemplateLibrary::getTemplateName, templateLibraryUpdateDTO.getTemplateName())
                        .ne(TemplateLibrary::getId, templateLibraryUpdateDTO.getTemplateLibraryId()));
        if (EmptyUtil.isNotNullOrEmpty(templateLibraryList)) {
            String message = messageSource.getMessage("template.name.duplicate",
                    null, "模板名称不能重复", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        TemplateLibrary bean = BeanUtil.toBean(templateLibraryUpdateDTO, TemplateLibrary.class);
        bean.setCronExpr(String.format("0 0 %d * * ?", Integer.parseInt(templateLibraryUpdateDTO.getTriggerTime())));
        bean.setJobId(templateLibrary.getJobId());
        bean.setId(Long.valueOf(templateLibraryUpdateDTO.getTemplateLibraryId()));
        boolean result = templateLibraryRepository.getService().updateById(bean);
        if (!result) {
            String message = messageSource.getMessage("template.update.fail",
                    null, "模板库修改失败", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        //修改callfansJob平台任务
        try {
            // 停用callfansJob平台任务
            callfansJobService.stop(templateLibrary.getJobId());
            // 更新callfansJob平台任务
            JobInfo jobInfo = JobInfo.builder().author("callfans-sma").jobGroup(jobGroup).jobDesc(bean.getTemplateName())
                    .scheduleType("CRON").glueType("BEAN").executorHandler("TemplateExecute").executorRouteStrategy("FIRST")
                    .misfireStrategy("DO_NOTHING").executorBlockStrategy("SERIAL_EXECUTION")
                    .glueRemark("GLUE代码初始化").build();
            jobInfo.setId(bean.getJobId());
            jobInfo.setScheduleConf(bean.getCronExpr());
            jobInfo.setExecutorParam(bean.getId().toString());
            jobInfo.setJobDesc(bean.getTemplateName());

            callfansJobService.update(jobInfo);
            callfansJobService.start(bean.getJobId());
        } catch (Exception e) {
            log.error("修改callfansJob平台任务失败：{}", e.getMessage());
//            throw new BusinessException("修改callfansJob平台任务失败");
        }
        return BeanUtil.toBean(bean, TemplateAddVO.class);
    }

    /**
     * 执行模板
     *
     * @param templateLibraryExecuteDTO 执行条件
     */
    @Override
    public void executeTemplate(TemplateLibraryExecuteDTO templateLibraryExecuteDTO) {
        TemplateLibrary templateLibrary;
        if (Objects.nonNull(templateLibraryExecuteDTO.getTemplateLibrary())) {
            templateLibrary = templateLibraryExecuteDTO.getTemplateLibrary();
        } else {
            // 查询模板
            templateLibrary = templateLibraryRepository.getById(templateLibraryExecuteDTO.getTemplateId());
        }
        if (EmptyUtil.isNullOrEmpty(templateLibrary)) {
            String message = messageSource.getMessage("template.library.not.exists",
                    null, "模板不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        // 校验模板状态
        if (templateLibrary.getTemplateStatus().equals(0) && "USER".equals(templateLibrary.getTemplateType())) {
            String message = messageSource.getMessage("template.disabled",
                    null, "模板已禁用", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        if (templateExecutionRecordRepository.getService().exists(Wrappers.lambdaQuery(TemplateExecutionRecord.class)
                .eq(TemplateExecutionRecord::getTemplateLibraryId, templateLibrary.getId()).and(i ->
                        i.eq(TemplateExecutionRecord::getExecutionStatus, TemplateStatusEnum.IN_EXECUTION).or()
                                .eq(TemplateExecutionRecord::getExecutionStatus, TemplateStatusEnum.BE_EXECUTED)))){
            String message = messageSource.getMessage("template.executing.please.retry",
                    null, "当前模板存在执行中,请任务结束后重试", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        aigcProducer.sendStartMessage(StartTask.builder().execSource(AigcExecSource.TEMPLATE).tempId(templateLibrary.getId())
                .assembles(templateLibrary.getAssembles()).build());

//        List<Map<String, Object>> assemblesMap = templateLibrary.getAssembles();
//        List<Assembly> assembles = new ArrayList<>();
//        for (Map<String, Object> assemblyMap : assemblesMap) {
//            Assembly assembly = convertToAssembly(assemblyMap);
//            assembles.add(assembly);
//        }
//        List<Assembly> textAssemblies = new ArrayList<>();
//        for (ComfyuiTask value : ComfyuiTask.values()) {
//            textAssemblies.addAll(assembles.stream().filter(assembly -> value.getContent().contains(assembly.getAssemblyType())).toList());
//        }
//        // 若匹配到text相关工作流则执行下方代码
//        for (Assembly assembly : textAssemblies) {
//            TextLibrary textLibrary = new TextLibrary();
//            textLibrary.setState(TextLibState.ENABLE);
//            textLibrary.setExecState(TaskStatusEnum.IN_QUEUE.name());
//            textLibrary.setThemeSettings(TextThemeSettings.L);
//            textLibrary.setComfyuiTask(CUSTOM_SM);
//            switch (assembly.getAssemblyType()) {
//                case "CustomSM" -> {
//                    textLibrary.setMainText(assembly.getMainText());
//                }
//                case "Image2text", "Video2text" -> {
//                    textLibrary.setThemeSettings(TextThemeSettings.R);
//                    textLibrary.setTaskRef(assembly.getTaskRef());
//                }
//                case "TitleHashtagsMain" -> {
//                    textLibrary.setTopic(assembly.getTopic());
//                    textLibrary.setMainTextRef(assembly.getMainTextRef());
//                }
//            }
//            if (TextThemeSettings.R.equals(textLibrary.getThemeSettings())) {
//                textLibrary.setComfyuiTask(ComfyuiTask.IMAGE_2_TEXT);
//            } /*else if (TextThemeSettings.L.equals(textLibrary.getThemeSettings()) && StrUtil.isBlank(textLibrary.getTopic())) {
//                textLibrary.setComfyuiTask(TITLE_HASHTAGS_MAIN);
//            }*/
//            String textId = textRepository.addOrUpdateTextLibrary(PropertyUtils.copy(textLibrary, TextLibUpdDTO.class));
//            textLibrary.setId(textId);
//            redisUtil.set(SYNC_TEXT_LIB_TEMPLATE.concat(textId), templateExecutionRecord.getId());
//            comfyuiTextStatusScan.doComfyuiTask(textLibrary);
//        }
//        // 继续执行生图
//        List<Assembly> assemblies = assembles.stream().filter(assembly -> assembly.getAssemblyType().equals("image")).toList();
//        JSONObject obj = JSONUtil.createObj();
//
//        boolean hasFailedImages = false;
//        List<String> failedImageUrls = new ArrayList<>();
//
//        for (Assembly assembly : assemblies) {
//            // 调用comfyUi画图
//            PromptBody promptBody = new PromptBody();
//            promptBody.setApi("template");
//            promptBody.setClient_id(UUID.randomUUID().toString());
//            String fize = assembly.getFileSize();
//
//            HuoShanImageOCREvent huoShanImageOCREvent = new HuoShanImageOCREvent();
//            String apiScript = huoShanImageOCREvent.comfyScript();
//
//            JSON readJSON = parse(apiScript);
//
//            // 提示词
//            readJSON.putByPath("19.inputs.value", assembly.getTemplatePrompt());
//
//            promptBody.setPrompt(readJSON.toBean(HashMap.class));
//            PromptRlt prompt = null;
//
//            try {
//                prompt = comfyuiClient.prompt(promptBody);
//            } catch (Exception e) {
//
//                // 更新执行记录状态为失败，并记录错误原因
//                templateExecutionRecord.setExecutionStatus(TemplateStatusEnum.FAIL);
//                templateExecutionRecord.setEndTime(LocalDateTime.now());
//                templateExecutionRecord.setFailureReason("调用ComfyUI画图失败：" + e.getMessage());
//                templateExecutionRecordRepository.saveOrUpdate(templateExecutionRecord);
//
//                obj.putOpt("code", "failed");
//                obj.putOpt("errMsg", e.getMessage());
//                obj.putByPath("data.prompt_id", "");
//                obj.set("clientId", promptBody.getClient_id());
//                obj.putOpt("type", "processing");
//                obj.putOpt("data", JSONUtil.createObj());
//                log.error("调用comfyui画图失败", e);
//            }
//
//            if (CollUtil.isNotEmpty(prompt.getError())) {
//                obj.putOpt("code", "failed");
//                obj.putByPath("data.prompt_id", prompt.getPrompt_id());
//                obj.set("clientId", promptBody.getClient_id());
//                obj.putOpt("type", "finished");
//                obj.putOpt("data", JSONUtil.createObj());
//                log.info("调用comfyui画图失败", prompt.getError());
//            }
//
//            JSONObject initialObj = JSONUtil.createObj();
//            initialObj.putByPath("prompt_id", prompt.getPrompt_id());
//            initialObj.set("clientId", promptBody.getClient_id());
//
//            generateImageAsync(initialObj,templateExecutionRecord)
//                    .thenAccept(resultObj -> {
//                        // 图片生成成功后继续处理
//                        JSONObject jsonObject = JSONUtil.parseObj(resultObj);
//                        JSONObject data = jsonObject.getJSONObject("data");
//                        JSONObject imageInfo = data.getJSONObject("imageInfo");
//
//                        String image = imageInfo.getStr("image_url");
//                        MaterialLibrary materialLibrary = new MaterialLibrary();
//                        materialLibrary.setRecordId(templateExecutionRecord.getId());
//
//                        // 提取文件名
//                        String cleanedUrl = image.trim().replaceAll("^\"|\"$", "");
//                        String[] split = cleanedUrl.split("/");
//                        String fileName = split[split.length - 1].split("\\?")[0];
//
//                        materialLibrary.setFileUrl("social/oss/view/" + fileName);
//                        materialLibrary.setFileName(fileName);
//
//                        String[] split1 = fileName.split("\\.");
//                        materialLibrary.setFileType(split1.length > 1 ? split1[1] : "");
//                        materialLibrary.setFileDimension(assembly.getFileSize());
//
//                        // 获取文件大小
//                        String fileStatusInfo = minioClient.getFileStatusInfo(ossConfig.getBucketName(), fileName);
//                        if (fileStatusInfo.startsWith("ObjectStat")) {
//                            fileStatusInfo = fileStatusInfo.substring("ObjectStat".length());
//                        }
//                        int sizeIndex = fileStatusInfo.indexOf("size=");
//                        if (sizeIndex != -1) {
//                            int startIndex = sizeIndex + "size=".length();
//                            int endIndex = fileStatusInfo.indexOf(",", startIndex);
//                            if (endIndex == -1) {
//                                endIndex = fileStatusInfo.length() - 1;
//                            }
//                            String sizeStr = fileStatusInfo.substring(startIndex, endIndex);
//                            try {
//                                long size = Long.parseLong(sizeStr);
//                                double sizeInMB = size / (1024.0 * 1024.0);
//                                materialLibrary.setFileSize(String.format("%.2f MB", sizeInMB));
//                            } catch (NumberFormatException e) {
//                                log.error("文件大小解析失败: {}", e.getMessage());
//                            }
//                        }
//
//                        // 保存至数据库
//                        materialLibraryRepository.save(materialLibrary);
//
//                        // 更新模板记录
//                        updateTemplate(templateLibraryExecuteDTO, templateLibrary);
//
//                        // 更新执行记录状态
//                        templateExecutionRecord.setExecutionStatus(TemplateStatusEnum.SUCCESS);
//                        templateExecutionRecord.setEndTime(LocalDateTime.now());
//                        templateExecutionRecordRepository.saveOrUpdate(templateExecutionRecord);
//
//                    }).exceptionally(ex -> {
//                        log.error("异步图片生成失败：{}", ex.getMessage());
//                        templateExecutionRecord.setExecutionStatus(TemplateStatusEnum.FAIL);
//                        templateExecutionRecord.setEndTime(LocalDateTime.now());
//                        templateExecutionRecord.setFailureReason(ex.getMessage());
//                        templateExecutionRecordRepository.saveOrUpdate(templateExecutionRecord);
//                        return null;
//                    });
//        }
    }


    @Override
    public void cancelTempTask(String templateId) {
        // 查询模板
        TemplateLibrary cancelTemp = templateLibraryRepository.getById(templateId);
        if (Objects.nonNull(cancelTemp)) {
            aigcProducer.sendCancelMessage(cancelTemp.getId(), AigcExecSource.TEMPLATE);
        }
    }

    /**
     * 更新模板
     *
     * @param templateLibraryExecuteDTO 执行条件
     * @param templateLibrary           模板库
     */
    private void updateTemplate(TemplateLibraryExecuteDTO templateLibraryExecuteDTO, TemplateLibrary templateLibrary) {
        // 设置模板执行次数和结束时间
        TemplateLibrary template = new TemplateLibrary();
        template.setId(Long.valueOf(templateLibraryExecuteDTO.getTemplateId()));
        templateLibrary.setLastEndTime(LocalDateTime.now());
        templateLibrary.setExecutionTimes(templateLibrary.getExecutionTimes() + 1);
        templateLibraryRepository.updateById(templateLibrary);
    }

    private Assembly convertToAssembly(Map<String, Object> map) {
        // 将 Map 转换为 Assembly 对象
        Assembly assembly = new Assembly();
        assembly.setAssemblyType((String) map.get("assemblyType"));
        assembly.setTemplatePrompt((String) map.get("templatePrompt"));
        assembly.setFileSize((String) map.get("fileSize"));
        assembly.setFileNum((Integer) map.get("fileNum"));
        assembly.setId((String) map.get("id"));
        assembly.setMainText((String) map.get("mainText"));
        assembly.setTopic((String) map.get("topic"));
        assembly.setMainTextRef((String) map.get("mainTextRef"));
        assembly.setTaskRef((String) map.get("url"));
        return assembly;
    }

    public CompletableFuture<JSONObject> generateImageAsync(JSONObject prompt,TemplateExecutionRecord templateExecutionRecord) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                long startTime = System.currentTimeMillis();
                boolean imageGenerated = false;

                do {
                    prompt.putByPath("data.prompt_id", prompt.getByPath("prompt_id"));
                    HuoShanImageOCREvent huoShanImageOCREvent = new HuoShanImageOCREvent();
                    JSONObject obj = huoShanImageOCREvent.callback(prompt);
                    if (!JSONUtil.parseArray(obj.getByPath("data.imageInfo")).isEmpty()) {
                        log.info("图片生成成功：{}", obj.getByPath("data.imageInfo"));
                        return obj;
                    }
                    Thread.sleep(5000);

                    // 超时判断（例如每张图最多3分钟）
                    if (System.currentTimeMillis() - startTime > 3L * 60 * 1000) {
                        String message = messageSource.getMessage("image.generation.timeout",
                                null, "图片生成超时", LocaleContextHolder.getLocale());
                        throw new RuntimeException(message);
                    }

                } while (true);

            } catch (InterruptedException e) {
                Thread.currentThread().interrupt(); // 保留中断标志
                log.error("图片生成过程中发生中断异常", e);
                String message = messageSource.getMessage("image.generation.interrupted",
                        null, " 图片生成过程中发生中断异常", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            } catch (Exception e) {
                log.error("图片生成失败", e);
                // 更新执行记录状态为失败，并记录错误原因
                templateExecutionRecord.setExecutionStatus(TemplateStatusEnum.FAIL);
                templateExecutionRecord.setEndTime(LocalDateTime.now());
                templateExecutionRecord.setFailureReason("调用ComfyUI画图失败：" + e.getMessage());
                templateExecutionRecordRepository.saveOrUpdate(templateExecutionRecord);
                String message = messageSource.getMessage("image.generation.failed",
                        null, "图片生成失败", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }
        });
    }
}

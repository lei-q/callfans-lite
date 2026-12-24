package cn.callfans.social.api.config.server.impl;




import cn.callfans.commons.utils.EmptyUtil;
import cn.callfans.social.api.config.api.dto.appllication.ApplicationDTO;
import cn.callfans.social.api.config.api.dto.appllication.DynamicFormDTO;
import cn.callfans.social.api.config.api.dto.appllication.DynamicFormPageDTO;
import cn.callfans.social.api.config.api.vo.app.ApplicationTypeVO;
import cn.callfans.social.api.config.api.vo.app.DynamicFormAddVO;
import cn.callfans.social.api.config.api.vo.app.DynamicFormColumnVO;
import cn.callfans.social.api.config.api.vo.app.DynamicFormVO;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.entities.DynamicForm;
import cn.callfans.social.api.config.api.enums.ProjectBusinessEnum;
import cn.callfans.social.api.config.api.enums.ScriptPriorityEnum;
import cn.callfans.social.api.config.server.mapper.DynamicFormMapper;
import cn.callfans.social.api.config.api.service.IDynamicFormService;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;


@Service
@DS(DB.CS)

@Slf4j
public class DynamicFormServiceImpl extends ServiceImpl<DynamicFormMapper, DynamicForm> implements IDynamicFormService {

    @Resource
    private DynamicFormMapper dynamicFormMapper;

    @Resource
    private MessageSource messageSource;

    /**
     * 保存表单
     *
     * @param dynamicFormDTO 表单数据
     */
    @Override
    public DynamicFormAddVO saveDynamicForm(DynamicFormDTO dynamicFormDTO) {
        DynamicForm dynamicForm = BeanUtil.toBean(dynamicFormDTO, DynamicForm.class);
        dynamicForm.setProgramName(dynamicFormDTO.getProgramName());
        dynamicForm.setForm(dynamicFormDTO.getForm());
        dynamicForm.setProgramCategory(dynamicForm.getProgramCategory());
        dynamicForm.setExtendedColumn(dynamicFormDTO.getExtendedColumn());
        dynamicForm.setLogoPath(dynamicFormDTO.getLogoPath());
        dynamicForm.setSchedulingEngine(dynamicFormDTO.getSchedulingEngine());
        dynamicForm.setApplicationManagementId(dynamicFormDTO.getAppId());
        dynamicForm.setScriptId(dynamicFormDTO.getScriptId());
        dynamicForm.setFormTemplate(dynamicFormDTO.getFormTemplate());
        // 业务场景：校验并规范化；新增未传默认「日常任务」，更新未传保持原值（null 不更新）
        List<String> bizTypes = ProjectBusinessEnum.normalize(dynamicFormDTO.getBizTypes());
        if (bizTypes.isEmpty()) {
            bizTypes = dynamicForm.getId() == null ? List.of(ProjectBusinessEnum.DEFAULT.name()) : null;
        }
        dynamicForm.setBizTypes(bizTypes);
        // 执行优先级：收敛到 1~7；新增未传默认中级，更新未传保持原值（null 不更新）
        Integer priority = ScriptPriorityEnum.normalize(dynamicFormDTO.getPriority());
        if (priority != null) {
            dynamicForm.setPriority(priority);
        } else if (dynamicForm.getId() == null) {
            dynamicForm.setPriority(ScriptPriorityEnum.DEFAULT_PRIORITY);
        }
        this.saveOrUpdate(dynamicForm);
        return BeanUtil.toBean(dynamicForm, DynamicFormAddVO.class);
    }

    /**
     * 构建查询条件
     *
     * @param dynamicFormPageDTO 查询条件
     * @return queryWrapper
     */
    private QueryWrapper<DynamicForm> queryWrapper(DynamicFormPageDTO dynamicFormPageDTO) {
        QueryWrapper<DynamicForm> queryWrapper = new QueryWrapper<>();
        queryWrapper.lambda()
                // 应用类型
                .eq(EmptyUtil.isNotNullOrEmpty(dynamicFormPageDTO.getAppId()), DynamicForm::getApplicationManagementId, dynamicFormPageDTO.getAppId())
                // 分组
                .eq(EmptyUtil.isNotNullOrEmpty(dynamicFormPageDTO.getTaskType()), DynamicForm::getProgramName, dynamicFormPageDTO.getTaskType())
                // 按创建时间降序
                .orderByDesc(DynamicForm::getCreateTime);
        return queryWrapper;
    }

    /**
     * 查询表单分页
     *
     * @param dynamicFormPageDTO 分页参数
     * @return 结果
     */
    @Override
    public Page<JSONObject> queryDynamicForm(DynamicFormPageDTO dynamicFormPageDTO) {
        // 构建分页对象
        Page<DynamicForm> dynamicFormPage = new Page<>(dynamicFormPageDTO.getCurrent(), dynamicFormPageDTO.getSize());
        // 构建查询条件
        QueryWrapper<DynamicForm> queryWrapper = queryWrapper(dynamicFormPageDTO);
        // 执行分页查询
        Page<DynamicForm> page = this.page(dynamicFormPage, queryWrapper);
        // 直接转换并设置到 Page 对象中
        Page<DynamicFormVO> resultPage = (Page<DynamicFormVO>) page.convert(dynamicForm -> {
            DynamicFormVO vo = BeanUtil.toBean(dynamicForm, DynamicFormVO.class);
            vo.setBizTypes(ProjectBusinessEnum.orDefault(dynamicForm.getBizTypes()));
            return vo;
        });

        // 处理 form 字段的 JSON 值
        List<DynamicFormVO> records = resultPage.getRecords();

        List<JSONObject> list = records.stream().map(dynamicFormVO -> {
            List<Map<String, Object>> form = dynamicFormVO.getForm();
            JSONObject entries = JSONUtil.parseObj(dynamicFormVO);
            // 将form字符串转换为JSONArray
            JSONArray jsonArray = JSONUtil.parseArray(form);
            entries.put("form", jsonArray);
            return entries;
        }).collect(Collectors.toList());

        Page<JSONObject> objectPage = new Page<>();
        objectPage.setRecords(list);
        objectPage.setCurrent(resultPage.getCurrent());
        objectPage.setTotal(resultPage.getTotal());
        objectPage.setSize(resultPage.getSize());
        objectPage.setPages(resultPage.getPages());

        return objectPage;
    }

    /**
     * 查询表单字段
     *
     * @param dynamicFormPageDTO 查询参数
     * @return 结果
     */
    @Override
    public List<Map<String, Object>> queryDynamicFormColumn(DynamicFormPageDTO dynamicFormPageDTO) {
        // 构建查询条件
        QueryWrapper<DynamicForm> dynamicFormQueryWrapper = queryWrapper(dynamicFormPageDTO);
        // 查询表单
        DynamicForm dynamicForm = this.getOne(dynamicFormQueryWrapper);
        // 解析 extendedColumn 字段
        List<Map<String, Object>> extendedColumn = dynamicForm.getExtendedColumn();

        return extendedColumn;
    }

    /**
     * 查询表单字段
     *
     * @return 结果
     */
    @Override
    public List<DynamicFormColumnVO> queryDynamicFormTable() {
        // 先获取原始的列表数据
        List<DynamicFormColumnVO> dynamicFormColumnList = dynamicFormMapper.queryDynamicFormTable();

        // 本地化处理字段注释
        dynamicFormColumnList = localizeComments(dynamicFormColumnList);

        // 按照表名进行分组，将相同表名的字段信息归为一组
        Map<String, List<DynamicFormColumnVO>> tableNameGroupMap = dynamicFormColumnList.stream()
                .collect(Collectors.groupingBy(DynamicFormColumnVO::getTableName));

        List<DynamicFormColumnVO> tree = new ArrayList<>();
        // 遍历每个表名对应的分组数据，构建树形结构
        for (Map.Entry<String, List<DynamicFormColumnVO>> entry : tableNameGroupMap.entrySet()) {
            DynamicFormColumnVO root = new DynamicFormColumnVO();
            root.setTableName(entry.getKey());
            // 初始化 children 列表
            root.setChildren(new ArrayList<>());

            // 将当前表名对应的所有字段信息作为子节点添加到根节点下
            List<DynamicFormColumnVO> columns = entry.getValue();
            for (DynamicFormColumnVO column : columns) {
                DynamicFormColumnVO newColumn = new DynamicFormColumnVO();
                BeanUtil.copyProperties(column, newColumn);
                root.getChildren().add(newColumn);
            }
            tree.add(root);
        }

        return tree;
    }

    /**
     * 对字段注释进行本地化处理
     *
     * @param originalList 原始字段列表
     * @return 本地化后的字段列表
     */
    private List<DynamicFormColumnVO> localizeComments(List<DynamicFormColumnVO> originalList) {
        // 获取当前请求的语言环境
        Locale currentLocale = LocaleContextHolder.getLocale();

        return originalList.stream()
                .map(column -> {
                    DynamicFormColumnVO localizedColumn = new DynamicFormColumnVO();
                    BeanUtil.copyProperties(column, localizedColumn);

                    // 根据字段信息获取对应的国际化消息
                    String commentKey = String.format("field.%s.%s.comment",
                            column.getTableName(),
                            column.getField());

                    try {
                        String localizedComment = messageSource.getMessage(
                                commentKey,
                                null,
                                column.getComment(), // 如果找不到对应的消息，则使用原始值
                                currentLocale
                        );

                        localizedColumn.setComment(localizedComment);
                    } catch (Exception e) {
                        log.warn("Failed to get localized comment for key: {}", commentKey, e);
                        // 发生错误时使用原始注释
                        localizedColumn.setComment(column.getComment());
                    }

                    return localizedColumn;
                })
                .collect(Collectors.toList());
    }


    /**
     * 根据id查询表单字段
     *
     * @param id id
     * @return 结果
     */
    @Override
    public DynamicFormVO queryDynamicFormById(String id) {
        // 根据id查询表单字段
        DynamicForm dynamicForm = this.getById(id);
        if (EmptyUtil.isNullOrEmpty(dynamicForm)) {
            String message = messageSource.getMessage("application.function.not.exists",
                    null, "应用功能不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        // 将DynamicForm对象转换为DynamicFormVO对象
        DynamicFormVO vo = BeanUtil.toBean(dynamicForm, DynamicFormVO.class);
        vo.setBizTypes(ProjectBusinessEnum.orDefault(dynamicForm.getBizTypes()));
        return vo;
    }
//        DynamicForm dynamicForm= dynamicFormMapper.queryDynamicFormById(id);
//        if (EmptyUtil.isNullOrEmpty(dynamicForm)){
//            throw new BusinessException("应用功能不存在");
//        }
//        return BeanUtil.toBean(dynamicForm, DynamicFormVO.class);
//    }


    @Override
    public List<ApplicationTypeVO> queryDynamicFormApplicationType(ApplicationDTO applicationDTO) {
        // 优先使用 ids 集合；为空时回退到单 id（兼容旧调用的 appId）
        List<Long> applicationIds = applicationDTO.getIds();
        if (EmptyUtil.isNullOrEmpty(applicationIds)) {
            Long singleId = EmptyUtil.isNotNullOrEmpty(applicationDTO.getId())
                    ? applicationDTO.getId()
                    : applicationDTO.getAppId();
            if (EmptyUtil.isNotNullOrEmpty(singleId)) {
                applicationIds = java.util.Collections.singletonList(singleId);
            }
        }
        return dynamicFormMapper.listAppType(applicationIds, applicationDTO.getApplicationStatus());
    }

    @Override
    public DynamicForm getLatestLoginForm(Long applicationManagementId) {
        if (applicationManagementId == null) {
            return null;
        }
        List<DynamicForm> dynamicForms = this.list(new LambdaQueryWrapper<DynamicForm>()
                .eq(DynamicForm::getApplicationManagementId, String.valueOf(applicationManagementId)));
        return pickLatestLoginForm(dynamicForms);
    }

    /**
     * 从应用功能中挑出「登录」业务场景的最新一条（{@code update_time} 最接近当前时间；空置后；同时取 id 最大）。
     * <p>只考虑 script_id 非空的功能；{@code biz_types} 为 NULL/空的历史数据按 {@code DAILY_TASK} 处理，不算登录。
     */
    static DynamicForm pickLatestLoginForm(List<DynamicForm> dynamicForms) {
        if (dynamicForms == null || dynamicForms.isEmpty()) {
            return null;
        }
        return dynamicForms.stream()
                .filter(Objects::nonNull)
                .filter(form -> StrUtil.isNotBlank(form.getScriptId()))
                .filter(form -> ProjectBusinessEnum.orDefault(form.getBizTypes()).contains(ProjectBusinessEnum.LOGIN.name()))
                .max(Comparator.comparing(DynamicForm::getUpdateTime, Comparator.nullsFirst(Comparator.naturalOrder()))
                        .thenComparing(DynamicForm::getId, Comparator.nullsFirst(Comparator.naturalOrder())))
                .orElse(null);
    }
}


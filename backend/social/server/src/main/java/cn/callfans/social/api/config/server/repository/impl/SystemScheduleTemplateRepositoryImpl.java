package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.commons.utils.bean.PropertyUtils;
import cn.callfans.social.api.config.api.enums.PlanScope;
import cn.callfans.commons.enums.ScheduleType;
import cn.callfans.commons.utils.CronUtils;
import cn.callfans.social.api.config.api.dto.plan.PlanUpdDTO;
import cn.callfans.social.api.config.api.repository.SystemScheduleTemplateRepository;
import cn.callfans.social.api.config.api.repository.SystemTaskScheduleRepository;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.entities.*;
import cn.callfans.social.api.config.server.mapper.SystemScheduleTemplateMapper;
import cn.callfans.social.api.config.api.service.IApplicationManagementService;
import cn.callfans.social.api.config.api.service.IDynamicFormService;
import cn.callfans.social.api.config.api.service.ISystemScheduleTemplateService;
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.service.IService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * @描述：计划日程模板服务
 * @創建人： Harman/Kardon
 * @創建時間：2025年03月08日 16:45
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Service
@DS(DB.CS)

public class SystemScheduleTemplateRepositoryImpl extends BaseRepositoryImpl<SystemScheduleTemplate> implements SystemScheduleTemplateRepository {

    @Resource
    private SystemScheduleTemplateMapper templateMapper;
    @Resource
    private ISystemScheduleTemplateService templateService;
    @Resource
    private IDynamicFormService dynamicFormService;
    @Resource
    private IApplicationManagementService applicationManagementService;
    @Resource
    private SystemTaskScheduleRepository scheduleRepository;



    @Override
    public void updateTemplate(SystemPlan plan, List<PlanUpdDTO.UpTaskSchedule> schedules) {
        if (null == schedules || schedules.isEmpty()) return;
//        List<SystemScheduleTemplate> dbs = new ArrayList<>();
        // 校验日程执行时间与日程结束时间
        long count = schedules.stream().filter(schedule -> schedule.getExecutionTime() != null && schedule.getEndTime() != null
                && schedule.getExecutionTime().isAfter(schedule.getEndTime())).count();
        if (count >= 1) throw new BusinessException("日程执行时间不能大于结束时间");
        // 开始处理日程信息
        schedules.forEach(schedule -> {
            String scheduleId = schedule.getScheduleId();
            if (Objects.isNull(scheduleId)) {
                // 新建日程
                schedule.setPlanId(plan.getId().toString());
                SystemScheduleTemplate bean = PropertyUtils.copy(schedule, SystemScheduleTemplate.class);
                bean.setId(IdUtil.getSnowflakeNextId());
                bean.setScheduleName(schedule.getTitle());
                // 生成CRON表达式
                bean.setCronExpr(CronUtils.toCronExpression(bean.getExecutionTime(), schedule.getScheduleType(), bean.getRepeatInterval(), 10, bean.getDelayTimeRange()));
                bean.setProgramId(Long.parseLong(schedule.getProgramId()));
                bean.setTitle(schedule.getTitle());
                bean.setAppId(Long.parseLong(schedule.getAppId()));
                handleTemplateTaskDate(bean, schedule);
                if (PlanScope.PRIVATE.equals(plan.getPlanScope())) {
                    schedule.put("templateId", bean.getId());
                } else {
                    schedule.setScheduleId(bean.getId().toString());
                    schedule.put("templateId", bean.getId());
                }
                this.getService().save(bean);
//                dbs.add(bean);
            } else {
                // 更新日程模板
                SystemScheduleTemplate template = templateMapper.selectById(scheduleId);
                if (Objects.isNull(template)) { throw new BusinessException("模板不存在"); }
                SystemScheduleTemplate newTemplate = PropertyUtils.copy(schedule, SystemScheduleTemplate.class);
                newTemplate.setId(template.getId());
                newTemplate.setScheduleType(schedule.getScheduleType().name());
                schedule.put("templateId", template.getId());
                // 更新日程时间需要重新计算下次执行时间
                if (schedule.getScheduleType().equals(ScheduleType.SINGLE)){
                    newTemplate.setEndTime(null);
                    this.getMapper().update(Wrappers.lambdaUpdate(SystemScheduleTemplate.class).set(SystemScheduleTemplate::getEndTime, null).eq(SystemScheduleTemplate::getId, template.getId()));
                }
                // 变更CRON表达式
                newTemplate.setCronExpr(CronUtils.toCronExpression(newTemplate.getExecutionTime(), schedule.getScheduleType(), newTemplate.getRepeatInterval(), 10, template.getDelayTimeRange()));
                handleTemplateTaskDate(newTemplate, schedule);
                this.getService().updateById(newTemplate);
//                dbs.add(newTemplate);
            }
        });

//        this.getService().saveOrUpdateBatch(dbs);
    }


    @Override
    public void deleteBatchTaskSchedule(List<String> scheduleIds) {
        if (null == scheduleIds || scheduleIds.isEmpty()) return;
        this.getMapper().deleteBatchIds(scheduleIds);
    }

    /**
     * 处理模板中任务信息
     * @param template
     * @param schedule
     */
    private void handleTemplateTaskDate(SystemScheduleTemplate template, PlanUpdDTO.UpTaskSchedule schedule) {
        // 解析json字段
        DynamicForm dynamicForm = dynamicFormService.getById(schedule.getProgramId());
        if (ObjectUtil.isEmpty(dynamicForm)){
            return;
        }
        List<Map<String, Object>> form = dynamicForm.getForm();

        // 创建一个 Map 来存储 prop 和 value
        Map<String, Object> dataMap = new LinkedHashMap<>();
        if (Objects.nonNull(schedule.get("formTemplateId"))) {
            dataMap.put("formTemplateId", schedule.get("formTemplateId"));
        }
        JSONArray jsonArray = JSONUtil.parseArray(form);
        jsonArray.forEach(item -> {
            JSONObject entries = JSONUtil.parseObj(item);
            String prop = entries.getStr("prop");
            Object value = schedule.get(prop);
            // 将 prop 和 value 封装成 Map
            dataMap.put(prop, value);

            // 获取 mode 类型，优先从 taskDTO 获取，其次从 entries 获取
            String mode = String.valueOf(schedule.getOrDefault(prop + "_mode", entries.getStr("mode")));
            if (StrUtil.isNotBlank(mode) && !"null".equals(mode) && !"fixed".equals(mode)) {
                // 保存 mode
                dataMap.put(prop + "_mode", mode);

                // 根据不同模式保存对应参数
                if ("range".equals(mode)) {
                    Object min = schedule.containsKey(prop + "_min") ? schedule.get(prop + "_min") : entries.get("min");
                    Object max = schedule.containsKey(prop + "_max") ? schedule.get(prop + "_max") : entries.get("max");
                    if (min != null) dataMap.put(prop + "_min", min);
                    if (max != null) dataMap.put(prop + "_max", max);
                } else if ("increment".equals(mode)) {
                    Object initial = schedule.containsKey(prop + "_initial") ? schedule.get(prop + "_initial") : entries.get("initialValue");
                    Object step = schedule.containsKey(prop + "_step") ? schedule.get(prop + "_step") : entries.get("step");
                    if (initial != null) dataMap.put(prop + "_initial", initial);
                    if (step != null) dataMap.put(prop + "_step", step);
                }
            }
        });
        if (!dataMap.isEmpty()) {
            template.setTaskData(dataMap);
        }
        ApplicationManagement applicationManagement = applicationManagementService.getById(schedule.getAppId());
        template.setTaskType(applicationManagement.getApplicationName().toLowerCase() + dynamicForm.getProgramName());
        template.setAppName(applicationManagement.getApplicationName());
    }

    @Override
    public BaseMapper<SystemScheduleTemplate> getMapper() {
        return this.templateMapper;
    }

    @Override
    public IService<SystemScheduleTemplate> getService() {
        return this.templateService;
    }
}

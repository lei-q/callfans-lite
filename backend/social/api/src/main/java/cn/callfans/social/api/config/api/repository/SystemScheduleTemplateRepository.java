package cn.callfans.social.api.config.api.repository;

import cn.callfans.social.api.config.api.dto.plan.PlanUpdDTO;
import cn.callfans.social.api.config.api.entities.SystemPlan;
import cn.callfans.social.api.config.api.entities.SystemScheduleTemplate;

import java.util.List;

public interface SystemScheduleTemplateRepository extends BaseRepository<SystemScheduleTemplate> {


    /**
     * 新建或编辑日程模板
     * @param plan
     * @param schedules
     */
    void updateTemplate(SystemPlan plan, List<PlanUpdDTO.UpTaskSchedule> schedules);

    /**
     * 根据日程编号集合批量删除日程信息
     * @param scheduleIds
     */
    void deleteBatchTaskSchedule(List<String> scheduleIds);
}

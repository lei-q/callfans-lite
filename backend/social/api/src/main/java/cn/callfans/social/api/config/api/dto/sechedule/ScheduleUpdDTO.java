package cn.callfans.social.api.config.api.dto.sechedule;

import cn.callfans.commons.core.domain.BaseDO;
import cn.callfans.social.api.config.api.dto.plan.PlanUpdDTO;
import lombok.*;
import lombok.experimental.Accessors;

import java.util.List;

/**
 * @描述：更新账号下作业计划入参
 * @創建人： Harman/Kardon
 * @創建時間：2024年11月08日 16:03
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@Accessors(chain = true)
@AllArgsConstructor
@NoArgsConstructor
@Builder
@EqualsAndHashCode(callSuper = true)
public class ScheduleUpdDTO extends BaseDO {

    /**
     * 账号编号
     */
    private String accountId;
    /**
     * 账号下创建日程绑定
     */
    private List<String> accIds;
    /**
     * 日程信息
     */
    private PlanUpdDTO.UpTaskSchedule taskSchedule;
}

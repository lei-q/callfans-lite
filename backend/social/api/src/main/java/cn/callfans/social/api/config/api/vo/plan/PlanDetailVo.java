package cn.callfans.social.api.config.api.vo.plan;

import cn.callfans.commons.core.domain.BaseDO;
import cn.callfans.social.api.config.api.enums.PlanScope;
import cn.callfans.social.api.config.api.enums.PlanState;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.*;

import java.util.Date;
import java.util.List;

/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2024年11月11日 10:49
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@EqualsAndHashCode(callSuper = false)
public class PlanDetailVo extends BaseDO {

    /**
     * 计划编号
     */
    private String id;
    /**
     * 计划名称
     */
    private String planName;
    /**
     * 作用域
     */
    private PlanScope planScope;
    /**
     * 计划状态
     */
    private PlanState planState;
    /**
     * 创建时间
     */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date createTime;

    /**
     * 计划下日程任务
     */
    private List<PlanScheduleVo> planSchedules;
}

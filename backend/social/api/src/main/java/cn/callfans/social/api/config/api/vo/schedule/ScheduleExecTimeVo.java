package cn.callfans.social.api.config.api.vo.schedule;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * @描述：计算日程全部的执行时间及执行结束时间
 * @創建人： Harman/Kardon
 * @創建時間：2025年04月21日 14:10
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class ScheduleExecTimeVo extends BaseDO {

    /**
     * 执行开始时间
     */
    private LocalDateTime execTime;

    /**
     * 执行结束时间
     */
    private LocalDateTime execEndTime;
}

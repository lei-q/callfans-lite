package cn.callfans.social.api.config.api.dto.sechedule;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

import java.util.List;

/**
 * @描述：删除日程
 * @創建人： Harman/Kardon
 * @創建時間：2025年03月10日 14:05
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@Accessors(chain = true)
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
public class ScheduleDelDTO extends BaseDO {

    /**
     * 计划编号集合
     */
    private List<String> scheduleIds;
}

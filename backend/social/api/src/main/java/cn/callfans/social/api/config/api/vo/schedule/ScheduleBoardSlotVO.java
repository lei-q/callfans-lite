package cn.callfans.social.api.config.api.vo.schedule;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.util.Date;

/**
 * 日程看板板卡的单个时间格负载。
 * <p>时间格按 {@code slotMinutes} 对齐（默认 10 分钟）；槽位按"日程期次在该格内实际占用"统计：
 * 循环日程会展开成窗口内每一次执行，持续时长跨格的期次会被它覆盖到的每个时间格各计一次。
 * 因此 {@code slotStart} 一定落在查询窗口内，前端可直接按它定位周视图的时间行上色。
 *
 * @author everyBody
 */
@Data
public class ScheduleBoardSlotVO {

    /**
     * 时间格开始时间（带时区偏移，如 {@code 2026-11-25T09:20:00+08:00}）
     */
    @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss", timezone = "GMT+8")
    private Date slotStart;

    /**
     * 时间格结束时间 = {@code slotStart + slotMinutes}
     */
    @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss", timezone = "GMT+8")
    private Date slotEnd;

    /**
     * 该时间格内该板卡被占用的任务数（跨格的持续任务在覆盖到的每格各计一次）
     */
    private Integer taskCount;

    /**
     * 颜色等级：0～limit
     */
    private Integer level;

    /**
     * 该时间格是否超过单板卡上限
     */
    private Boolean exceeded;
}

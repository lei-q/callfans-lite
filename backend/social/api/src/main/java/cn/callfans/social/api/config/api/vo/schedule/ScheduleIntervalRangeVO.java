package cn.callfans.social.api.config.api.vo.schedule;

import lombok.Data;

/**
 * 批量操作日程 - 间隔上下限计算结果 VO。
 * <p>
 * 口径与批量保存日程时的参数校验一致：
 * <ul>
 *     <li>最小间隔固定为 5 分钟</li>
 *     <li>最大间隔 = 窗口总分钟数 / 执行次数（向下取整）</li>
 * </ul>
 *
 * @author lijingao
 */
@Data
public class ScheduleIntervalRangeVO {

    /**
     * 窗口总分钟数
     */
    private Long windowMinutes;

    /**
     * 执行次数（回显）
     */
    private Integer executeCount;

    /**
     * 最小间隔（分钟）
     */
    private Integer minInterval;

    /**
     * 最大间隔（分钟）
     */
    private Integer maxInterval;
}

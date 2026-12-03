package cn.callfans.social.api.config.api.vo.dispatch;

import lombok.Data;

import java.util.List;

@Data
public class DataStatisticsVO {
    /**
     * 数据源
     */
    private List<MetricItemVO> metrics;

    /** 最近未来阶梯目标值（R12）；无未来阶梯为 null。 */
    private Integer nextWaterLevelTarget;

    /** 最近未来阶梯时间，格式 yyyy-MM-dd HH:mm:ss（R12）；无为 null。 */
    private String nextWaterLevelTime;
}

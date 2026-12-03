package cn.callfans.social.api.config.api.vo.datacenter;

import lombok.Data;

/**
 * 测点聚合结果(per account_id)
 * <p>
 * 替代原 selectAccountDataPage SQL 中 mpd_agg 派生表。
 * 业务:active 测点全量求和,posts/comments/flowing 取最大日期的当天值。
 * </p>
 *
 * @author lay
 */
@Data
public class MeasurePointAggregateVO {

    /**
     * 账号 ID
     */
    private String accountId;

    /**
     * 活跃时长(分钟)
     */
    private Long actives;

    /**
     * 累计发帖
     */
    private Integer posts;

    /**
     * 累计评论
     */
    private Integer comments;

    /**
     * 累计关注
     */
    private Integer flowing;
}

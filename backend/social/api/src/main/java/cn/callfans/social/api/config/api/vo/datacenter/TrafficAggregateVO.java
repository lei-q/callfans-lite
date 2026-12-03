package cn.callfans.social.api.config.api.vo.datacenter;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 流量分析聚合结果(per account_id)
 * <p>
 * 替代原 selectAccountDataPage SQL 中 ocr_agg 派生表。
 * 由 DataCenterOverviewMapper.aggregateTraffic 返回。
 * </p>
 *
 * @author lay
 */
@Data
public class TrafficAggregateVO {

    /**
     * 账号 ID
     */
    private String accountId;

    /**
     * 总互动量 = SUM(likes + collects + comments + shares)
     */
    private Long interactions;

    /**
     * 总播放量 = SUM(view_count)
     */
    private Long totalViews;

    /**
     * 平均封面点击率 = SUM(click_rate) / COUNT(DISTINCT url)
     */
    private String clickRate;

    /**
     * 平均播放时长 = SUM(avg_watch_duration) / COUNT(DISTINCT url)
     */
    private String avgWatchDuration;

    /**
     * 完播率 = SUM(completion_rate) / COUNT(DISTINCT url)
     */
    private String completeRate;

    /**
     * 作品数 = COUNT(DISTINCT url)
     */
    private Integer totalPosts;

    /**
     * 最近采集时间
     */
    private LocalDateTime maxCollectionTime;

    /**
     * 互动率 = interactions / total_views * 100,保留 2 位小数(对应原 SQL 的 interactionRate 计算)。
     */
    private String interactionRate;

    /**
     * 累计评论数 = SUM(comment_count)
     */
    private Long totalComments;

    /**
     * 累计点赞数 = SUM(like_count)
     */
    private Long totalLikes;

    /**
     * 累计收藏数 = SUM(favorite_count)
     */
    private Long totalCollects;
}

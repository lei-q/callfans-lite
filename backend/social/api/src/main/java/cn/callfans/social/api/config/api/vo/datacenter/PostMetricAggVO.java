package cn.callfans.social.api.config.api.vo.datacenter;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * social_post_metrics 按账号聚合的原始结果（SQL 端 SUM/COUNT/AVG 的返回行）。
 * <p>
 * 账号页的流量分析（{@link TrafficAggregateVO}）与测点（{@link MeasurePointAggregateVO}）都由它派生，
 * 一次 GROUP BY 查询即可得到，不再把帖子行拉进 Java。
 * </p>
 */
@Data
public class PostMetricAggVO {
    private String accountId;
    /** 作品数 = COUNT(*) */
    private Long totalPosts;
    /** SUM(点赞+收藏+评论+分享)，各列截断取整 */
    private Long interactions;
    /** SUM(view_count) */
    private Long totalViews;
    /** SUM(comment_count) */
    private Long totalComments;
    /** 累计点赞 = SUM(like_count) */
    private Long totalLikes;
    /** 累计收藏 = SUM(favorite_count) */
    private Long totalCollects;
    /** SUM(followers_gained) */
    private Long followersGained;
    /** AVG(click_rate)，NULL 当 0 */
    private Double avgClickRate;
    /** AVG(avg_watch_duration)，NULL 当 0 */
    private Double avgWatchDuration;
    /** AVG(completion_rate)，NULL 当 0 */
    private Double avgCompletionRate;
    /** MAX(updated_at) */
    private LocalDateTime maxCollectionTime;
}

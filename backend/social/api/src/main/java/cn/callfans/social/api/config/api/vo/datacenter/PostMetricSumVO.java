package cn.callfans.social.api.config.api.vo.datacenter;

import lombok.Data;

/**
 * social_post_metrics 整体求和结果（热帖页 / 其他数据页“总计”）。
 */
@Data
public class PostMetricSumVO {
    private Long postCount;
    private Double exposures;
    private Double views;
    private Double likes;
    private Double comments;
    private Double collects;
    private Double shares;
    private Double followersGained;
    private Long interactions;
}

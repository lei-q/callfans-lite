package cn.callfans.social.api.config.api.vo.Points;

import lombok.Data;

@Data
public class AccountsTotalDataVO{


    /**
     * 总账号数
     */
    private String totalAccounts;

    /**
     * 总发帖数
     */
    private String totalPosts;

    /**
     * 总笔记数
     */
    private String totalNotes;

    /**
     * 总关注数
     */
    private String totalFollowers;

    /**
     * 总粉丝数
     */
    private String totalFans;

    /**
     * 总涨粉数
     */
    private String totalFansIncrement;

    /**
     * 总获赞与收藏数
     */
    private String totalLikesAndCollect;

    /**
     * 总互动量数
     */
    private String totalInteractions;

    /**
     * 总活跃时长
     */
    private String totalActives;

    /**
     * 累计发帖数
     */
    private String totalPostsIncrement;

    /**
     * 累计评论数
     */
    private String totalCommentsIncrement;

    /**
     * 累计关注数
     */
    private String totalFollowersIncrement;

    /**
     * 平台累计发帖数
     */
    private String totalPlatformPosts;

    /**
     * 观看数
     */
    private String totalViews;

    /**
     * 总点赞数
     */
    private String totalLikes;

    /**
     * 总评论数
     */
    private String totalComments;

    /**
     * 总收藏数
     */
    private String totalCollects;

    /**
     * 总点分享数
     */
    private String totalShares;

    /**
     * 总曝光数
     */
    private String totalExposures;

}

package cn.callfans.social.api.config.api.vo;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.Data;

@Data
public class AccountUserInfoDataVO extends BaseDO {
    /**
     * 粉丝总数
     */
    private Integer totalFans;

    /**
     * 帖子总数
     */
    private Integer totalPost;

    /**
     * 关注总数
     */
    private Integer totalFollows;

    /**
     * 评论总数
     */
    private Integer totalComments;

    /**
     * 活跃时间
     */
    private Integer totalActiveTime;

    /**
     * 点赞总数
     */
    private Integer totalLikes;

    /**
     * 视频播放总数
     */
    private Integer totalVideoViewing;

    /**
     * 分享总数
     */
    private Integer totalShare;

    /**
     * 视频发布总数
     */
    private Integer totalVideoPosted;

    /**
     * 视频观看总数
     */
    private Integer totalVideoViews;

    /**
     * 转推总数
     */
    private Integer  totalRetweets;

    /**
     * 推文总数
     */
    private Integer totalTweets;

    /**
     * 访问总数
     */
    private Integer totalVisits;

    /**
     * 好友总数
     */
    private Integer totalFriends;

    /**
     * 总观看时长
     */
    private Integer totalViewingTimes;

    /**
     * 关注者数量
     */
    private Integer totalFollowerNumbers;

}

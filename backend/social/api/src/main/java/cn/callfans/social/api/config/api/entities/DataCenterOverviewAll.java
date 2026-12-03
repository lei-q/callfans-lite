package cn.callfans.social.api.config.api.entities;

import lombok.Data;

@Data
public class DataCenterOverviewAll {

    /**
     * 账号
     */
    private String accountId;

    /**
     * 昵称
     */
    private String nickName;

    /**
     * 分组
     */
    private String suiteName;

    /**
     * 设备号
     */
    private String deviceNum;

    /**
     * 状态
     */
    private String status;

    /**
     * 备注
     */
    private String remark;

    /**
     * 总发帖数
     */
    private String totalPosts;

    /**
     * 关注数
     */
    private String followers;

    /**
     * 粉丝数
     */
    private String fans;

    /**
     * 粉丝增量
     */
    private String followersGained;

    /**
     * 获赞与收藏
     */
    private String likeAndCollect;

    /**
     * 总互动量
     */
    private String interactions;

    /**
     * 互动率
     */
    private String interactionRate;

    /**
     * 封面点击率
     */
    private String clickRate;

    /**
     * 平均播放时长
     */
    private String avgWatchDuration;

    /**
     * 完播率
     */
    private String completionRate;

    /**
     * 活跃时长/分
     */
    private String actives;

    /**
     * 累计发帖
     */
    private String posts;

    /**
     * 累计评论
     */
    private String comments;

    /**
     * 累计关注
     */
    private String flowing;
}

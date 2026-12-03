package cn.callfans.social.api.config.api.vo.Points;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;
@Data
@Builder
public class AccountOtherDataVO {

    /**
     * 设备号
     */
    private String deviceNum;

    /**
     * 备注
     */
    private String remark;

    /**
     * 发布日期
     */
    private LocalDateTime publishTime;

    /**
     * 标题
     */
    private String title;

    /**
     * 正文内容
     */
    private String workText;

    /**
     * 作品链接
     */
    private String workUrl;

    /**
     * 类型
     */
    private String type;

    /**
     * 更新时间
     */
    private LocalDateTime updateTime;

    /**
     * 曝光数
     */
    private String exposures;

    /**
     * 观看数
     */
    private String views;

    /**
     * 点赞数
     */
    private String likes;

    /**
     * 评论数
     */
    private String comments;

    /**
     * 收藏数
     */
    private String collects;

    /**
     * 分享数
     */
    private String shares;

    /**
     * 涨粉数
     */
    private String fansIncrements;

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
     * 首页推荐
     */
    private String sourceHomepage;

    /**
     * 权重分数
     */
    private String weightScore;
}

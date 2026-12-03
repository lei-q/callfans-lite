package cn.callfans.social.api.config.api.vo.Points;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Builder
public class AccountHotPostDataVO {

    /**
     * id
     */
    private String id;

    /**
     * 设备编号
     */
    private String deviceIp;

    /**
     * 状态
     */
    private String deviceStatus;


    /**
     * 备注
     */
    private String remark;

    /**
     * 昵称
     */
    private String nickName;

    /**
     * 发布时间
     */
    private LocalDateTime publishTime;


    /**
     * 作品标题
     */
    private String title;

    /**
     * 作品标签
     */
    private String workTag;


    /**
     * 作品链接
     */
    private String workUrl;

    /**
     * 类型
     */
    private String workType;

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
    private String completeRate;

    /**
     * 活首页推荐
     */
    private String sourceHomepage;

    /**
     * 权重分数
     */
    private String weightScore;

    /**
     * 是否锁定
     */
    private Boolean locked;

    /**
     * 设备id
     */
    private String deviceId;

    /**
     * 设备序号
     */
    private String deviceIdx;

    /**
     * 设备号
     */
    private String deviceNum;

    /**
     * 设备别名
     */
    private String deviceAliases;

    /**
     * 连接 ip
     */
    private String connIp;

    /**
     * 连接端口
     */
    private String connPort;

    /**
     * 账号id
     */
    private String accountId;
}

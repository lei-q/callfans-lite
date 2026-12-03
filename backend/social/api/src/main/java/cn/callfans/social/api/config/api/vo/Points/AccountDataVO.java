package cn.callfans.social.api.config.api.vo.Points;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class AccountDataVO {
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
     * 群组数
     */
    private Integer groupNum;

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

    /**
     * 是否锁定
     */
    private Boolean locked;

    /**
     * 设备 id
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
}

package cn.callfans.social.api.config.api.entities;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 平台XHS数据概览_流量分析表实体类
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@TableName("social_s_xhs_data_overview_traffic_analysis")
public class DataOverviewTrafficAnalysis {
    /**
     * 自增ID 主键，非空
     */
    private String id;
    /**
     * 设备IP
     */
    private String deviceIp;
    /**
     * 平台账号
     */
    private String accountId;
    /**
     * 小红书appid
     */
    private String sourceType;
    /**
     * 小红书作品链接（短链）
     */
    private String url;
    /**
     * 作品标题
     */
    private String title;
    /**
     * 内容类型（图文、视频）
     */
    private String type;
    /**
     * 完播率（视频才有）
     */
    private String completionRate;
    /**
     * 曝光数
     */
    private String exposureCount;
    /**
     * 观看数
     */
    private String viewCount;
    /**
     * 点击率
     */
    private String clickRate;
    /**
     * 平均观看时长
     */
    private String avgWatchDuration;
    /**
     * 涨粉数
     */
    private String followersGained;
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
     * 弹幕数（视频才有）
     */
    private String bullet;
    /**
     * 观看来源-首页推荐
     */
    private String sourceHomepage;
    /**
     * 观看来源-搜索
     */
    private String sourceSearch;
    /**
     * 观看来源-视频推荐（视频才有）
     */
    private String sourceVideo;
    /**
     * 观看来源-关注页面
     */
    private String sourceFollow;
    /**
     * 观看来源-其他来源
     */
    private String sourceOther;
    /**
     * 观看转化率
     */
    private String conversionRate;
    /**
     * 观看互动率
     */
    private String interactionRate;
    /**
     * 占总曝光
     */
    private String exposureRatio;
    /**
     * 占总观看
     */
    private String viewRatio;

    /**
     * 观看来源 - 个人主页
     */
    private String sourceUserHomepage;

    /**
     * 2秒退出率
     */
    @TableField(value = "exit_rate_2s")
    private String exitRate2s;

    /**
     * 帖子备注
     */
    private String postRemark;

    /**
     * 采集时间
     */
    @TableField(value = "collection_time")
    private LocalDateTime collectionTime;
}
package cn.callfans.social.api.config.api.entities;

import com.alibaba.excel.annotation.ExcelProperty;
import lombok.Data;

import java.time.LocalDateTime;

@Data
public class AccountsOtherDataExport {
    /**
     * 设备编号
     */
    @ExcelProperty(value = "设备号", index = 0)
    private String deviceIp;

    /**
     * 备注
     */
    @ExcelProperty(value = "备注", index = 1)
    private String remark;

    /**
     * 发布时间
     */
    @ExcelProperty(value = "发布时间", index = 2)
    private LocalDateTime publishTime;

    /**
     * 作品标题
     */
    @ExcelProperty(value = "作品标题", index = 3)
    private String title;

    /**
     * 作品标签
     */
    @ExcelProperty(value = "作品标签", index = 4)
    private String workTag;

    /**
     * 作品链接
     */
    @ExcelProperty(value = "作品链接", index = 5)
    private String workUrl;

    /**
     * 类型
     */
    @ExcelProperty(value = "类型", index = 6)
    private String workType;

    /**
     * 更新时间
     */
    @ExcelProperty(value = "更新时间", index = 7)
    private LocalDateTime updateTime;


    /**
     * 曝光数
     */
    @ExcelProperty(value = "曝光数", index = 8)
    private String exposures;


    /**
     * 观看数
     */
    @ExcelProperty(value = "观看数", index = 9)
    private String views;

    /**
     * 点赞数
     */
    @ExcelProperty(value = "点赞数", index = 10)
    private String likes;

    /**
     * 评论数
     */
    @ExcelProperty(value = "评论数", index = 11)
    private String comments;

    /**
     * 收藏数
     */
    @ExcelProperty(value = "收藏数", index = 12)
    private String collects;

    /**
     * 分享数
     */
    @ExcelProperty(value = "分享数", index = 13)
    private String shares;

    /**
     * 涨粉数
     */
    @ExcelProperty(value = "涨粉数", index = 14)
    private String fansIncrements;

    /**
     * 总互动量
     */
    @ExcelProperty(value = "总互动量", index = 15)
    private String interactions;

    /**
     * 互动率
     */
    @ExcelProperty(value = "互动率", index = 16)
    private String interactionRate;

    /**
     * 封面点击率
     */
    @ExcelProperty(value = "封面点击率", index = 17)
    private String clickRate;

    /**
     * 平均播放时长
     */
    @ExcelProperty(value = "平均播放时长", index = 18)
    private String avgWatchDuration;

    /**
     * 完播率
     */
    @ExcelProperty(value = "完播率", index = 19)
    private String completeRate;

    /**
     * 首页推荐
     */
    @ExcelProperty(value = "首页推荐", index = 20)
    private String sourceHomepage;

    /**
     * 权重分数
     */
    @ExcelProperty(value = "权重分数", index = 21)
    private String weightScore;
}

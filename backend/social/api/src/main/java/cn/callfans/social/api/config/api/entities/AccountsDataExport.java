package cn.callfans.social.api.config.api.entities;

import com.alibaba.excel.annotation.ExcelProperty;
import lombok.Data;

@Data
public class AccountsDataExport {
    /**
     * 账号
     */
    @ExcelProperty("账号")
    private String accountId;

    /**
     * 昵称
     */
    @ExcelProperty("昵称")
    private String nickName;

    /**
     * 分组
     */
    @ExcelProperty("分组")
    private String suiteName;

    /**
     * 设备号
     */
    @ExcelProperty("设备号")
    private String deviceIp;

    /**
     * 状态
     */
    @ExcelProperty("状态")
    private String deviceStatus;

    /**
     * 备注
     */
    @ExcelProperty("备注")
    private String remark;

    /**
     * 总发帖数
     */
    @ExcelProperty("总发帖数")
    private String totalPosts;

    /**
     * 关注数
     */
    @ExcelProperty("关注数")
    private String followers;

    /**
     * 粉丝数
     */
    @ExcelProperty("粉丝数")
    private String fans;

    /**
     * 粉丝增量
     */
    @ExcelProperty("粉丝增量")
    private String followersGained;

    /**
     * 获赞与收藏
     */
    @ExcelProperty("获赞与收藏")
    private String likeAndCollect;

    /**
     * 群组数
     */
    @ExcelProperty("群组数")
    private Integer groupNum;

    /**
     * 总互动量
     */
    @ExcelProperty("总互动量")
    private String interactions;

    /**
     * 互动率
     */
    @ExcelProperty("互动率%")
    private String interactionRate;

    /**
     * 封面点击率
     */
    @ExcelProperty("封面点击率%")
    private String clickRate;

    /**
     * 平均播放时长
     */
    @ExcelProperty("平均播放时长/s")
    private String avgWatchDuration;

    /**
     * 完播率
     */
    @ExcelProperty("完播率%")
    private String completeRate;

    /**
     * 活跃时长/分
     */
    @ExcelProperty("活跃时长/分")
    private String actives;

    /**
     * 累计发帖
     */
    @ExcelProperty("累计发帖")
    private String posts;
}

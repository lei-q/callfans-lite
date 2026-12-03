package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 账号活跃度实体
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@TableName("social_account_active")
public class AccountActive extends BaseProfile {

    /**
     * 自增主键
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    /**
     * 累计粉丝数量
     */
    private Integer totalFans;
    /**
     * 累计发帖数量
     */
    private Integer totalPost;
    /**
     * 累计关注数量
     */
    private Integer totalFollowers;
    /**
     * 累计评论数量
     */
    private Integer totalComments;
    /**
     * 累计活跃时长（分钟）
     */
    private Float totalActiveTime;
    /**
     * 累计点赞数量
     */
    private Integer totalLikes;
    /**
     * 累计视频观看数量
     */
    private Integer totalVideoViewing;
    /**
     * 累计分享数量
     */
    private Integer totalShare;
    /**
     * 账号活跃日期
     */
    private String accountDate;
    /**
     * 账号id
     */
    private String accountId;

}
package cn.callfans.social.api.config.api.vo;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.Data;

@Data
public class AccountActiveVO extends BaseDO {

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
    private Integer totalFollows;
    /**
     * 累计评论数量
     */
    private Integer totalComments;
    /**
     * 累计活跃时长（分钟）
     */
    private Integer totalActiveTime;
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
}

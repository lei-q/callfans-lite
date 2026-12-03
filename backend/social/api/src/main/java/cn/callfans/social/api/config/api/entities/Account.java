package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.enums.LoginStatusEnum;
import cn.callfans.commons.core.domain.BaseProfile;
import com.alibaba.excel.util.StringUtils;
import com.baomidou.mybatisplus.annotation.*;
import lombok.*;
import lombok.experimental.Accessors;

import java.time.LocalDateTime;

/**
 * <p>
 * 应用账号表
 * </p>
 *
 * @author lay
 * @since 2024-05-08
 */
@Data
@Accessors(chain = true)
@AllArgsConstructor
@NoArgsConstructor
@Builder
@EqualsAndHashCode(callSuper = false)
@TableName("social_account")
public class Account extends BaseProfile {

    private static final long serialVersionUID = 1L;

    /**
     * 账号主键
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 账号统计备注
     */
    private String statisticsRemark;

    /**
     * 账号
     */
    @TableField(whereStrategy = FieldStrategy.NOT_EMPTY)
    private String appAccount;

    /**
     * 用户昵称
     */
    private String nickName;

    /**
     * 账号密码
     */
    private String accountPasswd;
    /**
     * 所属应用编号
     */
    private Long appId;
    /**
     * 应用名称（FB\TW\YT）
     */
    private String appName;

    /**
     * 邮箱地址
     */
    private String emailAddr;

    /**
     * 邮箱密码
     */
    private String emailPasswd;

    /**
     * 安全邮箱地址
     */
    private String safeEmailAddr;

    /**
     * 安全邮箱密码
     */
    private String safeEmailPasswd;

    /**
     * 头像
     */
    private String avatar;

    /**
     * 二次验证
     */
    private String twiceCheck;

    /**
     * 登录状态；LOGINED(已登录) NOT_LOGIN(未登录) LOGIN_FAILED(登录失败) BE_LOGIN(登录中)
     */
    private LoginStatusEnum loginStatus;

    /**
     * 登录时间
     */
    private LocalDateTime loginTime;

    /**
     * 设备编号
     */
    private String deviceId;
    /**
     * 设备IP
     */
    private String deviceIp;
    /**
     * 服务器编号
     */
    private String armId;
    /**
     * 节点编号
     */
    private String nodeId;

    /**
     * 設備端口號
     */
    private String devicePort;

    /**
     * 代理ip
     */
    private String proxyIp;

    /**
     * 登录失败原因
     */
    private String failedReason;

    /**
     * RPA登录任务编号
     */
    private String jobId;
    /**
     * 设备序号
     */
    private String deviceIdx;
    /**
     * 设备别名
     */
    private String deviceAliases;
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

    /**
     * 风险等级
     */
    private String riskLevel;

    /**
     * 备注
     */
    private String remark;

    /**
     * 是否锁定
     */
    private Boolean isLock;

    /**
     * 采集开关
     */
    private Boolean collectionSwitch;
    /**
     * 验证连接
     */
    private String verifiedLink;
    /**
     * key
     */
    private String verifiedKey;
    /**
     * 区域
     */
    private String area;

    public void setTwiceCheck(String twiceCheck) {
        if (StringUtils.isNotBlank(twiceCheck)){
            this.twiceCheck = twiceCheck.replaceAll("\\s+", "");
        }
    }
}

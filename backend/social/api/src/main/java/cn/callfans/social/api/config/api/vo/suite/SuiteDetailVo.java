package cn.callfans.social.api.config.api.vo.suite;

import cn.callfans.social.api.config.api.dataobject.BaseDTO;
import cn.callfans.social.api.config.api.enums.LoginStatusEnum;
import cn.callfans.social.api.config.api.entities.AccountSuiteOrg;
import cn.callfans.social.api.config.api.entities.MobileSuiteOrg;
import lombok.*;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 获取分组详情信息
 * @創建人： Harman/Kardon
 * @創建時間：2024年08月07日 10:34
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
public class SuiteDetailVo extends BaseDTO<MobileSuiteVO> {

    /**
     * 分组编号
     */
    private String suiteId;
    /**
     * 分组名称
     */
    private String suiteName;
    /**
     * 分组详情
     */
    private String suiteDesc;
    /**
     * 分组类型
     */
    private String suiteType;
    /**
     * 分组下关联设备
     */
    private List<SuiteOrg> suiteOrgs;
    /**
     * 分组下关联账号
     */
    private List<SuiteAccOrg> suiteAccOrgs;

    @Override
    public MobileSuiteVO toEntity() {
        return super.convert2entity(this, MobileSuiteVO.class);
    }

    @Data
    @Builder
    @EqualsAndHashCode(callSuper = true)
    public static class SuiteOrg extends BaseDTO<MobileSuiteOrg> {
        /**
         * 分组关联ID
         */
        private String id;

        /**
         * 设备主键ID
         */
        private String deviceId;

        /**
         * 设备IP
         */
        private String deviceIp;
        /**
         * 手机品牌
         */
        private String deviceCategory;
        /**
         * 手机品牌（中文）
         */
        private String deviceCategoryName;
        /**
         * 设备状态
         */
        private String deviceStatus;
        /**
         * 设备状态（中文）
         */
        private String deviceStatusName;
        /**
         * 设备序号-组合
         */
        private String deviceIdx;
        /**
         * 设备别名
         */
        private String deviceAliases;

        /**
         * 排序
         */
        private Integer sortOrder;

        @Override
        public MobileSuiteOrg toEntity() {
            return super.convert2entity(this, MobileSuiteOrg.class);
        }
    }


    @Data
    @Builder
    @EqualsAndHashCode(callSuper = true)
    public static class SuiteAccOrg extends BaseDTO<AccountSuiteOrg> {
        /**
         * 分组关联ID
         */
        private String id;
        /**
         * 账号ID
         */
        private String accId;
        /**
         * 账号
         */
        private String appAccount;
        /**
         * 应用编号
         */
        private String appId;
        /**
         * 应用名称
         */
        private String appName;

        /**
         * 用户昵称
         */
        private String nickName;

        /**
         * 账号密码
         */
        private String accountPasswd;

        /**
         * 邮箱地址
         */
        private String emailAddr;

        /**
         * 邮箱密码
         */
        private String emailPasswd;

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

        @Override
        public AccountSuiteOrg toEntity() {
            return super.convert2entity(this, AccountSuiteOrg.class);
        }
    }
}

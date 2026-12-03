package cn.callfans.social.api.config.api.vo;

import cn.callfans.social.api.config.api.dataobject.BaseDTO;
import cn.callfans.social.api.config.api.entities.AccountTag;
import cn.callfans.social.api.config.api.enums.LoginStatusEnum;
import cn.callfans.social.api.config.api.entities.Account;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.Date;
import java.util.List;

/**
 * @author lay
 */
@Data
public class AccountVO extends BaseDTO<Account> {
    private static final long serialVersionUID = 1L;
    /**
     * 账号主键
     */
    private String id;
    /**
     * 用户昵称
     */
    private String nickName;
    /**
     * 账号
     */
    private String appAccount;

    /**
     * 账号密码
     */
    private String accountPasswd;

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
     * 登录状态
     */
    private LoginStatusEnum loginStatus;

    /**
     * 二次验证
     */
    private String twiceCheck;

    /**
     * 登录时间
     */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date loginTime;

    /**
     * 头像
     */
    private String avatar;

    /**
     * 登录失败原因
     */
    private String failedReason;

    /**
     * 账号主键
     */
    private Long accountId;
    /**
     * 登录设备编号
     */
    private String deviceId;
    /**
     * 登录设备ip
     */
    private String deviceIp;
    /**
     * 设备序号
     */
    private String deviceIdx;
    /**
     * 设备序号
     */
    private String deviceNum;
    /**
     * 设备别名
     */
    private String deviceAliases;
    /**
     * 连接IP
     */
    private String connIp;
    /**
     * 连接端口
     */
    private String connPort;
    /**
     * 设备状态
     */
    private String deviceStatus;
    /**
     * 累计粉丝数量
     */
    private Integer totalFans;
    /**
     * 累计发帖数量
     */
    private Integer totalPost;
    /**
     * 群组 + 数量 出走信号（399）
     */
    private List<String> groupName;
    /**
     * 累计关注数量
     */
    private Integer totalFollowers;
    /**
     * 累计评论数量
     */
    private Integer totalComments;
    /**
     * 今日活跃时长/分
     */
    private String currentActiveTime = "0";
    /**
     * 累计活跃时长（分钟）
     */
    private Integer totalActiveTime;

    /**
     * 风险等级
     */
    private String riskLevel;
    /**
     * 分组编号（一个账号可属于多个分组）
     */
    private List<String> suiteId;
    /**
     * 分组名（一个账号可属于多个分组）
     */
    private List<String> suiteName;

    private String creatorId;

    /**
     * 创建时间
     */
    private LocalDateTime createTime;

    /**
     * 网络连接
     */
    private String networkLink;

    /**
     * 代理ip
     */
    private String proxyIp;

    /**
     * 备注
     */
    private String remark;

    /**
     * 地区
     */
    private String area;

    /**
     * 应用id
     */
    private String appId;

    /**
     * 应用logo
     */
    private String logoPath;

    /**
     * 账号颜色
     */
    private String color;

    /**
     * 风险等级枚举
     */
    private String riskLevelEnum;

    /**
     * 是否锁定
     */
    private Boolean isLock;

    /**
     * 登录状态名称
     */
    private String loginStatusName;

    /**
     * 采集开关
     */
    private Boolean collectionSwitch;

    /**
     * 账号标签
     */
    private List<AccountTagVO> tags;

    public String getAccountId() {
        return this.id;
    }

    @Override
    public Account toEntity() {
        return super.convert2entity(this, Account.class);
    }

    @Override
    public String toString() {
        return super.toString();
    }
}

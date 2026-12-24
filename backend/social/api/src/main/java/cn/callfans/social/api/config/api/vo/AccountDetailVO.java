package cn.callfans.social.api.config.api.vo;

import cn.callfans.social.api.config.api.dataobject.BaseDTO;
import cn.callfans.social.api.config.api.enums.LoginStatusEnum;
import cn.callfans.social.api.config.api.enums.RiskLevel;
import cn.callfans.social.api.config.api.entities.Account;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * @描述：获取账号详情VO
 * @创建人： Harman/Kardon
 * @创建时间：2024年05月08日 17:06
 * @Copyright (c) SH-GUYUAN-版权所有
 */
@Data
@Builder
public class AccountDetailVO extends BaseDTO<Account> {
    private static final long serialVersionUID = 1L;
    /**
     * 账号主键
     */
    private String id;

    /**
     * 账号
     */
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
     * 应用名称（FB\TW\YT）
     */
    private String appName;
    /**
     *
     */
    private String appId;

    /**
     * 邮箱地址
     */
    private String emailAddr;

    /**
     * 邮箱密码
     */
    private String emailPasswd;
    /**
     * 设备序号
     */
    private String deviceIdx;
    /**
     * 设备IP
     */
    private String deviceIp;

    /**
     * 登录状态
     */
    private LoginStatusEnum loginStatus;

    /**
     * 登录时间
     */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime loginTime;
    /**
     * 风险等级
     */
    private RiskLevel riskLevel;

    /**
     * 二次校验
     */
    private String twiceCheck;

    /**
     * 验证连接
     */
    private String verifiedLink;

    /**
     * 验证密钥
     */
    private String verifiedKey;

    /**
     * 备注
     */
    private String remark;

    /**
     * 分组id（一个账号可属于多个分组）
     */
    private List<String> suiteId;

    /**
     * 分组名称（一个账号可属于多个分组）
     */
    private List<String> suiteName;

    /**
     * 地区
     */
    private String area;

    /**
     * 安全邮箱地址（非必填）
     */
    private String safeEmailAddr;

    /**
     * 安全邮箱密码（非必填）
     */
    private String safeEmailPasswd;

    @Override
    public Account toEntity() {
        return super.convert2entity(this, Account.class);
    }

    @Override
    public String toString() {
        return super.toString();
    }


}

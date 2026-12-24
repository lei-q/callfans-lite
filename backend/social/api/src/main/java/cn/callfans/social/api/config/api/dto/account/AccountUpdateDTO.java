package cn.callfans.social.api.config.api.dto.account;

import cn.callfans.social.api.config.api.dataobject.BaseDTO;
import cn.callfans.social.api.config.api.enums.RiskLevel;
import cn.callfans.social.api.config.api.entities.Account;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.util.List;

/**
 * @描述：账号信息更新DTO
 * @创建人： Harman/Kardon
 * @创建时间：2024年05月10日 13:59
 * @Copyright (c) SH-GUYUAN-版权所有
 */
@Data
public class AccountUpdateDTO extends BaseDTO<Account> {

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
     * 邮箱地址
     */
    private String emailAddr;

    /**
     * 邮箱密码
     */
    private String emailPasswd;

    /**
     * 安全邮箱地址（非必填）
     */
    private String safeEmailAddr;

    /**
     * 安全邮箱密码（非必填）
     */
    private String safeEmailPasswd;

    /**
     * 地区
     */
    private String area;
    /**
     * 登录状态
     */
    private String loginStatus;

    /**
     * 二次确认信息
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
     * 所属应用编号
     */
    private String appId;
    /**
     * 应用名称
     */
    private String appName;

    /**
     * 风险等级
     */
    private RiskLevel riskLevel;


    /**
     * 分组编号（一个账号可属于多个分组，与分组名称按下标一一对应）
     */
    @JsonFormat(with = JsonFormat.Feature.ACCEPT_SINGLE_VALUE_AS_ARRAY)
    private List<String> suiteId;

    /**
     * 分组名称（一个账号可属于多个分组，与分组编号按下标一一对应）
     */
    @JsonFormat(with = JsonFormat.Feature.ACCEPT_SINGLE_VALUE_AS_ARRAY)
    private List<String> suiteName;

    /**
     * 分组描述
     */
    private String suiteDesc;

    /**
     * 备注
     */
    private String remark;

    @Override
    public Account toEntity() {
        return super.convert2entity(this, Account.class);
    }
}

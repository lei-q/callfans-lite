package cn.callfans.social.api.config.api.vo.account;

import lombok.Data;

@Data
public class AccountDeviceInfoVO {
    /**
     * 应用id
     */
    private String appId;

    /**
     * 应用logo
     */
    private String appLogo;

    /**
     * 账号id
     */
    private String accountId;

    /**
     * 用户账号
     */
    private String userAccount;

    /**
     * 账号昵称
     */
    private String accountNickname;

    /**
     * 账号颜色
     */
    private String color;
}

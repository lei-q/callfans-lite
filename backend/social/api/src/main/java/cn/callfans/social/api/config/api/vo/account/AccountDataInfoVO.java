package cn.callfans.social.api.config.api.vo.account;

import lombok.Data;

@Data
public class AccountDataInfoVO {
    /**
     * 粉丝总数
     */
    private String totalFans;

    /**
     * 播放总数
     */
    private String totalPlays;

    /**
     * 点赞总数
     */
    private String totalLikes;

    /**
     * 账号总数
     */
    private String totalAccounts;

    /**
     * 账号登录数
     */
    private String accountLogin;

    /**
     * 账号登出数
     */
    private String accountLogout;
}

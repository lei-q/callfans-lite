package cn.callfans.social.api.config.api.vo.account;

import lombok.Data;

@Data
public class AccountNumVO {
    /**
     * 账号池总量
     */
    private int accountTotalNum;

    /**
     * 已使用的账号池数量
     */
    private int accountUsedNum;

    /**
     * 待使用的账号
     */
    private int accountWaitNum;

    /**
     * 风控账号
     */
    private int accountRiskNum;

}

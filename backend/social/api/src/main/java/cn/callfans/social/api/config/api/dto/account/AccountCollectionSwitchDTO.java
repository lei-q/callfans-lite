package cn.callfans.social.api.config.api.dto.account;

import lombok.Data;

@Data
public class AccountCollectionSwitchDTO {

    /**
     * 账号ID
     */
    private String accountId;

    /**
     * 是否开启数据采集
     */
    private Boolean isOpen;
}
package cn.callfans.social.api.config.api.dto.account;

import lombok.Data;

import java.util.List;

@Data
public class AccountLockDTO {

    /**
     * 账号id集合
     */
    private List<String> accountIds;

    /**
     * 是否锁定
     */
    private Boolean lock;
}

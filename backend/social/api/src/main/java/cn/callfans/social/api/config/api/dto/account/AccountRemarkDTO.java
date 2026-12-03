package cn.callfans.social.api.config.api.dto.account;

import lombok.Data;

@Data
public class AccountRemarkDTO {
    /**
     * 账号id
     */
    private String accountId;

    /**
     * 备注
     */
    private String remark;
}

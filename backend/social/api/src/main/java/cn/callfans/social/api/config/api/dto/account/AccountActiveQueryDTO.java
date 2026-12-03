package cn.callfans.social.api.config.api.dto.account;

import cn.callfans.social.api.config.api.dataobject.BaseDTO;
import cn.callfans.social.api.config.api.entities.AccountActive;
import lombok.Data;

@Data
public class AccountActiveQueryDTO extends BaseDTO<AccountActive> {

    /**
     * 账号ID
     */
    private String accountId;
    @Override
    public AccountActive toEntity() {
        return this.convert2entity(this, AccountActive.class);
    }
}

package cn.callfans.social.api.config.api.dto.account;

import cn.callfans.social.api.config.api.dataobject.BaseDTO;
import cn.callfans.social.api.config.api.entities.Account;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;
import lombok.experimental.Accessors;

import java.util.List;

/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2024年08月26日 15:27
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@Accessors(chain = true)
public class AccountDelDTO  extends BaseDTO<Account> {

    /**
     * 账号信息
     */
    @NotEmpty(message = "账号信息不可空")
    private List<String> accountIds;

    @Override
    public Account toEntity() {
        return super.convert2entity(this, Account.class);
    }
}

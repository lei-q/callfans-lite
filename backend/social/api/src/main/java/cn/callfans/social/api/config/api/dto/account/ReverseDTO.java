package cn.callfans.social.api.config.api.dto.account;

import cn.callfans.social.api.config.api.dataobject.Page;
import cn.callfans.social.api.config.api.entities.Account;
import lombok.Data;

import java.util.List;

@Data
public class ReverseDTO extends Page<Account> {
    /**
     * 账号id集合
     */
    private List<String> accountIds;

    /**
     * 代理id集合
     */
    private List<String> proxyIds;

    /**
     * 容器id集合
     */
    private List<String> deviceIds;

    @Override
    public Account toEntity() {
        return super.convert2entity(this, Account.class);
    }
}

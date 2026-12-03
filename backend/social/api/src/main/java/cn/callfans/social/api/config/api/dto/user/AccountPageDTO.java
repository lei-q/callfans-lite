package cn.callfans.social.api.config.api.dto.user;

import cn.callfans.social.api.config.api.dataobject.Page;
import cn.callfans.social.api.config.api.entities.UserAccount;
import lombok.Data;

@Data
public class AccountPageDTO extends Page<UserAccount> {
    /**
     * 应用ID
     */
    private String appId;
    /**
     * 账号 昵称 邮箱 分组
     */
    private String keyword;

    @Override
    public UserAccount toEntity() {
        return super.convert2entity(this, UserAccount.class);
    }
}

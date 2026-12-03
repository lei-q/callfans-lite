package cn.callfans.social.api.config.api.dto.user;

import cn.callfans.social.api.config.api.dataobject.Page;
import cn.callfans.social.api.config.api.entities.UserAccount;
import lombok.Data;

@Data
public class UserPageDTO extends Page<UserAccount> {
    /**
     * 用户名 昵称
     */
    private String keyword;
    @Override
    public UserAccount toEntity() {
        return super.convert2entity(this, UserAccount.class);
    }
}

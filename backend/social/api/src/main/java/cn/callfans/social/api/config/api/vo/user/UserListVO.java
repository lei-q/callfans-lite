package cn.callfans.social.api.config.api.vo.user;

import lombok.Data;

@Data
public class UserListVO {
    /**
     * 用户ID
     */
    private String userId;
    /**
     * 用户名
     */
    private String userName;
    /**
     * 昵称
     */
    private String nickName;
}

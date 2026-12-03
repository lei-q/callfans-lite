package cn.callfans.social.api.config.api.vo.user;

import lombok.Data;

@Data
public class UserPageVO {
    /**
     * 用户id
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

    /**
     * 用户状态
     */
    private String status;
}

package cn.callfans.social.api.config.api.vo.user;

import lombok.Builder;
import lombok.Data;

import java.util.List;

@Data
@Builder
public class UserAccountPageVO {

    /**
     * 账号ID
     */
    private String accountId;
    /**
     * 账号
     */
    private String account;
    /**
     * 昵称
     */
    private String nickName;
    /**
     * 邮箱
     */
    private String email;
    /**
     * 分组（一个账号可属于多个分组）
     */
    private List<String> group;
    /**
     * 所属者
     */
    private String owner;
    /**
     * 用户ID
     */
    private String userId;
    /**
     * 是否锁定
     */
    private Boolean isLock;
}

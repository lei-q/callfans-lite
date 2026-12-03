package cn.callfans.social.api.config.api.vo.user;

import lombok.Data;

import java.util.List;

@Data
public class AccountListVO {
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
    private String nickname;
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
}

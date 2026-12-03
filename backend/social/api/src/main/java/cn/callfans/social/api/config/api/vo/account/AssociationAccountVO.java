package cn.callfans.social.api.config.api.vo.account;

import lombok.Data;

@Data
public class AssociationAccountVO {

    /**
     * 账号
     */
    private String account;

    /**
     * 账号id
     */
    private String accountId;

    /**
     * 颜色
     */
    private String color;

    /**
     *  logo
     */
    private String logoPath;

    /**
     * 昵称
     */
    private String nickName;
}

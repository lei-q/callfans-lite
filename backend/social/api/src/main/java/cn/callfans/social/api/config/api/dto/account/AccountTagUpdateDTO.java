package cn.callfans.social.api.config.api.dto.account;

import lombok.Data;

import java.util.List;

@Data
public class AccountTagUpdateDTO {

    /**
     * 标签id集合
     */
    private List<String> tagIds;

    /**
     * 账号id
     */
    private String accountId;

}

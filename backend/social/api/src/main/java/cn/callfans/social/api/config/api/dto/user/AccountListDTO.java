package cn.callfans.social.api.config.api.dto.user;

import lombok.Data;

import java.util.List;

@Data
public class AccountListDTO {
    /**
     * 用户id集合
     */
    private List<String> userIds;
    /**
     * 应用id
     */
    private String appId;
}

package cn.callfans.social.api.config.api.dto.user;

import lombok.Data;

import java.util.List;

@Data
public class UserListDTO {
    /**
     * 账号id集合
     */
    private List<String> accountIds;
}

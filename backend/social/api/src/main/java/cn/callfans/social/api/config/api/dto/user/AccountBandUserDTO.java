package cn.callfans.social.api.config.api.dto.user;

import lombok.Data;

import java.util.List;

@Data
public class AccountBandUserDTO {
    /**
     * 账号id
     */
    private List<String> accountIds;
    /**
     * 用户id
     */
    private List<String> userIds;
    /**
     * 绑定方向枚举
     */
    private String bindDirection;
    /**
     * 删除的id集合
     */
    private List<String> delIds;
    /**
     * 应用id
     */
    private String appId;
}

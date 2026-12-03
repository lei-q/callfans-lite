package cn.callfans.social.api.config.api.dto.allocation;

import lombok.Data;

import java.util.List;

@Data
public class UserContainerDTO {

    /**
     * 用户id集合
     */
    private List<String> userIds;
}

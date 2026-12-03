package cn.callfans.social.api.config.api.vo.allocation;

import lombok.Data;

@Data
public class ContainerUserVO {

    /**
     * 用户id
     */
    private String userId;

    /**
     * 用户名称
     */
    private String userName;

    /**
     * 昵称
     */
    private String nickName;

    /**
     * 状态
     */
    private String status;
}

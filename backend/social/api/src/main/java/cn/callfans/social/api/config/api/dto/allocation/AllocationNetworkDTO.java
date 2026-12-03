package cn.callfans.social.api.config.api.dto.allocation;

import lombok.Data;

import java.util.List;

@Data
public class AllocationNetworkDTO {

    /**
     * 用户id
     */
    private List<String> userIds;

    /**
     * 网络id集合
     */
    private List<String> networkIds;

    /**
     * 绑定方向 true是网络分配给用户 false是用户分配网络
     */
    private Boolean bindDirection;

    /**
     * 删除的id集合
     */
    private List<String> delIds;
}

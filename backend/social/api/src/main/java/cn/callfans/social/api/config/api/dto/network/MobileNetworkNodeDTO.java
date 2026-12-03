package cn.callfans.social.api.config.api.dto.network;

import cn.callfans.commons.core.page.PageDomain;
import lombok.Data;

@Data
public class MobileNetworkNodeDTO extends PageDomain {

    /**
     * 网络主键编号
     */
    private String networkId;
    /**
     * 节点IP
     */
    private String phoneIp;

    /**
     * 用户ID
     */
    private String userId;
}

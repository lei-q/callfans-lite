package cn.callfans.social.api.config.api.dto.network;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.Data;

import java.util.List;

@Data
public class DedicatedLineDTO extends BaseEntity {
    /**
     * 容器ID
     */
    private List<String> deviceIds;

    /**
     * 路由IP
     */
    private String routeIp;
}

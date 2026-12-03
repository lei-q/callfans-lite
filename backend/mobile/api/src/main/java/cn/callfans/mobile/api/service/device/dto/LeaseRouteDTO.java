package cn.callfans.mobile.api.service.device.dto;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.Data;

import java.util.List;

@Data
public class LeaseRouteDTO extends BaseEntity {
    /**
     * 容器ID
     */
    private List<String> deviceIds;

    /**
     * 路由IP
     */
    private String routeIp;
}

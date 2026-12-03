package cn.callfans.mobile.server.impl.forest.client.vo;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.Data;

@Data
public class DeviceDockerNetworkVo extends BaseEntity {

    private String NetworkID;

    private String EndpointID;

    private String Gateway;

    private String IPAddress;

    private String IPPrefixLen;

    private String IPv6Gateway;

    private String GlobalIPv6Address;

    private String GlobalIPv6PrefixLen;

    private String MacAddress;
}

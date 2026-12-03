package cn.callfans.social.api.config.api.vo.network;

import lombok.Data;

import java.util.List;

@Data
public class ProxyBindDeviceVO {
    /**
     * 设备id集合
     */
    private List<String> deviceIds;
}

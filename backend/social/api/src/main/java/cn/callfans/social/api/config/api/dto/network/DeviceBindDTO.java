package cn.callfans.social.api.config.api.dto.network;

import lombok.Data;

import java.util.List;

@Data
public class DeviceBindDTO {
    /**
     * 设备id集合
     */
    private List<String> deviceIds;
}

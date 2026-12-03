package cn.callfans.mobile.server.impl.forest.client.req;

import lombok.Data;

@Data
public class GpsConfig {

    /**
     * 设备 ip
     */
    private String deviceIp;

    /**
     * 修改
     */
    private Integer action = 2;

    /**
     * 海拔
     */
    private Double emu_location_alt = 0.0;

    /**
     * 纬度
     */
    private Double emu_location_lat = 0.0;

    /**
     * 经度
     */
    private Double emu_location_lon = 0.0;
}

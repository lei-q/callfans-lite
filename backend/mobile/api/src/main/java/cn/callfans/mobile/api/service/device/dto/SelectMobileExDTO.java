package cn.callfans.mobile.api.service.device.dto;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.Data;

@Data
public class SelectMobileExDTO extends BaseEntity {

    private String nodeMac;

    private Integer conIdx;

    private String conIp;

    private String gateway;

    private String imei;

    private String imsi;

    private String baseBand;

    private String brand;

    private String deviceName;

    private String host;

    private String modelName;

//    private String product;

    private String serialNumber;

    private String name;

    private String model;

    private String manufacturer;

    private String tags;

}

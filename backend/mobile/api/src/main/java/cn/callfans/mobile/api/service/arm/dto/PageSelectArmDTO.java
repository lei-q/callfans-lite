package cn.callfans.mobile.api.service.arm.dto;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.Data;

import java.util.Date;

@Data
public class PageSelectArmDTO extends BaseEntity {

    private String armId;

    private String armName;

    private String armState;

    private String manufacturer;

    private Integer deviceNum = 0;

    private String configInfo;

    private String machineRoom;

    private String manager;

    private String description;

    private String address;

    private String nodeIpSegment;

    private String containerIpSegment;

    private String chipCode;

    private Date createTime;

    private Date updateTime;
}

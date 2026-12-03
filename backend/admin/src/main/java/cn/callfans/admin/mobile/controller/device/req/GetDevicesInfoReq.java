package cn.callfans.admin.mobile.controller.device.req;

import cn.callfans.commons.core.domain.BaseEntity;

import lombok.Data;

/**
 *查询设备列表-入参
 */
@Data
public class GetDevicesInfoReq extends BaseEntity {

    /**
     *节点mac地址
     */
    private String nodeMac;

    /**
     *镜像序列码
     */
    private String conIdx;

    /**
     *是否已部署
     */
    private Boolean deployed = Boolean.FALSE;
}

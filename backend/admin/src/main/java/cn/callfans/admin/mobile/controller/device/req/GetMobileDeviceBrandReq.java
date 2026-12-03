package cn.callfans.admin.mobile.controller.device.req;

import cn.callfans.commons.core.domain.BaseEntity;

import lombok.Data;

/**
 *查询手机品牌-入参
 */
@Data
public class GetMobileDeviceBrandReq extends BaseEntity {

    /**
     *手机品牌
     */
    private String brand;

}

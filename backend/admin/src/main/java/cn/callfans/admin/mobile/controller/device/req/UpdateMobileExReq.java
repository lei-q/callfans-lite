package cn.callfans.admin.mobile.controller.device.req;

import cn.callfans.commons.core.domain.BaseEntity;

import lombok.Data;

import jakarta.validation.constraints.NotNull;

/**
 *更改设备数据信息-入参
 */
@Data
public class UpdateMobileExReq extends BaseEntity {

    /**
     *设备IP
     */
    @NotNull(message = "设备IP不可为空")
    private String conIp;

}

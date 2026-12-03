package cn.callfans.admin.mobile.controller.device.req;

import cn.callfans.commons.core.domain.BaseEntity;

import lombok.Data;

import jakarta.validation.constraints.NotNull;

/**
 *Mock操作-入参
 */
@Data
public class GetMockOperaReq extends BaseEntity {

    /**
     *设备编号
     */
    @NotNull(message = "设备编号不可为空")
    private String deviceId;

    /**
     *mock状态 true :建立链接 / false :断开连接
     */
    @NotNull(message = "mock状态不可为空")
    private Boolean operaState;

    /**
     *应用ID
     */
    private String appId;
}

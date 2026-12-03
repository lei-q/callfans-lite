package cn.callfans.admin.mobile.controller.device.req;

import cn.callfans.commons.core.domain.BaseEntity;

import lombok.Data;
import lombok.EqualsAndHashCode;

import jakarta.validation.constraints.NotNull;
import java.util.List;

/**
 *重置设备-入参
 */
@EqualsAndHashCode(callSuper = true)
@Data
public class ResetDeviceReq extends BaseEntity {

    /**
     *设备编号集合
     */
    @NotNull(message = "设备编号集合不可为空")
    private List<String> deviceIds;

}

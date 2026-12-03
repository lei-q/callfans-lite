package cn.callfans.admin.mobile.controller.device.req;

import cn.callfans.commons.core.domain.BaseEntity;

import lombok.Data;

import jakarta.validation.constraints.NotEmpty;
import java.util.List;

/**
 *批量删除设备信息-入参
 */
@Data
public class DelMobileDeviceReq extends BaseEntity {

    /**
     *设备编码集合
     */
    @NotEmpty(message = "设备编码集合不可为空")
    private List<String> deviceIds;


}

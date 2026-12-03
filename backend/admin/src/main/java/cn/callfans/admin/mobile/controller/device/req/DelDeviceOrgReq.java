package cn.callfans.admin.mobile.controller.device.req;

import cn.callfans.commons.core.domain.BaseEntity;

import lombok.Data;

import jakarta.validation.constraints.NotEmpty;
import java.util.List;

/**
 *设备用户关联关系-删除入参
 */
@Data
public class DelDeviceOrgReq extends BaseEntity {

    /**
     *用户编码集合
     */
    @NotEmpty(message = "用户编码集合不可为空")
    private List<String> userIds;
}

package cn.callfans.admin.mobile.controller.device.req;

import cn.callfans.commons.core.domain.BaseEntity;

import lombok.Data;

import jakarta.validation.constraints.NotNull;
import java.util.List;

/**
 *分页查询设备列表-入参
 */
@Data
public class ReloadDeviceReq extends BaseEntity {

    private static final long serialVersionUID = 253601183169959860L;

    /**
     *服务器地址信息，可空
     */
    private String armId;

    /**
     *节点地址不可为空
     */
    @NotNull(message = "节点地址不可为空")
    private List<String> nodeIds;

}

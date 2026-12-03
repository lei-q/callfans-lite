package cn.callfans.admin.mobile.controller.device.req;

import cn.callfans.commons.enums.ArmChipEnum;
import lombok.Data;

@Data
public class GetDeviceBrandReq {

    /**
     * 芯片类型
     */
    private ArmChipEnum chipCode;
}

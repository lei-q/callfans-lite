package cn.callfans.social.api.config.api.dto.device;

import cn.callfans.mobile.api.entities.DeviceAccountOrg;
import cn.callfans.social.api.config.api.dataobject.BaseDTO;
import cn.callfans.social.api.config.api.enums.AccountBindEnum;
import lombok.*;

import java.util.List;

/**
 * @描述：设备绑定或解绑入参
 * @創建人： Harman/Kardon
 * @創建時間：2024年10月28日 15:35
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@EqualsAndHashCode(callSuper = false)
public class UnOrBindDeviceDTO extends BaseDTO<DeviceAccountOrg> {

    /**
     * 设备编号
     */
    private String deviceId;
    /**
     * 账号ID
     */
    private List<String> accountIds;
    /**
     * 绑定或解绑
     */
    private AccountBindEnum bind;
    /**
     * 归属编号（更新设备归属时必填）
     */
    private String orgId;

    @Override
    public DeviceAccountOrg toEntity() {
        return super.convert2entity(this, DeviceAccountOrg.class);
    }
}

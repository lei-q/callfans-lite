package cn.callfans.mobile.api.service.device.param;

import cn.callfans.commons.core.page.PageDomain;
import lombok.*;
import lombok.experimental.Accessors;

@Data
@Builder
@Accessors(chain = true)
@AllArgsConstructor
@NoArgsConstructor
public class SelectDeviceByUserIdParam extends PageDomain {
    /**
     * 设备地址
     */
    private String deviceIp;
    /**
     * 是否为管理员
     */
    private Boolean isAdmin;
    /**
     * 关联用户ID
     */
    private String userId;
}

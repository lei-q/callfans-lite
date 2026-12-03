package cn.callfans.admin.mobile.controller.device.req;

import cn.callfans.commons.core.domain.BaseEntity;

import lombok.Data;

import jakarta.validation.constraints.NotNull;
import java.util.List;

/**
 *设备用户关联关系-新增入参
 */
@Data
public class AddDeviceOrgReq extends BaseEntity {


    /**
     *设备编号集合
     */
    private List<String> deviceIds;

    /**
     *用户编号
     */
    private String userId;

    /**
     *是否拥有全部，true：全部，false：部分
     */
    private boolean isHasAll;

    /**
     * 绑定方向 true是容器分配给用户 false是用户分配容器
     */
    private Boolean bindDirection;

    /**
     * 用户编号集合
     */
    private List<String> userIds;

    /**
     * 删除id集合
     */
    private List<String> delIds;

    public boolean getIsHasAll() {
        return isHasAll;
    }

    public void setIsHasAll(boolean isHasAll) {
        this.isHasAll = isHasAll;
    }

}

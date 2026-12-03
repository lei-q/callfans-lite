package cn.callfans.admin.mobile.controller.device.resp;

import cn.callfans.commons.core.domain.BaseEntity;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 *获取用户下设备列表id
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class GetUserControlMobileResp extends BaseEntity {

    /**
     *用户编号
     */
    private String userId;

    /**
     *是否拥有全部，true：全部，false：部分
     */
    private Boolean isHasAll = false;

    /**
     *设备编号集合
     */
    private List<Long> deviceIds = new ArrayList<>();
}

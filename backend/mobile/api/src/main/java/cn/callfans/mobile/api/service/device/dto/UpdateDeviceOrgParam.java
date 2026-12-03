package cn.callfans.mobile.api.service.device.dto;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.*;

import java.util.List;

/**
 * @描述:更新用户设备信息
 * @創建人： Harman/Kardon
 * @創建時間：2024年09月06日 17:17
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@EqualsAndHashCode(callSuper = true)
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class UpdateDeviceOrgParam extends BaseEntity {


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
}

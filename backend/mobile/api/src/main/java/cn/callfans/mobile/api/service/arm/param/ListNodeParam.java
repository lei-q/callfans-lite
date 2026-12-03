package cn.callfans.mobile.api.service.arm.param;

import cn.callfans.mobile.api.enums.DeviceStateEnum;
import cn.callfans.commons.core.domain.BaseEntity;
import lombok.Builder;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;

/**
 * @描述：查询节点信息入参
 * @創建人： Harman/Kardon
 * @創建時間：2024年08月08日 17:28
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@Builder
@EqualsAndHashCode(callSuper = true)
public class ListNodeParam extends BaseEntity {

    private List<String> nodeIds;

    private Long armId;

    private DeviceStateEnum deviceStateEnum;
}

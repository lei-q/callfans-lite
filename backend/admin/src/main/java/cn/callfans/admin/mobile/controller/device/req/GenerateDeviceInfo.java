package cn.callfans.admin.mobile.controller.device.req;

import cn.callfans.mobile.api.enums.NetEnum;
import cn.callfans.commons.core.domain.BaseEntity;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * @描述：自动生成运营商
 * @創建人： Harman/Kardon
 * @創建時間：2025年12月23日 14:11
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class GenerateDeviceInfo extends BaseEntity {

    /**
     * 运营商编号
     */
    private String id;
    /**
     * 运营商
     */
    private NetEnum netOperator;
}

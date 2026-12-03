package cn.callfans.mobile.api.service.arm.dto;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.Builder;
import lombok.Data;

/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2025年01月14日 13:34
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@Builder
public class ArmListDTO  extends BaseEntity {
    /**
     * arm编号
     */
    private String armId;
    /**
     * 服务器地址
     */
    private String armIp;
    /**
     * 服务器名称
     */
    private String armName;
}

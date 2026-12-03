package cn.callfans.mobile.api.service.device.dto;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.*;
import lombok.experimental.Accessors;

/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2024年11月08日 14:42
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@Accessors(chain = true)
@AllArgsConstructor
@NoArgsConstructor
@Builder
@EqualsAndHashCode(callSuper = false)
public class ArmStatusJobDTO extends BaseEntity {


    private String armIp;

    private String armName;

    private Integer armIdx;

    private String armStatus;

}

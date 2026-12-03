package cn.callfans.mobile.api.service.arm.param;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.*;

import java.util.List;

/**
 * @描述：重新加载节点信息
 * @創建人： Harman/Kardon
 * @創建時間：2024年08月20日 10:44
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@Builder
@EqualsAndHashCode(callSuper = true)
@AllArgsConstructor
@NoArgsConstructor
public class ReloadNodeParam extends BaseEntity {

    /**
     *服务器地址信息
     */
    private String armId;

    /**
     *节点地址不可为空
     */
    private List<String> nodeIds;
}

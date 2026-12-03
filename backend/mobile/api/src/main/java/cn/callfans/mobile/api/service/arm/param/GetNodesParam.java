package cn.callfans.mobile.api.service.arm.param;

import cn.callfans.commons.core.domain.BaseEntity;
import cn.callfans.commons.enums.ArmChipEnum;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Data
@AllArgsConstructor
@Builder
@NoArgsConstructor
@Accessors(chain = true)
public class GetNodesParam extends BaseEntity {

    /**
     * arm 主键信息
     */
    private Long armId;

    /**
     * 服务器IP地址
     */
    private String armIp;

    /**
     * 芯片类型
     */
    private ArmChipEnum chip;

    /**
     * 服务器端口
     */
    private String armPort;
    /**
     * 节点用户
     */
    private String nodeUser;
    /**
     * 节点密码
     */
    private String nodePass;
}

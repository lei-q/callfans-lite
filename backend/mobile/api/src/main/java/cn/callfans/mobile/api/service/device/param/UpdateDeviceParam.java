package cn.callfans.mobile.api.service.device.param;

import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.commons.core.domain.BaseEntity;
import cn.callfans.commons.enums.ArmChipEnum;
import lombok.*;
import lombok.experimental.Accessors;

import java.util.List;

@Data
@Builder
@Accessors(chain = true)
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
public class UpdateDeviceParam extends BaseEntity {

    private static final long serialVersionUID = -7236460807108643765L;

    private Long armId;

    private Long nodeId;

    private Integer nodeCode;

    private String nodeIp;

    private String connIp;

    private String proxyIp;

    private String nodeUser;

    private String nodePassword;

    private String boardSn;

    private ArmChipEnum chip;

    private List<MobileDevice> originalMobile;
}

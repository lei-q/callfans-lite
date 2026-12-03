package cn.callfans.mobile.api.service.device.param;

import cn.callfans.mobile.api.enums.InstallSourceTypeEnum;
import cn.callfans.commons.core.domain.BaseEntity;
import lombok.*;
import lombok.experimental.Accessors;

import java.util.List;

@Data
@Builder
@Accessors(chain = true)
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
public class DelAppPackageParam extends BaseEntity {

    private List<String> appIds;

    private List<String> filePathIds;

    private InstallSourceTypeEnum appFileType;
}

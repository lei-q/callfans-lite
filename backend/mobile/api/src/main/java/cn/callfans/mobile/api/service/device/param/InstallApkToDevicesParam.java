package cn.callfans.mobile.api.service.device.param;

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
public class InstallApkToDevicesParam extends BaseEntity {

    private List<String> deviceIds;

    private String installType;

    private String appName;

    private String appFullName;

    private String appVersion;

    private String packageName;

    private String apkPath;

    private String filePathId;

    private Long appId;

    private String userId;
}

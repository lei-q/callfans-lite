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

    /**
     * 安装成功后是否自动授予运行时权限（一次性操作）。
     * <p><b>默认开启</b>：{@code null} / {@code true} = 授权，安装成功即授予，调用方无需传参；
     * 仅显式 {@code false} 时跳过（保留线上降级能力）。
     */
    private Boolean autoGrantPermission;
}

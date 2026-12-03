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
public class UnloadApkToDevicesParam extends BaseEntity {

    private List<String> deviceIds;

    private String appId;

    private String appName;

    /**
     * 应用包名（优先使用，传了 packageName 则不依赖 DB 安装记录表）
     */
    private String packageName;

    private String userId;
}

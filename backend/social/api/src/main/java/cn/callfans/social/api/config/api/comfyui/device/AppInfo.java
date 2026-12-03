package cn.callfans.social.api.config.api.comfyui.device;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class AppInfo extends BaseDO {

    private String appName;

    private String icon;

    private String mainActivityCls;

    private String packageName;
}

package cn.callfans.admin.social.controller.device.req;

import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.util.List;

/**
 * 打开 app 参数
 */
@Data
public class OpenAppReq {

    @NotEmpty(message = "设备不能为空")
    private List<String> deviceNames;
    /**
     * 包名
     */
    private String packageName;
    /**
     * 启动类名
     */
    private String activityName;
}

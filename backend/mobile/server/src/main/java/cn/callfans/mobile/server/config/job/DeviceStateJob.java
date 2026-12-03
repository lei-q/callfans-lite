package cn.callfans.mobile.server.config.job;

//import cn.callfans.job.core.handler.annotation.CallfansJob;

import cn.callfans.commons.constants.MobilePantJobResult;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;

/**
 * @描述：检查设备状态JOB
 * @創建人： Harman/Kardon
 * @創建時間：2024年08月27日 14:11
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Component
public class DeviceStateJob {

    @Resource
    private IMobileDeviceService deviceService;

//    @XxlJob("deviceStateJob")
    public String execute() {
        MobilePantJobResult<Integer, Integer, Integer> keyValue = deviceService.expireDeviceScreenJob();
        return StrUtil.format("离线设备 {} 个, 投屏正常数量 {} 个, 投屏异常数量 {} 个", keyValue.getFailIds(), keyValue.getSuccessIds(), keyValue.getEx());
    }
}

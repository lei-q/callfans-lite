package cn.callfans.social.api.config.server.job;

import cn.callfans.commons.constants.MobilePantJobResult;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.mobile.api.service.device.param.UpdateMobileDeviceParam;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * @描述：定时重启设备任务执行
 * @創建人： Harman/Kardon
 * @創建時間：2024年11月14日 11:34
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Component
@Slf4j
public class DeviceRestartServiceJob {
    private static final Logger logger = LoggerFactory.getLogger(DeviceRestartServiceJob.class);

    @Resource
    private AccountRepository accountRepository;
    @Resource
    private IMobileDeviceService mobileDeviceService;

    @XxlJob("deviceRestartJob")
    public void execute() {
        String deviceId = XxlJobHelper.getJobParam();
        rebootDevice(deviceId);
    }



    private boolean rebootDevice(String device) {
        try {
            MobilePantJobResult<List<String>, List<String>, String> restart = mobileDeviceService.updateMobileDeviceByIds(UpdateMobileDeviceParam.builder()
                    .deviceIds(List.of(device)).operation("RESTART")
                    .build());
            return true;
        } catch (Exception e) {
            logger.info("执行重启命令时发生错误，设备: {}", device, e);
            return false; // 设备检查失败后返回 false
        }
    }

}

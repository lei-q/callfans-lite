package cn.callfans.mobile.server.config.job;

import cn.hutool.core.util.StrUtil;
import cn.callfans.mobile.api.service.arm.IArmServerService;
import cn.callfans.commons.constants.KeyValue;
import com.xxl.job.core.handler.annotation.XxlJob;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;

/**
 * @描述：服务器状态检查
 * @創建人： Harman/Kardon
 * @創建時間：2024年08月27日 14:50
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Component
public class ArmServerStateJob {

    @Resource
    private IArmServerService armServerService;

    @XxlJob("armServerStateJob")
    public String execute() {
        KeyValue<Integer, Integer> keyValue = armServerService.expireArmStateJob();
        return StrUtil.format("失效服务器 {} 个, 正常服务器 {} 个", keyValue.getKey(), keyValue.getValue());
    }
}

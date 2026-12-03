package cn.callfans.social.api.config.server.comfyui.client;

import cn.callfans.social.api.config.api.comfyui.device.AppInfo;
import com.dtflys.forest.annotation.Address;
import com.dtflys.forest.annotation.Get;
import com.dtflys.forest.annotation.Var;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public interface DeviceAppClient {

    /**
     * 获取设备下APP信息
     *
     * @param host  设备IP
     * @return 解析结果
     */
    @Get(url = "/app/infos")
    @Address(host = "{host}", port = "{port}")
    List<AppInfo> getAppInfos(@Var("host") String host, @Var("port") String port);


}

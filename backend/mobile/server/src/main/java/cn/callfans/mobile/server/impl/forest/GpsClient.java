package cn.callfans.mobile.server.impl.forest;

import com.dtflys.forest.annotation.BaseRequest;
import com.dtflys.forest.annotation.JSONBody;
import com.dtflys.forest.annotation.Post;
import com.dtflys.forest.annotation.Var;
import cn.callfans.mobile.server.impl.forest.client.req.GpsConfig;
import cn.callfans.mobile.server.impl.forest.rlt.GpsRlt;
import org.springframework.stereotype.Component;

@Component
@BaseRequest
public interface GpsClient {

    /**
     * 设置坐标信息
     * @param gpsConfig
     * @return
     */
    @Post( url = "http://{deviceIp}:8080/api")
    GpsRlt setGps(@Var("deviceIp") String deviceIp, @JSONBody GpsConfig gpsConfig);
}

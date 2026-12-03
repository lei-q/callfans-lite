package cn.callfans.mobile.server.impl.forest;

import com.dtflys.forest.annotation.*;
import com.dtflys.forest.http.ForestResponse;
import org.springframework.stereotype.Component;

@Component
@BaseRequest/*(baseURL = "http://")*/
public interface A_ARM_3588_BMCClient {

    @Get(value = "/cgi-bin/bmcc.cgi?getnodes", headers = {
            "Accept-Encoding: gzip, deflate", "Accept-Language: zh-CN,zh;q=0.9,en;q=0.8,en-GB;q=0.7,en-US;q=0.6" ,
                    "Authorization: ${mobile.bmc.authorization}" ,
                    "Connection: keep-alive" , "Content-Type: application/x-www-form-urlencoded" ,
                    "Cookie: tomato_menu_status=overview.asp"
    })
    @Address(host = "{ip}", port = "{port}")
    ForestResponse<String> getNodeInfo(@Var("ip") String ip, @Var("port") String port);

    /**
     * 重启、开关机3588
     * @param ip
     * @param operation
     * @return
     */
    @Post(url = "/cgi-bin/bmcc.cgi{operation}")
    @Address(host = "{ip}")
    ForestResponse<Boolean> restartNode(@Var("ip") String ip, @Var("operation") String operation);
}

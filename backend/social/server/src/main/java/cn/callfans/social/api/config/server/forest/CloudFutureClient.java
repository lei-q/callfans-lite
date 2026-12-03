package cn.callfans.social.api.config.server.forest;

import cn.callfans.social.api.config.api.dto.forest.body.CloudAppListBody;
import cn.callfans.social.api.config.api.dto.forest.body.CloudIpListBody;
import cn.callfans.social.api.config.server.forest.cloud.CloudFutureResp;
import com.dtflys.forest.annotation.*;
import org.apache.poi.ss.formula.functions.T;
import org.springframework.stereotype.Component;

@Component
public interface CloudFutureClient {

    /**
     * ip白名单 http://localhost:8888/proxy?proxySn=S2B32523E2B010302&proxyUrl=http://172.25.1.21:18081/app/proxy/ip_noproxy_list
     *
     * @param ip         服务器IP
     * @param proxySn    设备sn
     * @param proxyUrl   url
     * @param ipListBody ip列表
     * @return 结果
     */
    @Post(url = "/proxy")
    @Address(host = "{ip}", port = "{port}")
    CloudFutureResp<T> getIpWhiteList(@Var("ip") String ip, @Var("port") int port, @Var("proxySn") String proxySn, @Var("proxyUrl") String proxyUrl, @JSONBody CloudIpListBody ipListBody);

    /**
     * app白名单 http://localhost:8888/proxy?proxySn=S2B32523E2B010302&proxyUrl=http://1172.25.1.21:18081/app/proxy/noproxy_list
     *
     * @param ip          服务器IP
     * @param proxySn     设备sn
     * @param proxyUrl    url
     * @param appListBody app列表
     * @return 结果
     */
    @Post(url = "/proxy")
    @Address(host = "{ip}", port = "{port}")
    CloudFutureResp<T> getAppWhiteList(@Var("ip") String ip, @Var("port") int port, @Var("proxySn") String proxySn, @Var("proxyUrl") String proxyUrl, @JSONBody CloudAppListBody appListBody);

    /**
     * 配置代理模式 http://172.25.0.30:8086/proxy?proxySn=S2B32523E2B010302&proxyUrl=http://172.25.1.21:18081/app/proxy/set_mode?val=smart
     *
     * @param ip       服务器IP
     * @param proxySn  设备sn
     * @param proxyUrl url
     * @return 结果
     */
    @Get(url = "/proxy")
    @Address(host = "{ip}", port = "{port}")
    CloudFutureResp<T> setSmart(@Var("ip") String ip, @Var("port") int port, @Var("proxySn") String proxySn, @Var("proxyUrl") String proxyUrl);

    /**
     * 配置全局 http://172.25.0.30:8086/proxy?proxySn=S2B32523E2B010302&proxyUrl=http://172.25.1.21:18081/app/proxy/set_mode?val=global
     *
     * @param ip       服务器IP
     * @param proxySn  设备sn
     * @param proxyUrl url
     * @return 结果
     */
    @Get(url = "/proxy")
    @Address(host = "{ip}", port = "{port}")
    CloudFutureResp<T> setGlobal(@Var("ip") String ip, @Var("port") int port, @Var("proxySn") String proxySn, @Var("proxyUrl") String proxyUrl);

    /**
     * 配置代理 http://172.25.0.30:808/proxy?proxySn=S2B32523E2B010302&proxyUrl=http://10.16.16.232:18081/app/proxy?host=10.183.10.52&port=1001&user=test&pass=123456
     *
     * @param ip       服务器IP
     * @param proxySn  设备sn
     * @param proxyUrl url
     * @param host     代理ip
     * @param port     端口
     * @param user     用户名
     * @param pass     密码
     * @return 结果
     */
    @Get(url = "/proxy?proxySn={proxySn}&proxyUrl={proxyUrl}", connectTimeout = 15000, readTimeout = 30000)
    @Address(host = "{ip}", port = "{serverPort}")
    CloudFutureResp<T> setProxy(@Var("ip") String ip, @Var("serverPort") int serverPort,
                                @Var("proxySn") String proxySn, @Var("proxyUrl") String proxyUrl,
                                @Var("host") String host, @Var("port") int port,
                                @Var("user") String user, @Var("pass") String pass);

    /**
     * 取消代理 http://172.25.0.30:8086/proxy?proxySn=S2B32417E2B007C02&proxyUrl=http://172.25.1.41:18081/app/proxy
     * @param ip 服务器IP
     * @param port 端口
     * @param proxySn 设备sn
     * @param proxyUrl  url
     * @return 结果
     */
    @Get(url = "/proxy?proxySn={proxySn}&proxyUrl={proxyUrl}", connectTimeout = 15000, readTimeout = 30000)
    @Address(host = "{ip}", port = "{port}")
    CloudFutureResp<T> cancelProxy(@Var("ip") String ip, @Var("port") int port, @Var("proxySn") String proxySn, @Var("proxyUrl") String proxyUrl);
}

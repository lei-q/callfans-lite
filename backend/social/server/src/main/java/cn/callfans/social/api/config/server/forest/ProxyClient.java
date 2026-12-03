package cn.callfans.social.api.config.server.forest;

import com.dtflys.forest.annotation.Get;
import com.dtflys.forest.annotation.SocksProxy;
import com.dtflys.forest.annotation.Var;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public interface ProxyClient {

    /**
     * 通过 SOCKS5 代理测试网络连接，返回出口 IP 信息（JSON 自动反序列化为 Map）
     * 推荐测试 URL：http://ipinfo.io/json
     *
     * @param proxyHost 代理主机地址
     * @param proxyPort 代理端口
     * @param url       测试目标URL（需返回 JSON）
     * @return 响应内容反序列化后的 Map（包含 ip / city / region / country 等字段）
     */
    @Get(url = "{url}", connectTimeout = 10000, readTimeout = 15000)
    @SocksProxy(host = "{proxyHost}", port = "{proxyPort}")
    Map<String, Object> testProxy(@Var("proxyHost") String proxyHost,
                                  @Var("proxyPort") int proxyPort,
                                  @Var("url") String url);

    /**
     * 通过带认证的 SOCKS5 代理测试网络连接，返回出口 IP 信息（JSON 自动反序列化为 Map）
     *
     * @param proxyHost 代理主机地址
     * @param proxyPort 代理端口
     * @param username  代理用户名
     * @param password  代理密码
     * @param url       测试目标URL（需返回 JSON）
     * @return 响应内容反序列化后的 Map
     */
    @Get(url = "{url}", connectTimeout = 10000, readTimeout = 15000)
    @SocksProxy(host = "{proxyHost}", port = "{proxyPort}", username = "{username}", password = "{password}")
    Map<String, Object> testProxyWithAuth(@Var("proxyHost") String proxyHost,
                                          @Var("proxyPort") int proxyPort,
                                          @Var("username") String username,
                                          @Var("password") String password,
                                          @Var("url") String url);
}

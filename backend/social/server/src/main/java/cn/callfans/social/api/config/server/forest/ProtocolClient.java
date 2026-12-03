package cn.callfans.social.api.config.server.forest;

import cn.callfans.social.api.config.server.forest.protocol.*;
import com.dtflys.forest.annotation.*;
import org.apache.poi.ss.formula.functions.T;
import org.springframework.stereotype.Component;

@Component
public interface ProtocolClient {

    /**
     * 解析vmess
     *
     * @param host  服务器ip
     * @param proxy 代理
     * @return 解析结果
     */
    @Get(url = "/api/v1/outbounds/parse")
    @Address(host = "{host}", port = "{port}")
    VmessResponse<T> parse(@Var("host") String host, @Var("port") int port, @Query("proxy") String proxy);

    /**
     * 添加vmess
     *
     * @param host 服务器ip
     * @param dto  添加参数
     * @return 添加结果
     */
    @Post(url = "/api/v1/proxies")
    @Address(host = "{host}", port = "{port}")
    VmessAddResponse<T> add(@Var("host") String host, @Var("port") int port, @JSONBody ProtocolAddDTO dto);


    /**
     * 移除vmess
     *
     * @param host 服务器ip
     * @param dto  删除参数
     * @return 删除结果
     */
    @Delete(url = "/api/v1/proxies")
    @Address(host = "{host}", port = "{port}")
    VmessDelResponse<T> remove(@Var("host") String host, @Var("port") int port, @JSONBody ProtocolDelDTO dto);
}

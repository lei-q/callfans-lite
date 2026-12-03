package cn.callfans.social.api.config.server.forest;

import com.dtflys.forest.annotation.BaseRequest;
import com.dtflys.forest.annotation.Get;
import com.dtflys.forest.http.ForestResponse;
import org.springframework.stereotype.Component;

/**
 * 平台配置中心接口。
 * <p>
 * 飞书应用凭证（App ID / App Secret）统一由 callfans-platform 配置中心维护
 * （对应 notify_app_config 表），导出时通过本接口动态读取。
 */
@Component
@BaseRequest(baseURL = "#{feishu.config.baseUrl}")
public interface PlatformConfigClient {

    /**
     * 查询飞书应用凭证
     *
     * @return 配置中心原始响应（含 HTTP 状态码与响应体）
     */
    @Get(url = "/config/notify/app", connectTimeout = 3000, readTimeout = 5000)
    ForestResponse<String> getNotifyAppConfig();
}
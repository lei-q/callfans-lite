package cn.callfans.social.api.config.server.forest;

import com.dtflys.forest.annotation.BaseRequest;
import com.dtflys.forest.annotation.Get;
import com.dtflys.forest.annotation.Var;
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

    /**
     * 按应用解析 AI_REVIEW 场景使用的模型供应商配置。
     * <p>
     * 返回模型名、供应商服务地址、明文 API Key；平台会优先取应用绑定的供应商，
     * 未绑定时回落到第一个可用供应商。
     *
     * @param appId   应用ID
     * @param appName 应用名称（appId 未命中时按名称匹配）
     * @return 配置中心原始响应
     */
    @Get(url = "/config/model/scene/AI_REVIEW/resolve?appId={appId}&appName={appName}", connectTimeout = 3000, readTimeout = 5000)
    ForestResponse<String> resolveAiReviewModel(@Var("appId") String appId, @Var("appName") String appName);

    /**
     * 查询自动化模型配置列表（model-automation.json 的当前内容）。
     *
     * @return 配置中心原始响应，data 为配置项数组
     */
    @Get(url = "/config/model/automation", connectTimeout = 3000, readTimeout = 5000)
    ForestResponse<String> getModelAutomationConfig();
}
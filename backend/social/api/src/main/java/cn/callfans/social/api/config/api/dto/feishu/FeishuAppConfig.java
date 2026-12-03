package cn.callfans.social.api.config.api.dto.feishu;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 飞书应用配置。
 * <p>
 * App ID / App Secret 由平台配置中心动态提供，其余端点参数读取服务端配置。
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class FeishuAppConfig {

    /**
     * 飞书应用 AppID
     */
    private String appId;

    /**
     * 飞书应用 AppSecret
     */
    private String appSecret;

    /**
     * OAuth 授权回调地址（必须与飞书开放平台配置的重定向 URL 一致）
     */
    private String redirectUri;

    /**
     * 用户授权页地址
     */
    private String authorizeUrl;

    /**
     * 换取 / 刷新 user_access_token 的地址
     */
    private String tokenUrl;

    /**
     * 开放平台 API 根地址，例如 https://open.feishu.cn/open-apis
     */
    private String apiBaseUrl;

    /**
     * 授权范围，多个 scope 以空格分隔
     */
    private String scope;
}

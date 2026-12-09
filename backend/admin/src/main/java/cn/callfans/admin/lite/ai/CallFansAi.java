package cn.callfans.admin.lite.ai;

import cn.callfans.commons.exception.BusinessException;

import java.net.URI;

/** 机器人只用 CallFans AI 的模型服务：地址、模型目录、获取 Key 的页面。 */
public final class CallFansAi {
    public static final String HOST = "api.callfansai.com";
    public static final String BASE = "https://" + HOST;
    public static final String API_BASE = BASE + "/v1";
    /** 模型目录（公开，不需要 key） */
    public static final String MODELS_URL = BASE + "/models";
    /** 账户中心「我的 API Key」页 */
    public static final String KEY_PAGE = "https://account.callfansai.com/#/api-key";
    public static final String PROVIDER_NAME = "CallFans AI";

    private CallFansAi() { }

    /** 只接受 CallFans AI 的地址（https://api.callfansai.com 或其 /v1）。 */
    public static String checkBaseUrl(String v) {
        try {
            URI u = URI.create(v.trim());
            if (!"https".equalsIgnoreCase(u.getScheme()) || !HOST.equalsIgnoreCase(u.getHost()) || u.getUserInfo() != null || u.getQuery() != null || u.getFragment() != null)
                throw new IllegalArgumentException();
            String path = u.getPath() == null ? "" : u.getPath().replaceAll("/+$", "");
            if (!path.isEmpty() && !path.equals("/v1")) throw new IllegalArgumentException();
            return path.isEmpty() ? BASE : API_BASE;
        } catch (IllegalArgumentException e) {
            throw new BusinessException("机器人只支持 CallFans AI 的模型服务（" + API_BASE + "）");
        }
    }

    public static boolean isBaseUrl(String v) {
        try { checkBaseUrl(v); return true; } catch (BusinessException e) { return false; }
    }
}

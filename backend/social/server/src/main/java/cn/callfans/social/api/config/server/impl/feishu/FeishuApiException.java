package cn.callfans.social.api.config.server.impl.feishu;

/**
 * 飞书开放平台接口业务异常。
 * <p>
 * 携带飞书返回的 code，便于调用方区分「token 失效」「限流」等场景做重试。
 */
public class FeishuApiException extends RuntimeException {

    /**
     * 飞书业务错误码（HTTP 层错误时等于 HTTP 状态码）
     */
    private final int code;

    /**
     * HTTP 状态码
     */
    private final int httpStatus;

    public FeishuApiException(int code, String message, int httpStatus) {
        super(message);
        this.code = code;
        this.httpStatus = httpStatus;
    }

    public int getCode() {
        return code;
    }

    public int getHttpStatus() {
        return httpStatus;
    }

    /**
     * 是否为 user_access_token 失效/过期需要刷新
     */
    public boolean isTokenInvalid() {
        return httpStatus == 401
                || code == 99991661
                || code == 99991663
                || code == 99991668
                || code == 99991677;
    }

    /**
     * 是否触发飞书限流
     */
    public boolean isRateLimited() {
        return code == 99991400;
    }
}

package cn.callfans.admin.lite.platform.notify;

/** 通知业务异常：code 沿用 platform 的错误码（400300 参数错误 / 400404 不存在 / 400409 重复 / 500502 飞书返回非 0 / 500504 超时）。 */
public class NotifyBizException extends RuntimeException {
    public static final int BAD_PARAM = 400300;
    public static final int NOT_FOUND = 400404;
    public static final int CONFLICT = 400409;
    public static final int FEISHU_REJECT = 500502;
    public static final int FEISHU_TIMEOUT = 500504;
    public static final int UNKNOWN = 500050;

    private final int code;

    public NotifyBizException(int code, String message) {
        super(message);
        this.code = code;
    }

    public int getCode() { return code; }
}

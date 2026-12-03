package cn.callfans.admin.lite.platform.notify;

/** 与 platform 一致的返回体：成功 code=100000。 */
public record NotifyResult<T>(int code, String msg, T data) {
    public static final int OK_CODE = 100000;

    public static <T> NotifyResult<T> ok(T data) { return new NotifyResult<>(OK_CODE, "成功", data); }

    public static <T> NotifyResult<T> ok() { return ok(null); }

    public static <T> NotifyResult<T> fail(int code, String msg) { return new NotifyResult<>(code, msg, null); }
}

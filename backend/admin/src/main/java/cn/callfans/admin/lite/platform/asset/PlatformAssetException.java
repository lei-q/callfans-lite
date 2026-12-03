package cn.callfans.admin.lite.platform.asset;

/** /platform/asset 接口的业务失败：由 {@link PlatformAssetController} 统一转成 { code, msg } 返回。 */
public class PlatformAssetException extends RuntimeException {
    private final int code;

    public PlatformAssetException(String msg) {
        this(500, msg);
    }

    public PlatformAssetException(int code, String msg) {
        super(msg);
        this.code = code;
    }

    public int getCode() {
        return code;
    }
}

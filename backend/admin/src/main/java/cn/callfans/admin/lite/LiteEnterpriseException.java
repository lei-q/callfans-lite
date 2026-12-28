package cn.callfans.admin.lite;

/**
 * 企业成员菜单管理调用平台外部接口时的业务错误：保留 HTTP 状态码，控制器按状态码原样返回给前端。
 */
public class LiteEnterpriseException extends RuntimeException {
    private final int status;

    public LiteEnterpriseException(int status, String message) {
        super(message);
        this.status = status;
    }

    public int getStatus() {
        return status;
    }
}

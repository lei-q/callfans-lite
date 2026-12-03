package cn.callfans.commons.constants;

/**
 * 返回状态码
 *
 * @author leiqiang
 */
public class ServiceStatus {

    /**
     * 操作成功
     */
    public static final String SUCCESS = "service.status.success";

    /**
     * 操作失败
     */
    public static final String ERROR = "service.status.error";


    public static final String WARN = "service.status.warn";

    /**
     * 访问受限，授权过期
     */
    public static final String FORBIDDEN = "service.status.forbidden";

    /**
     * 无权限
     */
    public static final String UNAUTHORIZED = "service.status.unauthorized";
}

package cn.callfans.commons.exception.user;

/**
 * app未注册异常类
 * 
 * @author leiqiang
 */
public class AppUnregisteredException extends UserException
{
    private static final long serialVersionUID = 1L;

    public AppUnregisteredException()
    {
        super("app.security.unregistered", null);
    }
}

package cn.callfans.commons.exception.user;

/**
 * app停用异常类
 * 
 * @author leiqiang
 */
public class AppUnavailableException extends UserException
{
    private static final long serialVersionUID = 1L;

    public AppUnavailableException(String... params)
    {
        super("app.security.unavailable", params);
    }
}

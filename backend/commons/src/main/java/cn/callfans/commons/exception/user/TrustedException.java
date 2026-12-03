package cn.callfans.commons.exception.user;

/**
 * 受信任IP异常类
 * 
 * @author leiqiang
 */
public class TrustedException extends UserException
{
    private static final long serialVersionUID = 1L;

    public TrustedException(String... params)
    {
        super("app.security.trusted", params);
    }
}

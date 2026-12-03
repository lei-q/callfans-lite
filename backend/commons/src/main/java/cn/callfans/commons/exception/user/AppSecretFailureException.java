package cn.callfans.commons.exception.user;

/**
 * app密钥失效异常类
 * 
 * @author leiqiang
 */
public class AppSecretFailureException extends UserException
{
    private static final long serialVersionUID = 1L;

    public AppSecretFailureException(String... params)
    {
        super("app.security.secret_failure", params);
    }
}

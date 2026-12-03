package cn.callfans.commons.exception.user;

/**
 * 用户不存在异常类
 * 
 * @author leiqiang
 */
public class UserNotExistsException extends UserException
{
    private static final long serialVersionUID = 1L;

    public UserNotExistsException()
    {
        super("user.not.exists", null);
    }
}

package cn.callfans.commons.exception.file;

import cn.callfans.commons.exception.base.BaseException;

/**
 * 文件信息异常类
 * 
 * @author leiqiang
 */
public class FileException extends BaseException
{
    private static final long serialVersionUID = 1L;

    public FileException(String code, Object[] args)
    {
        super("file", code, args, null);
    }

}

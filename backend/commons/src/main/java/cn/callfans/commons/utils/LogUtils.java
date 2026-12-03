package cn.callfans.commons.utils;

/**
 * 处理并记录日志文件
 * 
 * @author leiqiang
 */
public class LogUtils
{
    public static String getBlock(Object msg)
    {
        if (msg == null)
        {
            msg = "";
        }
        return "[" + msg.toString() + "]";
    }
}

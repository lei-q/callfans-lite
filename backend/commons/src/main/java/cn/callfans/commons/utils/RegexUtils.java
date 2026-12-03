package cn.callfans.commons.utils;

import cn.hutool.core.util.StrUtil;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 正则工具
 */
public class RegexUtils {
    /**
     * 提取指定两个字符之间的内容
     * @param input 原字符串
     * @param startChar 开始字符
     * @param endChar 结束字符
     * @return 俩字符之间的内容 <div style="color:red">未匹配到指定字符则返回 null</div>
     */
    public static String extractBetween(String input,  CharSequence startChar, CharSequence endChar) {
        if(StrUtil.isBlank(input)){
            return input;
        }
        String patternStr = String.format("%s(.*?)%s",startChar, endChar);
        Pattern pattern = Pattern.compile(patternStr);
        Matcher matcher = pattern.matcher(input);
        if (matcher.find()) {
            return matcher.group(1);
        }
        return null;
    }
}

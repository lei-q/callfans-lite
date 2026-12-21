package cn.callfans.social.api.config.server.service.task;

import cn.callfans.social.api.config.api.enums.TaskStatusEnum;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 运行日志可能包含账号、代理、密钥等，只提取错误标识，不保存或返回原始日志行。 */
public final class TaskFailure {
    private TaskFailure() {}

    public enum Category { DEVICE, AUTOMATION, ELEMENT, NETWORK, SCRIPT, TIMEOUT, OTHER, UNKNOWN }

    private static final Pattern ERROR = Pattern.compile("\\b[A-Za-z][A-Za-z0-9_]{1,62}(?:Error|Exception)\\b");
    private static final Pattern ADB = Pattern.compile("(?i)\\badb\\s+(?:connect(?:ion)?\\s+(?:error|failed)|device\\s+(?:offline|not found))|adb.{0,16}连接失败|设备离线");
    private static final int TAIL = 32_768;

    /** 优先用末尾的真实异常类型，跳过堆栈中的普通步骤和没有错误的 AI 文案。 */
    public static String extract(String log) {
        if (log == null || log.isBlank()) return null;
        String[] lines = log.substring(Math.max(0, log.length() - TAIL)).split("\\R");
        for (int i = lines.length - 1; i >= 0; i--) {
            String line = lines[i];
            if (line.isBlank()) continue;
            if (ADB.matcher(line).find()) return "AdbConnectError";
            Matcher matcher = ERROR.matcher(line);
            String code = null;
            while (matcher.find()) code = matcher.group();
            if (code != null) return code;
            String lower = line.toLowerCase(Locale.ROOT);
            if (lower.contains("元素未找到") || lower.contains("找不到元素")) return "ElementNotFoundError";
            if (lower.contains("timed out") || lower.contains("执行超时")) return "TimeoutError";
        }
        return null;
    }

    public static Category classify(String reason, TaskStatusEnum status) {
        if (status == TaskStatusEnum.TIMEOUT) return Category.TIMEOUT;
        if (reason == null || reason.isBlank()) return Category.UNKNOWN;
        String s = reason.toLowerCase(Locale.ROOT);
        if (s.contains("deviceslotacquire") || s.contains("adbconnect") || ADB.matcher(s).find() || s.contains("设备连接失败")
                || s.contains("开机失败") || s.contains("devicenotfound")) return Category.DEVICE;
        if (s.contains("element") || s.contains("元素") || s.contains("定位失败")) return Category.ELEMENT;
        if (s.contains("rpadispatch") || s.contains("webdriver") || s.contains("session") || s.contains("uiautomator")
                || s.contains("自动化")) return Category.AUTOMATION;
        if (s.contains("network") || s.contains("proxy") || s.contains("connection") || s.contains("网络")
                || s.contains("代理") || s.contains("connecttimeout")) return Category.NETWORK;
        if (s.contains("timeout") || s.contains("timed out") || s.contains("超时")) return Category.TIMEOUT;
        if (s.contains("importerror") || s.contains("runtimeerror") || s.contains("modulenotfound")
                || s.contains("syntaxerror") || s.contains("typeerror") || s.contains("脚本")) return Category.SCRIPT;
        return Category.OTHER;
    }
}

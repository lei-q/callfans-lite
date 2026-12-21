package cn.callfans.social.api.config.api.utils;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class IpUtil {
    private static final String IPV4_OCTET = "(?:25[0-5]|2[0-4][0-9]|1[0-9]{2}|[1-9]?[0-9])";
    private static final String IP_REGEX = "^(?:" + IPV4_OCTET + "\\.){3}" + IPV4_OCTET + "$";
    private static final Pattern IP_PATTERN = Pattern.compile(IP_REGEX);

    /**
     * 简化的域名正则（RFC 1035）：允许多级子域 + 2+ 字符 TLD。
     * <p>
     * 背景：isValidIp 仅允许 IPv4，限制了 socks5 代理服务使用域名（gateway）。
     * 平台要求代理 host 可填 IPv4 或域名，故新增 {@link #isValidHost}。
     * 注意：仅校验"看起来合规"，实际解析交给代理客户端；该方法不用于 phoneIp 校验。
     */
    private static final String DOMAIN_REGEX =
            "^([a-zA-Z0-9]([a-zA-Z0-9\\-]{0,61}[a-zA-Z0-9])?\\.)+[a-zA-Z]{2,63}$";
    private static final Pattern DOMAIN_PATTERN = Pattern.compile(DOMAIN_REGEX);

    public static boolean isValidIp(String ip) {
        if (ip == null) {
            return false;
        }
        Matcher matcher = IP_PATTERN.matcher(ip);
        return matcher.matches();
    }

    /**
     * 校验代理 host —— 支持 IPv4 或域名。
     * <p>
     * 用于校验 {@code MobileNetwork.ip} / {@code proxyLinkIp} 等代理地址字段。
     * 与 {@link #isValidIp} 的区别：本方法同时接受符合域名格式的字符串
     * （如 {@code dp1.topip.juntree.com}）。
     *
     * @param host 代理主机（IPv4 或域名）
     * @return true 表示格式合法
     */
    public static boolean isValidHost(String host) {
        if (host == null || host.isEmpty()) {
            return false;
        }
        if (isValidIp(host)) {
            return true;
        }
        return host.length() <= 253 && DOMAIN_PATTERN.matcher(host).matches();
    }
}

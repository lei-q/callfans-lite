package cn.callfans.admin.lite.team;

import java.util.List;

/**
 * 团队共享的访问规则（成员端代理转发 / 主机端开放范围），纯函数、便于单测。
 * <ul>
 *   <li>成员端只把「数据接口」转发到主机；登录（/auth）、本机设置（/lite）、团队管理（/social/team）始终走本机。</li>
 *   <li>主机端只开放业务数据前缀，并且 <b>不</b>开放主机的本机设置 / 团队管理接口；</li>
 *   <li>只读成员（permission=view）只能发 GET/HEAD/OPTIONS。</li>
 * </ul>
 */
public final class LiteTeamRules {
    public static final String PERM_OPERATE = "operate";
    public static final String PERM_VIEW = "view";

    /** 成员端可以转发给主机的数据接口前缀。 */
    private static final List<String> PROXY_PREFIXES = List.of("/social/", "/platform/", "/mcc/", "/cloud/", "/rpa-local/", "/oss/", "/lite/storage/");
    /** 主机端开放给团队成员的接口前缀。 */
    private static final List<String> HOST_ALLOWED_PREFIXES = List.of("/social/", "/platform/", "/mcc/", "/cloud/", "/oss/", "/lite/storage/");

    private LiteTeamRules() { }

    public static String normalizePermission(String p) {
        return PERM_VIEW.equalsIgnoreCase(p == null ? "" : p.trim()) ? PERM_VIEW : PERM_OPERATE;
    }

    /** 只读成员是否允许该方法。 */
    public static boolean methodAllowed(String permission, String method) {
        if (!PERM_VIEW.equals(normalizePermission(permission))) return true;
        String m = method == null ? "" : method.toUpperCase();
        return "GET".equals(m) || "HEAD".equals(m) || "OPTIONS".equals(m);
    }

    private static boolean bad(String path) {
        return path == null || !path.startsWith("/") || path.contains("..") || path.contains("\\") || path.contains("//")
                || path.contains("\r") || path.contains("\n");
    }

    /** 这个请求路径属于成员端要转到主机的数据接口吗？ */
    public static boolean shouldProxy(String path) {
        if (bad(path) || isLocalOnly(path)) return false;
        for (String p : PROXY_PREFIXES) if (path.startsWith(p)) return true;
        return false;
    }

    /** 主机端是否允许把该路径转发给本机业务后端（防止成员调用主机的本机设置 / 团队管理接口）。 */
    public static boolean hostAllows(String path) {
        if (bad(path) || isLocalOnly(path)) return false;
        // 主机的本机设置 / 配置 / 登录 / 更新等只放行设备操作（投屏、工具、实时画面）
        if (path.startsWith("/social/lite/") && !path.startsWith("/social/lite/device/")) return false;
        if (path.startsWith("/auth/") || path.startsWith("/team/")) return false;
        for (String p : HOST_ALLOWED_PREFIXES) if (path.startsWith(p)) return true;
        return false;
    }

    /** 始终走本机的管理接口：团队管理与集群控制面（不能被数据代理转发到主机）。 */
    private static boolean isLocalOnly(String path) {
        return path.startsWith("/social/team/") || path.equals("/social/team")
                || path.startsWith("/social/cluster/") || path.equals("/social/cluster");
    }
}

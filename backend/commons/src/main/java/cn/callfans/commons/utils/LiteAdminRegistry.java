package cn.callfans.commons.utils;

import java.util.Collection;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 本机管理员名单（Lite 专用）。
 * <p>
 * 上游的数据权限判断是「user_id == 1 才是管理员」（{@link SecurityUtils#isAdmin(Long)}）；
 * Lite 企业版允许多个本机用户，企业管理员（{@code cloud_identity.member_role = admin/owner}）
 * 同样应该看全量。Lite 启动和每次登录后把名单刷进来，{@code isAdmin} 一并认。
 * <p>
 * 放在 commons 是为了让上游那些 {@code SecurityUtils.isAdmin(userId)} 的调用点零改动地生效。
 */
public final class LiteAdminRegistry {

    private static final Set<Long> ADMINS = ConcurrentHashMap.newKeySet();

    private LiteAdminRegistry() {
    }

    /** 整体替换名单（Lite 侧从 cloud_identity 查出来后调用） */
    public static void replace(Collection<Long> userIds) {
        ADMINS.clear();
        if (userIds != null) {
            for (Long id : userIds) {
                if (id != null) ADMINS.add(id);
            }
        }
    }

    public static boolean isAdmin(Long userId) {
        return userId != null && ADMINS.contains(userId);
    }

    public static Set<Long> snapshot() {
        return Set.copyOf(ADMINS);
    }
}

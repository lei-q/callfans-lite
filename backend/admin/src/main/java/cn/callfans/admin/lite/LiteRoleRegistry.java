package cn.callfans.admin.lite;

import cn.callfans.commons.utils.LiteAdminRegistry;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 把「本机管理员」名单同步给 {@link LiteAdminRegistry}：
 * {@code cloud_identity.member_role = owner/admin} 的本机用户，看数据时与内置 user_id=1 一样不收窄。
 * 启动时刷一次，每次登录/改角色后再刷。
 */
@Component
public class LiteRoleRegistry {
    private static final Logger log = LoggerFactory.getLogger(LiteRoleRegistry.class);
    private final JdbcTemplate jdbc;

    public LiteRoleRegistry(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @PostConstruct
    public void init() {
        refresh();
    }

    public void refresh() {
        try {
            List<Long> admins = jdbc.query(
                    "SELECT local_user_id FROM cloud_identity WHERE member_role IN ('owner', 'admin')",
                    (rs, i) -> rs.getLong(1));
            LiteAdminRegistry.replace(admins);
            log.info("本机管理员名单：{}", admins);
        } catch (Exception e) {
            // 全新库/迁移未跑完时表可能还不存在：按「只有 user_id=1」处理
            log.warn("读取本机管理员名单失败：{}", e.getClass().getSimpleName());
        }
    }
}

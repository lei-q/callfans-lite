package cn.callfans.admin.lite.cluster;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.util.List;
import java.util.UUID;

/** 本机节点身份：nodeId（全局不变）+ 可修改的节点名，持久化在 lite_cluster_node（单行）。 */
@Component
public class LiteClusterIdentity {
    private static final Logger log = LoggerFactory.getLogger(LiteClusterIdentity.class);

    private final JdbcTemplate jdbc;
    private final String configuredName;
    private final String configuredId;
    private volatile String nodeId;
    private volatile String name;
    private volatile boolean enabled;

    public LiteClusterIdentity(JdbcTemplate jdbc,
                               @Value("${callfans.lite.cluster.node-name:}") String configuredName,
                               @Value("${callfans.lite.cluster.node-id:}") String configuredId) {
        this.jdbc = jdbc;
        this.configuredName = configuredName == null ? "" : configuredName.trim();
        this.configuredId = configuredId == null ? "" : configuredId.trim();
    }

    public synchronized void ensure() {
        if (nodeId != null) return;
        try {
            List<String[]> rows = jdbc.query("SELECT node_id, name, enabled FROM lite_cluster_node WHERE id = 1",
                    (rs, i) -> new String[]{rs.getString(1), rs.getString(2), String.valueOf(rs.getInt(3))});
            if (!rows.isEmpty()) {
                nodeId = rows.get(0)[0];
                name = rows.get(0)[1];
                enabled = "1".equals(rows.get(0)[2]);
                return;
            }
            String id = configuredId.matches("[A-Za-z0-9_-]{8,64}") ? configuredId : UUID.randomUUID().toString();
            String nm = defaultName();
            long now = System.currentTimeMillis();
            jdbc.update("INSERT INTO lite_cluster_node (id, node_id, name, enabled, created_at, updated_at) VALUES (1,?,?,0,?,?)", id, nm, now, now);
            nodeId = id;
            name = nm;
        } catch (Exception e) {
            // 迁移还没跑完 / 单测环境没有表：先用内存身份，不阻塞启动
            if (nodeId == null) {
                nodeId = configuredId.matches("[A-Za-z0-9_-]{8,64}") ? configuredId : UUID.randomUUID().toString();
                name = defaultName();
            }
            log.debug("读取集群节点身份失败，使用内存身份：{}", e.toString());
        }
    }

    private String defaultName() {
        if (!configuredName.isEmpty()) return trim(configuredName);
        try {
            String h = InetAddress.getLocalHost().getHostName();
            if (h != null && !h.isBlank()) return trim(h);
        } catch (Exception ignored) { }
        return trim(System.getProperty("user.name", "Lite 节点"));
    }

    private static String trim(String s) {
        String v = s == null ? "" : s.trim();
        if (v.isEmpty()) v = "Lite 节点";
        return v.length() > 40 ? v.substring(0, 40) : v;
    }

    public String nodeId() { ensure(); return nodeId; }

    public String name() { ensure(); return name; }

    /** 集群端口上次是否处于开启状态（重启后自动恢复）。 */
    public boolean enabled() { ensure(); return enabled; }

    public synchronized void setEnabled(boolean value) {
        ensure();
        enabled = value;
        try { jdbc.update("UPDATE lite_cluster_node SET enabled = ?, updated_at = ? WHERE id = 1", value ? 1 : 0, System.currentTimeMillis()); } catch (Exception ignored) { }
    }

    public synchronized String rename(String newName) {
        String n = trim(newName);
        ensure();
        long now = System.currentTimeMillis();
        try { jdbc.update("UPDATE lite_cluster_node SET name = ?, updated_at = ? WHERE id = 1", n, now); } catch (Exception ignored) { }
        name = n;
        return name;
    }
}

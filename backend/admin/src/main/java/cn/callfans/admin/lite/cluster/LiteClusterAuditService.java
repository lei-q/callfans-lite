package cn.callfans.admin.lite.cluster;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * 集群对端敏感操作审计：记录下发/停止任务、设备控制与文件写操作、权限/节点变更等。
 * 只记录写操作/任务操作，不记录截图轮询等高频只读请求；保留 30 天或最多 5000 条。
 */
@Service
public class LiteClusterAuditService {
    private static final Logger log = LoggerFactory.getLogger(LiteClusterAuditService.class);
    private final JdbcTemplate jdbc;

    public LiteClusterAuditService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void record(String nodeId, String nodeName, String action, String target, String result) {
        try {
            jdbc.update("INSERT INTO lite_cluster_audit (node_id, node_name, action, target, result, occurred_at) VALUES (?,?,?,?,?,?)",
                    trim(nodeId, 64), trim(nodeName, 80), trim(action, 80), trim(target, 255), trim(result, 255), System.currentTimeMillis());
        } catch (Exception e) {
            log.debug("写入集群审计失败：{}", e.toString());
        }
    }

    public void recordPeer(LiteClusterPeerService.Peer peer, String action, String target, String result) {
        if (peer == null) return;
        record(peer.nodeId(), peer.name(), action, target, result);
    }

    public void recordLocal(String action, String target, String result) {
        record("local", "本机用户", action, target, result);
    }

    public Map<String, Object> list(String nodeId, int page, int size) {
        int p = Math.max(1, page), sz = Math.max(1, Math.min(size <= 0 ? 20 : size, 100));
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> args = new ArrayList<>();
        if (nodeId != null && !nodeId.isBlank()) { where.append(" AND node_id = ?"); args.add(nodeId.trim()); }
        Long total = 0L;
        List<Map<String, Object>> records = new ArrayList<>();
        try {
            total = jdbc.queryForObject("SELECT COUNT(*) FROM lite_cluster_audit" + where, Long.class, args.toArray());
            List<Object> pageArgs = new ArrayList<>(args);
            pageArgs.add(sz);
            pageArgs.add((p - 1) * sz);
            jdbc.query("SELECT node_id, node_name, action, target, result, occurred_at FROM lite_cluster_audit" + where
                    + " ORDER BY occurred_at DESC, id DESC LIMIT ? OFFSET ?", rs -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("nodeId", rs.getString("node_id"));
                m.put("nodeName", rs.getString("node_name"));
                m.put("action", rs.getString("action"));
                m.put("target", rs.getString("target"));
                m.put("result", rs.getString("result"));
                m.put("occurredAt", rs.getLong("occurred_at"));
                records.add(m);
            }, pageArgs.toArray());
        } catch (Exception ignored) { }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("records", records);
        out.put("total", total == null ? 0 : total);
        out.put("page", p);
        out.put("size", sz);
        return out;
    }

    @Scheduled(fixedDelay = 6 * 3600_000L, initialDelay = 180_000L)
    public void cleanup() {
        try {
            jdbc.update("DELETE FROM lite_cluster_audit WHERE occurred_at < ?", System.currentTimeMillis() - 30L * 24 * 3600_000L);
            jdbc.update("DELETE FROM lite_cluster_audit WHERE id NOT IN (SELECT id FROM lite_cluster_audit ORDER BY occurred_at DESC, id DESC LIMIT 5000)");
        } catch (Exception ignored) { }
    }

    private static String trim(String s, int max) {
        if (s == null) return null;
        return s.length() > max ? s.substring(0, max) : s;
    }
}

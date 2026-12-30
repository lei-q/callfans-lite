package cn.callfans.admin.lite.cluster;

import cn.callfans.admin.lite.LiteAdbDeviceService;
import cn.callfans.admin.lite.cluster.LiteClusterServer;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.DriverManager;
import java.util.Set;

import static org.mockito.Mockito.*;

/** 集群单测公共工具：内存 SQLite（执行 V37 迁移）+ 常用 mock。 */
final class ClusterTestSupport {
    private ClusterTestSupport() { }

    static JdbcTemplate db() throws Exception {
        org.sqlite.SQLiteConnection conn = (org.sqlite.SQLiteConnection) DriverManager.getConnection("jdbc:sqlite::memory:");
        JdbcTemplate jdbc = new JdbcTemplate(new SingleConnectionDataSource(conn, true));
        String sql;
        try (InputStream in = ClusterTestSupport.class.getResourceAsStream("/db/sqlite/V37__lite_cluster.sql")) {
            if (in == null) throw new IllegalStateException("V37__lite_cluster.sql 不在测试类路径上");
            sql = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        runSql(jdbc, sql);
        try (InputStream in = ClusterTestSupport.class.getResourceAsStream("/db/sqlite/V38__lite_cluster_review.sql")) {
            if (in == null) throw new IllegalStateException("V38__lite_cluster_review.sql 不在测试类路径上");
            runSql(jdbc, new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
        try (InputStream in = ClusterTestSupport.class.getResourceAsStream("/db/sqlite/V48__lite_cluster_peer_urls.sql")) {
            if (in == null) throw new IllegalStateException("V48__lite_cluster_peer_urls.sql 不在测试类路径上");
            runSql(jdbc, new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
        try (InputStream in = ClusterTestSupport.class.getResourceAsStream("/db/sqlite/V50__lite_cluster_peer_meta_share_expiry.sql")) {
            if (in == null) throw new IllegalStateException("V50__lite_cluster_peer_meta_share_expiry.sql 不在测试类路径上");
            runSql(jdbc, new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
        try (InputStream in = ClusterTestSupport.class.getResourceAsStream("/db/sqlite/V51__lite_cluster_acl_readonly.sql")) {
            if (in == null) throw new IllegalStateException("V51__lite_cluster_acl_readonly.sql 不在测试类路径上");
            runSql(jdbc, new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
        try (InputStream in = ClusterTestSupport.class.getResourceAsStream("/db/sqlite/V52__lite_cluster_ref_readonly.sql")) {
            if (in == null) throw new IllegalStateException("V52__lite_cluster_ref_readonly.sql 不在测试类路径上");
            runSql(jdbc, new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
        jdbc.execute("CREATE TABLE IF NOT EXISTS mobile_device ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT, device_code TEXT, con_idx INTEGER, device_name TEXT, device_aliases TEXT, device_mode TEXT, asset_source TEXT, device_status TEXT, "
                + "device_ip TEXT, device_port TEXT, model TEXT, model_name TEXT, brand TEXT, manufacturer TEXT, device_category TEXT, conn_ip TEXT, system_version TEXT, serial_number TEXT, is_real_phone TEXT, deleted INTEGER DEFAULT 0, "
                + "arm_id INTEGER, node_id INTEGER, node_ip TEXT, deployed INTEGER DEFAULT 1, is_lock TEXT DEFAULT '0', remark TEXT DEFAULT '', risk_status TEXT DEFAULT 'NONE', "
                + "is_bind_account TEXT DEFAULT 'UNUSED', relation_status TEXT DEFAULT 'UNUSED', battery TEXT DEFAULT '100%', device_no TEXT, create_time TEXT, creator_id TEXT, update_time TEXT)");
        jdbc.execute("CREATE TABLE IF NOT EXISTS mobile_arm_server (id INTEGER PRIMARY KEY, arm_name TEXT, arm_state TEXT, address TEXT, create_time TEXT, chip_code TEXT, node_user TEXT, node_passwd TEXT, arm_port TEXT, arm_area TEXT, creator_id TEXT, description TEXT, deleted INTEGER DEFAULT 0)");
        jdbc.execute("CREATE TABLE IF NOT EXISTS mobile_arm_node (id INTEGER PRIMARY KEY, node_name TEXT, node_code INTEGER, node_address TEXT, node_state TEXT, image_num INTEGER DEFAULT 0, is_lock INTEGER DEFAULT 0, arm_id INTEGER, create_time TEXT, deleted INTEGER DEFAULT 0)");
        return jdbc;
    }

    private static void runSql(JdbcTemplate jdbc, String sql) {
        for (String chunk : sql.split("-- @@")) {
            for (String stmt : chunk.split(";")) {
                StringBuilder clean = new StringBuilder();
                for (String line : stmt.split("\\R")) {
                    if (!line.trim().startsWith("--")) clean.append(line).append('\n');
                }
                String s = clean.toString().trim();
                if (!s.isEmpty()) jdbc.execute(s);
            }
        }
    }

    static LiteClusterServer server(String url, String fingerprint) throws Exception {
        LiteClusterServer s = mock(LiteClusterServer.class);
        lenient().when(s.isEnabled()).thenReturn(true);
        lenient().when(s.urls()).thenReturn(java.util.List.of(url));
        lenient().when(s.fingerprint()).thenReturn(fingerprint);
        lenient().doNothing().when(s).enable();
        return s;
    }

    static LiteAdbDeviceService adb(Set<String> owned) {
        LiteAdbDeviceService a = mock(LiteAdbDeviceService.class);
        lenient().when(a.ownedSerials()).thenReturn(owned);
        return a;
    }

    static String fp(char c) { return String.valueOf(c).repeat(64); }

    static void localDevice(JdbcTemplate jdbc, String key, String name, String source, String status) {
        jdbc.update("INSERT INTO mobile_device (device_code, device_name, asset_source, device_status, device_ip, device_port, model, brand, system_version, is_real_phone, deleted) "
                + "VALUES (?,?,?,?,66,5555,'Pixel','Google','14','1',0)", key, name, source, status);
    }
}

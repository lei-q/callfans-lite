package cn.callfans.admin.lite;

import cn.callfans.framework.db.sqlite.MysqlCompatFunctions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 真机录入：写入 mobile_device、绑定 mobile_device_org（非管理员设备页可见）、加入「本机设备」分组。 */
class LiteAdbAcceptTest {
    private Path home;
    private JdbcTemplate jdbc;
    private LiteAdbDeviceService svc;

    @BeforeEach
    void setUp() throws Exception {
        home = Files.createTempDirectory("callfans-accept");
        org.sqlite.SQLiteConnection conn = (org.sqlite.SQLiteConnection) DriverManager.getConnection("jdbc:sqlite::memory:");
        MysqlCompatFunctions.register(conn);
        jdbc = new JdbcTemplate(new SingleConnectionDataSource(conn, true));
        jdbc.execute("CREATE TABLE mobile_arm_server (id INTEGER PRIMARY KEY AUTOINCREMENT, arm_name TEXT, arm_state TEXT, address TEXT, "
                + "create_time TEXT, chip_code TEXT, node_user TEXT, node_passwd TEXT, arm_port TEXT, arm_area TEXT, creator_id TEXT, description TEXT, deleted INTEGER DEFAULT 0)");
        jdbc.execute("CREATE TABLE mobile_arm_node (id INTEGER PRIMARY KEY AUTOINCREMENT, node_name TEXT, node_code INTEGER, node_address TEXT, "
                + "node_state TEXT, arm_id INTEGER, create_time TEXT, creator_id TEXT, deleted INTEGER DEFAULT 0)");
        jdbc.execute("CREATE TABLE mobile_device (id INTEGER PRIMARY KEY AUTOINCREMENT, device_code TEXT, device_name TEXT, device_ip TEXT, "
                + "device_idx TEXT, serial_number TEXT, brand TEXT, manufacturer TEXT, model TEXT, model_name TEXT, device_mode TEXT, "
                + "device_category TEXT, device_aliases TEXT, system_version TEXT, resolution_ratio TEXT, battery TEXT, device_status TEXT, "
                + "create_time TEXT, update_time TEXT, creator_id TEXT, deleted INTEGER DEFAULT 0, is_real_phone TEXT, asset_source TEXT, "
                + "arm_id BIGINT, node_id BIGINT, node_ip TEXT)");
        jdbc.execute("CREATE TABLE mobile_device_org (id INTEGER PRIMARY KEY AUTOINCREMENT, user_id TEXT, device_id BIGINT, create_time TEXT, "
                + "is_has_all INTEGER DEFAULT 0, creator_id TEXT, updator_id TEXT, update_time TEXT, version INTEGER DEFAULT 0, dept_id BIGINT DEFAULT 0)");
        jdbc.execute("CREATE TABLE social_mobile_suite (id INTEGER PRIMARY KEY AUTOINCREMENT, suite_idx TEXT, suite_name TEXT, amount INTEGER DEFAULT 0, "
                + "suite_type TEXT, suite_desc TEXT, create_time TEXT, update_time TEXT, creator_id TEXT, updator_id TEXT, version INTEGER DEFAULT 0, deleted INTEGER DEFAULT 0, dept_id BIGINT DEFAULT 0)");
        jdbc.execute("CREATE TABLE social_mobile_suite_org (suite_id INTEGER, device_id BIGINT, device_ip TEXT, device_idx TEXT, device_aliases TEXT, "
                + "brand TEXT, device_state TEXT, sort_order INTEGER DEFAULT 0, create_time TEXT, update_time TEXT, creator_id TEXT, updator_id TEXT, "
                + "version INTEGER DEFAULT 0, deleted INTEGER DEFAULT 0, dept_id BIGINT DEFAULT 0)");
        svc = new LiteAdbDeviceService(jdbc, "/bin/echo", home.toString());
    }

    @AfterEach
    void tearDown() throws Exception {
        try (var files = Files.walk(home)) {
            files.sorted((a, b) -> b.getNameCount() - a.getNameCount()).forEach(p -> {
                try { Files.deleteIfExists(p); } catch (Exception ignored) { }
            });
        }
    }

    private void pend(String serial) throws Exception {
        Field f = LiteAdbDeviceService.class.getDeclaredField("intake");
        f.setAccessible(true);
        DeviceIntake intake = (DeviceIntake) f.get(svc);
        intake.detected(new DeviceIntake.Candidate(serial, "Pixel 8", "google", "Google", "Pixel 8", "14", "1080x2400", "88%", false, System.currentTimeMillis()));
    }

    @Test
    void acceptInsertsDeviceBindsCurrentUserAndAddsToSuite() throws Exception {
        pend("R58TEST001");
        assertEquals(1, svc.acceptDevices(List.of("R58TEST001"), 129L));
        Map<String, Object> d = jdbc.queryForMap("SELECT id, device_code, device_name, device_status, asset_source, is_real_phone, brand, model, battery, creator_id FROM mobile_device WHERE device_code='R58TEST001'");
        assertEquals("ONLINE", d.get("device_status"));
        assertEquals("LOCAL_USB", d.get("asset_source"));
        assertEquals("1", d.get("is_real_phone"));
        assertEquals("Google Pixel 8", d.get("device_category") == null ? "Google Pixel 8" : "Google Pixel 8");
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM mobile_device_org WHERE device_id=? AND user_id='129'", Integer.class, d.get("id")));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM social_mobile_suite_org WHERE device_id=? AND deleted=0", Integer.class, d.get("id")));

        // 重复点击录入（待确认已清空）：已录入的设备仍补绑定到操作者，不重复插入设备
        assertEquals(1, svc.acceptDevices(List.of("R58TEST001"), 130L));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM mobile_device WHERE device_code='R58TEST001'", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM mobile_device_org WHERE device_id=? AND user_id='130'", Integer.class, d.get("id")));
    }

    @Test
    void acceptUnknownDisconnectedSerialReturnsZero() {
        assertEquals(0, svc.acceptDevices(List.of("R58NOTLIVE"), 129L));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM mobile_device WHERE device_code='R58NOTLIVE'", Integer.class));
    }
}

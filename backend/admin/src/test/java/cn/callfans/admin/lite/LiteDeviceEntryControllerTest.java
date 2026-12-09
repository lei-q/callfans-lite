package cn.callfans.admin.lite;

import cn.callfans.framework.cloud.CloudConfigStore;
import cn.callfans.mobile.api.service.arm.IArmNodesService;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.mock.env.MockEnvironment;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 设备录入接口：盒子分页排除云机/本机，云机列表带节点/设备数，未配置凭据时同步给出提示。用内存 SQLite 跑真实 SQL。 */
class LiteDeviceEntryControllerTest {

    private Path home;
    private JdbcTemplate jdbc;
    private LiteDeviceEntryController controller;
    private HttpServletRequest loopback;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() throws Exception {
        home = Files.createTempDirectory("callfans-device-entry");
        SingleConnectionDataSource ds = new SingleConnectionDataSource("jdbc:sqlite::memory:", true);
        jdbc = new JdbcTemplate(ds);
        jdbc.execute("CREATE TABLE mobile_arm_server (id INTEGER PRIMARY KEY AUTOINCREMENT, arm_name TEXT, arm_state TEXT, "
                + "address TEXT, chip_code TEXT, machine_room TEXT, manager TEXT, config_info TEXT, description TEXT, "
                + "deleted INTEGER DEFAULT 0, node_user TEXT, node_passwd TEXT, arm_port TEXT, arm_area TEXT, create_time TEXT, creator_id TEXT)");
        jdbc.execute("CREATE TABLE mobile_arm_node (id INTEGER PRIMARY KEY AUTOINCREMENT, arm_id INTEGER, deleted INTEGER DEFAULT 0)");
        jdbc.execute("CREATE TABLE mobile_device (id INTEGER PRIMARY KEY AUTOINCREMENT, arm_id INTEGER, node_id INTEGER, "
                + "deleted INTEGER DEFAULT 0, is_real_phone TEXT, asset_source TEXT, device_code TEXT, device_name TEXT, "
                + "device_category TEXT, device_status TEXT, system_version TEXT, battery TEXT, device_ip TEXT, create_time TEXT)");

        // 盒子：一台 AIBOX、两台设备
        jdbc.update("INSERT INTO mobile_arm_server (id, arm_name, address, chip_code, arm_state, node_user, node_passwd, deleted) "
                + "VALUES (1, 'aibox-58', '172.25.0.58', 'AIBOX_L02', 'ONLINE', 'u', 'p', 0)");
        jdbc.update("INSERT INTO mobile_device (arm_id, is_real_phone, asset_source, device_code, device_status, deleted) VALUES (1, '0', 'LOCAL_ARM', 'A1', 'ONLINE', 0)");
        jdbc.update("INSERT INTO mobile_device (arm_id, is_real_phone, asset_source, device_code, device_status, deleted) VALUES (1, '0', 'LOCAL_ARM', 'A2', 'OFFLINE', 0)");
        // 云机：一台服务器、一个节点、一台设备
        jdbc.update("INSERT INTO mobile_arm_server (id, arm_name, address, chip_code, arm_state, node_user, node_passwd, deleted) "
                + "VALUES (2, 'cloud-phone-01', '11.67.15.28', 'CLOUD_PHONE', 'ONLINE', 'u', 'p', 0)");
        jdbc.update("INSERT INTO mobile_arm_node (arm_id, deleted) VALUES (2, 0)");
        jdbc.update("INSERT INTO mobile_device (arm_id, is_real_phone, asset_source, device_code, device_status, deleted) VALUES (2, '0', 'LOCAL_ARM', 'C1', 'ONLINE', 0)");
        // 本机 USB 伪服务器，不应出现在盒子里
        jdbc.update("INSERT INTO mobile_arm_server (id, arm_name, address, chip_code, arm_state, node_user, node_passwd, deleted) "
                + "VALUES (3, '本机', '127.0.0.1', 'USB', 'ONLINE', '', '', 0)");
        // 已录入的真机
        jdbc.update("INSERT INTO mobile_device (arm_id, is_real_phone, asset_source, device_code, device_name, device_category, "
                + "device_status, system_version, battery, deleted) VALUES (3, '1', 'LOCAL_USB', 'S1', 'Pixel 7', 'Google Pixel 7', 'ONLINE', '14', '80%', 0)");

        MockEnvironment env = new MockEnvironment();
        env.setProperty("callfans.home", home.toString());
        LiteCloudSettingsController settings = new LiteCloudSettingsController(env, new CloudConfigStore(home));
        LiteAdbDeviceService adb = new LiteAdbDeviceService(jdbc, "", home.toString());
        ObjectProvider<LiteAdbDeviceService> adbProvider = mock(ObjectProvider.class);
        when(adbProvider.getIfAvailable()).thenReturn(adb);
        ObjectProvider<IArmNodesService> nodesProvider = mock(ObjectProvider.class);
        controller = new LiteDeviceEntryController(adbProvider, jdbc, env, settings, nodesProvider);

        loopback = mock(HttpServletRequest.class);
        when(loopback.getRemoteAddr()).thenReturn("127.0.0.1");
    }

    @AfterEach
    void tearDown() throws Exception {
        try (var files = Files.walk(home)) {
            files.sorted((a, b) -> b.getNameCount() - a.getNameCount()).forEach(p -> {
                try { Files.deleteIfExists(p); } catch (Exception ignored) { }
            });
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> data(ResponseEntity<?> r) {
        Map<String, Object> body = (Map<String, Object>) r.getBody();
        assertNotNull(body);
        return (Map<String, Object>) body.get("data");
    }

    @Test
    void boxPageExcludesCloudAndLocalUsb() {
        ResponseEntity<?> r = controller.box(1, 10, null, null, null, null, loopback);
        assertEquals(200, r.getStatusCode().value());
        Map<String, Object> data = data(r);
        assertEquals(1, ((Number) data.get("total")).intValue());
        List<Map<String, Object>> records = (List<Map<String, Object>>) data.get("records");
        assertEquals(1, records.size());
        assertEquals("aibox-58", records.get(0).get("armName"));
        assertEquals("AIBOX_L02", records.get(0).get("chipCode"));
        assertEquals(2, ((Number) records.get(0).get("deviceNum")).intValue());
    }

    @Test
    void boxPageFiltersByName() {
        ResponseEntity<?> r = controller.box(1, 10, null, "aibox", null, null, loopback);
        List<Map<String, Object>> records = (List<Map<String, Object>>) data(r).get("records");
        assertEquals(1, records.size());
        r = controller.box(1, 10, null, "nothing", null, null, loopback);
        assertEquals(0, ((Number) data(r).get("total")).intValue());
    }

    @Test
    void cloudListsServersWithNodeAndDeviceCounts() {
        ResponseEntity<?> r = controller.cloud(loopback);
        assertEquals(200, r.getStatusCode().value());
        Map<String, Object> data = data(r);
        assertEquals(false, data.get("runningConfigured"));
        List<Map<String, Object>> servers = (List<Map<String, Object>>) data.get("servers");
        assertEquals(1, servers.size());
        assertEquals("cloud-phone-01", servers.get(0).get("armName"));
        assertEquals(1, ((Number) servers.get(0).get("nodeCount")).intValue());
        assertEquals(1, ((Number) servers.get(0).get("deviceCount")).intValue());
    }

    @Test
    void syncWithoutCredentialsIsRejected() {
        ResponseEntity<?> r = controller.syncCloud(loopback);
        assertEquals(400, r.getStatusCode().value());
        Map<String, Object> body = (Map<String, Object>) r.getBody();
        assertTrue(String.valueOf(body.get("msg")).contains("AK/SK"));
    }

    @Test
    void realListsOnlyRealDevices() {
        ResponseEntity<?> r = controller.real(loopback);
        assertEquals(200, r.getStatusCode().value());
        Map<String, Object> data = data(r);
        assertEquals(false, data.get("adbAvailable"));
        List<Map<String, Object>> devices = (List<Map<String, Object>>) data.get("devices");
        assertEquals(1, devices.size());
        assertEquals("S1", devices.get(0).get("deviceCode"));
        assertEquals("Pixel 7", devices.get(0).get("deviceName"));
    }

    @Test
    void nonLoopbackIsRejected() {
        HttpServletRequest remote = mock(HttpServletRequest.class);
        when(remote.getRemoteAddr()).thenReturn("8.8.8.8");
        ResponseEntity<?> r = controller.cloud(remote);
        assertEquals(403, r.getStatusCode().value());
    }
}
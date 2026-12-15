package cn.callfans.admin.lite;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.api.service.arm.IArmNodesService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.env.Environment;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 「设备录入」：真机（USB/局域网）、云机（开放平台 AK/SK 同步）的录入接口。
 * <ul>
 *   <li>真机：adb 检测到新设备后先放进待确认列表，前端弹窗询问；用户点「录入」才写进 {@code mobile_device}。</li>
 *   <li>云机：用云机平台设置里已生效的 AK/SK 与地址，建一个「云机平台」服务器，拉取板卡（节点）并同步云机设备。</li>
 *   <li>盒子：沿用原「服务器管理」表单，这里只提供排除云机/本机的分页列表。</li>
 * </ul>
 * 仅本机回环访问 + 已登录（与其它 /lite 接口一致），响应 {code:200,msg,data}。
 */
@RestController
@RequestMapping("/lite/devices")
public class LiteDeviceEntryController {
    private static final Logger log = LoggerFactory.getLogger(LiteDeviceEntryController.class);

    /** Lite 自动维护的云机服务器名称；重复同步复用同一条。 */
    static final String CLOUD_SERVER_NAME = "云机平台";

    private final ObjectProvider<LiteAdbDeviceService> adbProvider;
    private final JdbcTemplate jdbc;
    private final Environment env;
    private final LiteCloudSettingsController cloudSettings;
    private final ObjectProvider<IArmNodesService> armNodes;

    public LiteDeviceEntryController(ObjectProvider<LiteAdbDeviceService> adbProvider, JdbcTemplate jdbc, Environment env,
                                     LiteCloudSettingsController cloudSettings,
                                     ObjectProvider<IArmNodesService> armNodes) {
        this.adbProvider = adbProvider;
        this.jdbc = jdbc;
        this.env = env;
        this.cloudSettings = cloudSettings;
        this.armNodes = armNodes;
    }

    /** 真机接入服务（{@code callfans.lite.usb.enabled=false} 时不存在）。 */
    private LiteAdbDeviceService adb() {
        LiteAdbDeviceService s = adbProvider.getIfAvailable();
        if (s == null) throw new IllegalStateException("真机接入未启用（callfans.lite.usb.enabled=false）");
        return s;
    }

    // ------------------------------------------------------------------ 真机

    /** 真机：adb 是否可用、待确认设备、已录入设备。 */
    @GetMapping("/real")
    public ResponseEntity<?> real(HttpServletRequest req) {
        return guard(req, () -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("adbAvailable", adb().adbAvailable());
            m.put("pending", adb().pendingDevices().stream().map(c -> {
                Map<String, Object> p = new LinkedHashMap<>();
                p.put("serial", c.serial());
                p.put("name", c.name());
                p.put("brand", c.brand());
                p.put("category", LiteAdbDeviceService.category(c.info()));
                p.put("android", c.android());
                p.put("battery", c.battery());
                p.put("resolution", c.resolution());
                p.put("lan", c.lan());
                return p;
            }).toList());
            m.put("devices", jdbc.queryForList(
                    "SELECT id, device_code AS deviceCode, device_name AS deviceName, device_category AS deviceCategory, "
                            + "device_status AS deviceStatus, system_version AS systemVersion, battery, "
                            + "device_ip AS deviceIp, asset_source AS assetSource, create_time AS createTime "
                            + "FROM mobile_device WHERE is_real_phone='1' AND deleted=0 "
                            + "AND asset_source IN ('LOCAL_USB','LOCAL_LAN') ORDER BY id DESC"));
            return m;
        });
    }

    /** 用户确认把待检测真机录入平台。 */
    @PostMapping("/real/accept")
    public ResponseEntity<?> acceptReal(@RequestBody JsonNode body, HttpServletRequest req) {
        return guard(req, () -> {
            List<String> serials = strings(body, "serials");
            if (serials.isEmpty()) throw bad("请选择要录入的设备");
            int n = adb().acceptDevices(serials);
            return Map.of("recorded", n);
        });
    }

    /** 用户拒绝录入：拔出重插前不再提示。 */
    @PostMapping("/real/ignore")
    public ResponseEntity<?> ignoreReal(@RequestBody JsonNode body, HttpServletRequest req) {
        return guard(req, () -> {
            adb().ignoreDevices(strings(body, "serials"));
            return Map.of("ok", true);
        });
    }

    /** 从平台移除已录入的真机（软删除），并暂时不再提示。 */
    @PostMapping("/real/remove")
    public ResponseEntity<?> removeReal(@RequestBody JsonNode body, HttpServletRequest req) {
        return guard(req, () -> {
            List<Long> ids = longs(body, "ids");
            if (ids.isEmpty()) throw bad("请选择要移除的设备");
            if (ids.size() > 100) throw bad("一次最多移除 100 台设备");
            String ph = String.join(",", Collections.nCopies(ids.size(), "?"));
            Object[] args = ids.toArray();
            List<String> serials = jdbc.query(
                    "SELECT device_code FROM mobile_device WHERE id IN (" + ph + ") AND is_real_phone='1' AND deleted=0",
                    (rs, i) -> rs.getString(1), args);
            int n = jdbc.update(
                    "UPDATE mobile_device SET deleted=1, device_status='OFFLINE', update_time=now() "
                            + "WHERE is_real_phone='1' AND id IN (" + ph + ")", args);
            if (!serials.isEmpty()) {
                String sph = String.join(",", Collections.nCopies(serials.size(), "?"));
                jdbc.update("UPDATE social_mobile_suite_org SET deleted=1 WHERE device_id IN "
                        + "(SELECT id FROM mobile_device WHERE is_real_phone='1' AND device_code IN (" + sph + "))", serials.toArray());
                serials.forEach(adb()::ignoreDevice);
            }
            jdbc.update("UPDATE social_mobile_suite SET amount=(SELECT COUNT(*) FROM social_mobile_suite_org o "
                    + "WHERE o.suite_id=social_mobile_suite.id AND o.deleted=0) WHERE suite_name='本机设备' AND deleted=0");
            return Map.of("removed", n);
        });
    }

    // ------------------------------------------------------------------ 云机

    /** 云机：平台配置状态 + 已同步的云机服务器（节点数/设备数）。 */
    @GetMapping("/cloud")
    public ResponseEntity<?> cloud(HttpServletRequest req) {
        return guard(req, () -> {
            Map<String, Object> m = new LinkedHashMap<>(cloudSettings.view());
            m.put("servers", cloudServers());
            return m;
        });
    }

    /**
     * 按已生效的 AK/SK 与平台地址同步云机：创建/复用「云机平台」服务器 → 拉板卡建节点 → 同步云机设备。
     * 云机平台配置保存后需要重启后端才生效，未生效时直接提示。
     */
    @PostMapping("/cloud/sync")
    public ResponseEntity<?> syncCloud(HttpServletRequest req) {
        return guard(req, () -> {
            String ak = env.getProperty("callfans.cloud.access-key", "");
            String sk = env.getProperty("callfans.cloud.secret-key", "");
            if (ak.isBlank() || sk.isBlank()) {
                throw bad("云机平台还没有配置 AK/SK，或配置后尚未重启生效。请先在「高性能设置 → 云机平台」填好 AK/SK 并重启应用");
            }
            IArmNodesService service = armNodes.getIfAvailable();
            if (service == null) throw bad("云机同步服务不可用（Lite 后端没有加载云机模块）");
            long armId = ensureCloudServer();
            try {
                service.syncCloudPhoneNodes(armId);
            } catch (BusinessException e) {
                log.warn("云机同步失败：{}", e.getMessage());
                throw bad("云机平台返回失败：" + e.getMessage());
            } catch (Exception e) {
                log.warn("云机同步失败：{}", e.getClass().getSimpleName());
                throw bad("同步失败（" + e.getClass().getSimpleName() + "），请检查云机平台地址、AK/SK 和网络");
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("armId", armId);
            m.put("nodes", count("SELECT COUNT(*) FROM mobile_arm_node WHERE arm_id=? AND deleted=0", armId));
            m.put("devices", count("SELECT COUNT(*) FROM mobile_device WHERE arm_id=? AND deleted=0", armId));
            m.put("servers", cloudServers());
            log.info("云机同步完成：服务器[{}]，节点[{}]，设备[{}]", armId, m.get("nodes"), m.get("devices"));
            return m;
        });
    }

    /** 已同步的云机服务器列表。 */
    private List<Map<String, Object>> cloudServers() {
        return jdbc.queryForList(
                "SELECT s.id AS armId, s.arm_name AS armName, s.address, s.arm_state AS armState, "
                        + "(SELECT COUNT(*) FROM mobile_arm_node n WHERE n.arm_id=s.id AND n.deleted=0) AS nodeCount, "
                        + "(SELECT COUNT(*) FROM mobile_device d WHERE d.arm_id=s.id AND d.deleted=0) AS deviceCount "
                        + "FROM mobile_arm_server s WHERE s.chip_code='CLOUD_PHONE' AND s.deleted=0 ORDER BY s.id");
    }

    /**
     * 找到或创建云机服务器（chip_code=CLOUD_PHONE）。
     * 优先复用「云机平台」；否则复用已有的第一台云机服务器（兼容从标准版导入的数据，避免同一批云机重复入库）；
     * 一台都没有时才创建。
     */
    private long ensureCloudServer() {
        List<Long> ids = jdbc.queryForList(
                "SELECT id FROM mobile_arm_server WHERE chip_code='CLOUD_PHONE' AND deleted=0 "
                        + "ORDER BY CASE WHEN arm_name=? THEN 0 ELSE 1 END, id LIMIT 1",
                Long.class, CLOUD_SERVER_NAME);
        if (!ids.isEmpty()) return ids.get(0);
        String base = env.getProperty("callfans.cloud.base-url", "https://openapi.vmaos.com");
        String host;
        try {
            host = String.valueOf(java.net.URI.create(base).getHost());
        } catch (RuntimeException e) {
            host = "cloud";
        }
        jdbc.update("INSERT INTO mobile_arm_server (arm_name, arm_state, address, create_time, chip_code, node_user, node_passwd, "
                        + "arm_port, arm_area, creator_id, description) VALUES (?, 'ONLINE', ?, now(), 'CLOUD_PHONE', '', '', '0', '云机', '1', ?)",
                CLOUD_SERVER_NAME, host == null ? "cloud" : host, "Lite：云机平台（AK/SK 自动同步）");
        return jdbc.queryForObject(
                "SELECT id FROM mobile_arm_server WHERE arm_name=? AND chip_code='CLOUD_PHONE' AND deleted=0 ORDER BY id LIMIT 1",
                Long.class, CLOUD_SERVER_NAME);
    }

    private int count(String sql, Object arg) {
        Integer n = jdbc.queryForObject(sql, Integer.class, arg);
        return n == null ? 0 : n;
    }

    // ------------------------------------------------------------------ 盒子

    /** 盒子（ARM/AIBOX 服务器）分页：排除云机服务器和本机 USB 伪服务器。 */
    @GetMapping("/box")
    public ResponseEntity<?> box(@RequestParam(defaultValue = "1") int pageNum,
                                 @RequestParam(defaultValue = "10") int pageSize,
                                 @RequestParam(required = false) String address,
                                 @RequestParam(required = false) String armName,
                                 @RequestParam(required = false) String machineRoom,
                                 @RequestParam(required = false) String manager,
                                 HttpServletRequest req) {
        return guard(req, () -> {
            int size = Math.max(1, Math.min(pageSize, 200));
            int page = Math.max(1, pageNum);
            StringBuilder where = new StringBuilder(" WHERE s.deleted=0 AND s.chip_code NOT IN ('CLOUD_PHONE','USB')");
            List<Object> args = new ArrayList<>();
            String[] columns = {"s.address", "s.arm_name", "s.machine_room", "s.manager"};
            String[] values = {address, armName, machineRoom, manager};
            for (int i = 0; i < columns.length; i++) {
                if (values[i] != null && !values[i].isBlank()) {
                    where.append(" AND ").append(columns[i]).append(" LIKE ?");
                    args.add("%" + values[i].trim() + "%");
                }
            }
            Integer total = jdbc.queryForObject("SELECT COUNT(*) FROM mobile_arm_server s" + where, Integer.class, args.toArray());
            List<Object> pageArgs = new ArrayList<>(args);
            pageArgs.add(size);
            pageArgs.add((page - 1) * size);
            List<Map<String, Object>> records = jdbc.queryForList(
                    "SELECT s.id AS armId, s.address, s.arm_name AS armName, s.chip_code AS chipCode, "
                            + "s.machine_room AS machineRoom, s.manager, s.config_info AS configInfo, s.description, "
                            + "s.arm_state AS armState, "
                            + "(SELECT COUNT(*) FROM mobile_device d WHERE d.arm_id=s.id AND d.deleted=0) AS deviceNum "
                            + "FROM mobile_arm_server s" + where + " ORDER BY s.id DESC LIMIT ? OFFSET ?",
                    pageArgs.toArray());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("records", records);
            m.put("total", total == null ? 0 : total);
            m.put("pageNum", page);
            m.put("pageSize", size);
            return m;
        });
    }

    // ------------------------------------------------------------------ 盒子网段扫描

    private static final Pattern CIDR = Pattern.compile("^(\\d{1,3}(?:\\.\\d{1,3}){3})/(\\d{1,2})$");
    private static final ObjectMapper SCAN_JSON = new ObjectMapper();

    /**
     * 扫描网段里的 AIBOX 盒子（只读）。
     * <p>
     * 对网段内每个地址做 TCP 探测（默认 11223），端口开着再调盒子只读接口
     * {@code POST /containers {"opType":"info","status":"all"}} 确认是盒子并取设备数量；
     * <b>不会创建/启动/停止任何容器</b>。只允许 RFC1918 私网、最多 512 个地址。
     */
    @PostMapping("/box/scan")
    public ResponseEntity<?> scanBoxes(@RequestBody(required = false) JsonNode body, HttpServletRequest req) {
        return guard(req, () -> {
            String cidr = body == null ? "" : body.path("cidr").asText("").trim();
            int port = body == null ? 11223 : body.path("port").asInt(11223);
            int bmcPort = body == null ? 80 : body.path("bmcPort").asInt(80);
            int timeoutMs = body == null ? 400 : body.path("timeoutMs").asInt(400);
            int concurrency = body == null ? 32 : body.path("concurrency").asInt(32);
            String bmcCookie = env.getProperty("mobile.c_arm_392000.bmc_cookie", "");
            Matcher m = CIDR.matcher(cidr);
            if (!m.matches()) throw bad("网段格式不对，例如 172.25.2.0/24");
            long base = ipToLong(m.group(1));
            int prefix = Integer.parseInt(m.group(2));
            if (prefix < 23 || prefix > 32) throw bad("网段太大或太小：只支持 /23 ~ /32（最多 512 个地址）");
            if (!isPrivate(base)) throw bad("只允许扫描内网地址（10/8、172.16/12、192.168/16）");
            if (port < 1 || port > 65535) throw bad("端口不对");
            int connectTimeout = Math.max(100, Math.min(3000, timeoutMs));
            int workers = Math.max(4, Math.min(64, concurrency));

            long size = 1L << (32 - prefix);
            long first = prefix >= 31 ? base : base + 1;
            long last = prefix >= 31 ? base + size - 1 : base + size - 2;
            List<String> ips = new ArrayList<>();
            for (long v = first; v <= last; v++) ips.add(longToIp(v));

            Set<String> existing = new HashSet<>(jdbc.queryForList(
                    "SELECT address FROM mobile_arm_server WHERE deleted=0", String.class));

            ExecutorService pool = Executors.newFixedThreadPool(workers);
            try {
                List<Future<Map<String, Object>>> futures = new ArrayList<>();
                for (String ip : ips) futures.add(pool.submit(() -> probeBox(ip, port, bmcPort, connectTimeout, bmcCookie)));
                List<Map<String, Object>> boxes = new ArrayList<>();
                for (Future<Map<String, Object>> f : futures) {
                    try {
                        Map<String, Object> r = f.get();
                        if (r != null) boxes.add(r);
                    } catch (Exception ignored) {
                        // 单个地址探测失败不影响整体
                    }
                }
                boxes.sort(Comparator.comparing(b -> ipToLong(String.valueOf(b.get("ip")))));
                boxes.forEach(b -> b.put("exists", existing.contains(b.get("ip"))));
                Map<String, Object> out = new LinkedHashMap<>();
                out.put("cidr", cidr);
                out.put("scanned", ips.size());
                out.put("boxes", boxes);
                log.info("盒子扫描完成：{} 个地址，发现 {} 台", ips.size(), boxes.size());
                return out;
            } finally {
                pool.shutdownNow();
            }
        });
    }

    /** 单个地址：先按 AIBOX（11223）识别，再按 BMC（默认 80）识别；都不是返回 null。 */
    private static Map<String, Object> probeBox(String ip, int aiboxPort, int bmcPort, int connectTimeout, String bmcCookie) {
        Map<String, Object> aibox = probeAibox(ip, aiboxPort, connectTimeout);
        if (aibox != null) return aibox;
        return probeBmc(ip, bmcPort, connectTimeout, bmcCookie);
    }

    private static boolean tcpOpen(String ip, int port, int timeoutMs) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(ip, port), timeoutMs);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** AIBOX：POST /containers {"opType":"info"} 是只读查询，返回设备列表。 */
    private static Map<String, Object> probeAibox(String ip, int port, int connectTimeout) {
        if (!tcpOpen(ip, port, connectTimeout)) return null;
        try {
            HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
            HttpRequest request = HttpRequest.newBuilder(URI.create("http://" + ip + ":" + port + "/containers"))
                    .timeout(Duration.ofSeconds(4))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"opType\":\"info\",\"status\":\"all\"}"))
                    .build();
            HttpResponse<String> resp = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() / 100 != 2) return null;
            JsonNode root = SCAN_JSON.readTree(resp.body());
            if (!"0".equals(root.path("code").asText(""))) return null;
            String info = root.path("info").asText("");
            int devices = 0;
            String trimmed = info.trim();
            if (trimmed.startsWith("[")) {
                String cleaned = trimmed.replace("\\n\\t\\t\\", "").replace("\\n\\t", "").replace("\\n", "");
                JsonNode arr = SCAN_JSON.readTree(cleaned);
                if (arr.isArray()) devices = arr.size();
            }
            return box(ip, "AIBOX_L02", devices, port);
        } catch (Exception e) {
            // 端口开着但不是 AIBOX
            return null;
        }
    }

    /**
     * BMC 盒子（默认 80 端口）：
     * <ul>
     *   <li>C_ARM_392000：{@code GET /bmc/board/list} 返回 JSON code=0（需要配置 BMC cookie）；</li>
     *   <li>ARM_3588：{@code GET /cgi-bin/bmcc.cgi?getnodes} 返回 JSON/数组。</li>
     * </ul>
     * 只读接口，不做任何重启/操作。
     */
    private static Map<String, Object> probeBmc(String ip, int bmcPort, int connectTimeout, String cookie) {
        if (!tcpOpen(ip, bmcPort, connectTimeout)) return null;
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://" + ip + ":" + bmcPort
                            + "/bmc/board/list?pageNo=0&pageSize=100"))
                    .timeout(Duration.ofSeconds(3));
            if (cookie != null && !cookie.isBlank()) b.header("Cookie", cookie);
            HttpResponse<String> resp = client.send(b.GET().build(), HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() / 100 == 2) {
                String body = resp.body() == null ? "" : resp.body().trim();
                if (body.startsWith("{")) {
                    JsonNode root = SCAN_JSON.readTree(body);
                    if (root.path("code").asInt(-1) == 0) {
                        JsonNode data = root.path("data");
                        int devices = 0;
                        if (data.isArray()) devices = data.size();
                        else if (data.path("records").isArray()) devices = data.path("records").size();
                        else if (data.hasNonNull("total")) devices = data.path("total").asInt(0);
                        return box(ip, "C_ARM_392000", devices, bmcPort);
                    }
                }
            }
        } catch (Exception ignored) {
            // 不是 392000，继续试 3588
        }
        try {
            HttpResponse<String> resp = client.send(HttpRequest.newBuilder(URI.create("http://" + ip + ":" + bmcPort
                            + "/cgi-bin/bmcc.cgi?getnodes"))
                    .timeout(Duration.ofSeconds(3)).GET().build(), HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() / 100 == 2) {
                String body = resp.body() == null ? "" : resp.body().trim();
                if (body.startsWith("{") || body.startsWith("[")) {
                    int devices = 0;
                    try {
                        JsonNode root = SCAN_JSON.readTree(body);
                        if (root.isArray()) devices = root.size();
                        else if (root.path("data").isArray()) devices = root.path("data").size();
                    } catch (Exception ignored) {
                        // 计数失败不影响识别
                    }
                    return box(ip, "ARM_3588", devices, bmcPort);
                }
            }
        } catch (Exception ignored) {
            // 不是 3588
        }
        return null;
    }

    private static Map<String, Object> box(String ip, String type, int devices, int port) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ip", ip);
        m.put("type", type);
        m.put("devices", devices);
        m.put("port", port);
        return m;
    }

    private static long ipToLong(String ip) {
        String[] parts = ip.split("\\.");
        long v = 0;
        for (String p : parts) {
            int n = Integer.parseInt(p);
            if (n < 0 || n > 255) throw bad("IP 不合法：" + ip);
            v = (v << 8) | n;
        }
        return v & 0xFFFFFFFFL;
    }

    private static String longToIp(long v) {
        return ((v >> 24) & 0xFF) + "." + ((v >> 16) & 0xFF) + "." + ((v >> 8) & 0xFF) + "." + (v & 0xFF);
    }

    private static boolean isPrivate(long v) {
        long a = (v >> 24) & 0xFF;
        if (a == 10) return true;
        if (a == 172) {
            long b = (v >> 16) & 0xFF;
            return b >= 16 && b <= 31;
        }
        return a == 192 && ((v >> 16) & 0xFF) == 168;
    }

    // ------------------------------------------------------------------

    private static List<String> strings(JsonNode body, String field) {
        List<String> out = new ArrayList<>();
        JsonNode a = body == null ? null : body.get(field);
        if (a != null && a.isArray()) {
            for (JsonNode n : a) {
                String s = n.asText("").trim();
                if (!s.isEmpty() && out.size() < 100) out.add(s);
            }
        }
        return out;
    }

    private static List<Long> longs(JsonNode body, String field) {
        List<Long> out = new ArrayList<>();
        JsonNode a = body == null ? null : body.get(field);
        if (a != null && a.isArray()) {
            for (JsonNode n : a) {
                if (n.canConvertToLong()) {
                    long v = n.asLong();
                    if (v > 0 && out.size() < 100) out.add(v);
                }
            }
        }
        return out;
    }

    private static BusinessException bad(String m) { return new BusinessException(m); }

    private ResponseEntity<?> guard(HttpServletRequest req, Supplier<Object> body) {
        if (!LiteRuntimeSwitchController.isLoopback(req)) return error(403, "只允许本机访问");
        try {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", 200);
            m.put("msg", "ok");
            m.put("data", body.get());
            return ResponseEntity.ok(m);
        } catch (BusinessException | IllegalStateException e) {
            return error(400, e.getMessage());
        } catch (Exception e) {
            log.warn("设备录入接口失败：{}", e.getClass().getSimpleName());
            return error(500, "操作失败（" + e.getClass().getSimpleName() + "）");
        }
    }

    private static ResponseEntity<?> error(int code, String msg) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", code);
        m.put("msg", msg == null || msg.isBlank() ? "操作失败" : msg);
        return ResponseEntity.status(code == 403 ? 403 : code == 500 ? 500 : 400).body(m);
    }
}
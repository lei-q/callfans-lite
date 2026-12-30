package cn.callfans.admin.lite;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.function.Supplier;

/**
 * 投屏诊断与恢复（仅本机回环 + 已登录）：
 * <ul>
 *   <li>GET /lite/diagnostics/projection：adb 状态、当前实时投屏会话、目标设备可用性、最近投屏相关日志；</li>
 *   <li>POST /lite/diagnostics/projection/recover：关闭对应投屏会话（清理 scrcpy 进程与 adb forward）、
 *       清理连接失败/截图缓存、重启 adb 服务，并重新校验设备与截图是否恢复。</li>
 * </ul>
 * 供 CallFans AI 在投屏异常时诊断并恢复；不删除任何设备数据。
 */
@RestController
@RequestMapping("/lite/diagnostics/projection")
public class LiteProjectionController {
    private static final String[] LOG_KEYWORDS = {
            "scrcpy", "实时投屏", "投屏", "lite-stream", "stream-ticket", "videodecoder", "视频流",
            "adb forward", "deviceunavailable", "视频编码", "解码失败", "端服务"
    };

    private final ObjectProvider<LiteStreamService> streams;
    private final ObjectProvider<LiteDeviceScreenService> screen;
    private final ObjectProvider<LiteAdbDeviceService> adb;
    private final Path home;
    @Autowired(required = false)
    private cn.callfans.admin.lite.cluster.LiteClusterDeviceService clusterDevices;

    @Autowired
    public LiteProjectionController(ObjectProvider<LiteStreamService> streams,
                                    ObjectProvider<LiteDeviceScreenService> screen,
                                    ObjectProvider<LiteAdbDeviceService> adb,
                                    @Value("${callfans.home:${user.home}/.callfans}") String home) {
        this.streams = streams;
        this.screen = screen;
        this.adb = adb;
        this.home = Paths.get(home);
    }

    @GetMapping
    public ResponseEntity<?> status(@RequestParam(value = "deviceId", required = false) String deviceId,
                                    @RequestParam(value = "serial", required = false) String serial,
                                    HttpServletRequest req) {
        return guard(req, () -> statusInfo(deviceId, serial));
    }

    @PostMapping("/recover")
    public ResponseEntity<?> recover(@RequestBody(required = false) Map<String, Object> body, HttpServletRequest req) {
        return guard(req, () -> recoverInfo(body == null ? Map.of() : body));
    }

    // ------------------------------------------------------------------

    private Map<String, Object> statusInfo(String deviceIdParam, String serialParam) {
        Map<String, Object> out = new LinkedHashMap<>();
        LiteStreamService ss = streams.getIfAvailable();
        if (ss != null) out.put("streams", ss.stats());
        else out.put("streams", Map.of("available", false, "note", "本机实时投屏服务未启用"));

        Map<String, Object> adbInfo = new LinkedHashMap<>();
        LiteAdbDeviceService a = adb.getIfAvailable();
        String path = a == null ? null : a.locateAdb();
        adbInfo.put("installed", path != null);
        if (path != null) {
            adbInfo.put("adbPath", path);
            adbInfo.put("dedicatedPort", a.dedicatedPort());
            adbInfo.put("version", firstLine(a.run(4, path, "version")));
            adbInfo.put("devicesOutput", sanitize(a.run(6, path, "devices", "-l"), 3000));
        } else {
            adbInfo.put("note", "没有找到 adb，请先到 高性能设置 → 运行环境 安装 adb");
        }
        out.put("adb", adbInfo);

        Map<String, Object> device = new LinkedHashMap<>();
        Long deviceId = parseLong(deviceIdParam);
        LiteDeviceScreenService scr = screen.getIfAvailable();
        if (deviceId != null && deviceId > 0 && isSharedClusterDevice(deviceId)) {
            // 集群共享设备的投屏由归属节点执行，本机 adb 检查/恢复都不适用
            device.put("deviceId", String.valueOf(deviceId));
            device.put("shared", true);
            device.put("available", true);
            device.put("note", "集群共享设备由归属节点提供投屏，本机不执行 adb 检查");
        } else if (deviceId != null && deviceId > 0) {
            device.put("deviceId", String.valueOf(deviceId));
            if (scr == null) {
                device.put("available", false);
                device.put("error", "本机投屏服务未启用");
            } else {
                String rawSerial = scr.serialRecord(deviceId);
                if (!rawSerial.isBlank()) device.put("serial", rawSerial);
                try {
                    LiteDeviceScreenService.Target t = scr.serialOf(deviceId);
                    device.put("available", true);
                    device.put("serial", t.serial());
                    device.put("dedicated", t.dedicated());
                } catch (LiteDeviceScreenService.DeviceUnavailable e) {
                    device.put("available", false);
                    device.put("error", e.getMessage());
                } catch (Exception e) {
                    device.put("available", false);
                    device.put("error", "设备检查失败：" + e.getClass().getSimpleName());
                }
            }
        } else if (serialParam != null && !serialParam.isBlank()) {
            String serial = serialParam.trim();
            device.put("serial", serial);
            if (a == null || path == null) {
                device.put("available", false);
                device.put("error", "还没有可用的 adb");
            } else {
                String state = a.run(6, path, "-s", serial, "get-state");
                device.put("state", state == null ? "" : state.trim());
                device.put("available", state != null && state.contains("device"));
                if (!Boolean.TRUE.equals(device.get("available")))
                    device.put("error", state == null ? "adb 获取设备状态超时" : "设备状态：" + state.trim());
            }
        }
        if (!device.isEmpty()) out.put("device", device);
        out.put("recentProjectionLogs", recentProjectionLogs());
        return out;
    }

    private Map<String, Object> recoverInfo(Map<String, Object> body) {
        List<String> actions = new ArrayList<>();
        Map<String, Object> out = new LinkedHashMap<>();
        Long deviceId = parseLong(str(body.get("deviceId")));
        String serial = str(body.get("serial")).trim();
        if (deviceId != null && deviceId > 0 && isSharedClusterDevice(deviceId)) {
            Map<String, Object> sharedOut = new LinkedHashMap<>();
            sharedOut.put("success", false);
            sharedOut.put("actions", List.of("共享设备不在本机执行 adb 操作，未重启本机 adb"));
            sharedOut.put("streamsClosed", 0);
            sharedOut.put("adbRestarted", false);
            sharedOut.put("deviceId", String.valueOf(deviceId));
            sharedOut.put("failureReason", "该设备是集群共享设备，投屏由归属节点提供");
            sharedOut.put("message", "投屏恢复未完全成功：该设备是集群共享设备，投屏由归属节点提供；请确认归属节点在线或由归属节点重新打开投屏");
            return sharedOut;
        }
        String failureReason = "";
        boolean deviceOk = true;
        int streamsClosed = 0;
        boolean adbRestarted = false;
        Boolean screenshotOk = null;

        LiteDeviceScreenService scr = screen.getIfAvailable();
        LiteAdbDeviceService a = adb.getIfAvailable();
        LiteStreamService ss = streams.getIfAvailable();

        if (serial.isBlank() && deviceId != null && deviceId > 0 && scr != null) {
            serial = scr.serialRecord(deviceId);
        }

        // 1) 重置实时投屏会话（关闭 scrcpy 服务端进程并清理 adb forward，下次打开重新启动）
        if (ss != null) {
            streamsClosed = ss.resetSessions(serial.isBlank() ? null : serial);
            if (streamsClosed > 0) {
                actions.add("关闭了 " + streamsClosed + " 路投屏会话（设备端 scrcpy 服务与 adb forward 已清理，下次打开会自动重启）");
            } else {
                actions.add("当前没有需要关闭的投屏会话（" + (serial.isBlank() ? "全部设备" : serial) + "）");
            }
        }

        // 2) 清理连接失败缓存与截图缓存，让下一次取流重新连接
        if (scr != null) {
            scr.resetRuntimeCache(serial.isBlank() ? null : serial);
            actions.add("已清理设备连接失败缓存与截图缓存");
        }

        // 3) 重启 adb 服务（含 Lite 专用端口）
        boolean restartAdb = !Boolean.FALSE.equals(body.get("restartAdb"))
                && !"false".equalsIgnoreCase(str(body.get("restartAdb")));
        String path = a == null ? null : a.locateAdb();
        if (restartAdb) {
            if (path == null) {
                failureReason = "还没有可用的 adb，无法重启 adb 服务";
                actions.add("adb 未安装，跳过重启 adb 服务");
            } else {
                a.run(8, path, "kill-server");
                a.run(8, path, "start-server");
                a.run(8, true, path, "kill-server");
                a.run(8, true, path, "start-server");
                adbRestarted = true;
                actions.add("已重启 adb 服务（包含 Lite 专用端口）");
            }
        }

        // 4) 校验设备与截图是否恢复
        Map<String, Object> device = new LinkedHashMap<>();
        if (deviceId != null && deviceId > 0 && scr != null) {
            device.put("deviceId", deviceId);
            try {
                LiteDeviceScreenService.Target t = scr.serialOf(deviceId);
                if (serial.isBlank()) serial = t.serial();
                device.put("available", true);
                device.put("serial", t.serial());
                device.put("dedicated", t.dedicated());
                try {
                    scr.screen(deviceId, 360, 50);
                    screenshotOk = true;
                    device.put("screenshotOk", true);
                    actions.add("设备截图校验通过");
                } catch (Exception se) {
                    screenshotOk = false;
                    device.put("screenshotOk", false);
                    device.put("screenshotError", se instanceof LiteDeviceScreenService.DeviceUnavailable ? se.getMessage() : se.getClass().getSimpleName());
                    deviceOk = false;
                    if (failureReason.isBlank()) failureReason = "设备已连接但截图验证失败：" + device.get("screenshotError");
                }
            } catch (LiteDeviceScreenService.DeviceUnavailable e) {
                device.put("available", false);
                device.put("error", e.getMessage());
                deviceOk = false;
                if (failureReason.isBlank()) failureReason = "设备仍不可用：" + e.getMessage();
            } catch (Exception e) {
                device.put("available", false);
                device.put("error", "设备检查失败：" + e.getClass().getSimpleName());
                deviceOk = false;
                if (failureReason.isBlank()) failureReason = "设备检查失败：" + e.getClass().getSimpleName();
            }
        } else if (!serial.isBlank()) {
            device.put("serial", serial);
            if (a == null || path == null) {
                device.put("available", false);
                deviceOk = false;
                if (failureReason.isBlank()) failureReason = "还没有可用的 adb";
            } else {
                String state = a.run(6, path, "-s", serial, "get-state");
                boolean ok = state != null && state.contains("device");
                device.put("available", ok);
                device.put("state", state == null ? "" : state.trim());
                if (!ok) {
                    deviceOk = false;
                    if (failureReason.isBlank()) failureReason = "设备仍不可用：" + (state == null ? "adb 获取设备状态超时" : state.trim());
                }
            }
        } else {
            device.put("scope", "all");
            actions.add("未指定设备，已按全部投屏会话执行恢复");
        }
        if (!device.isEmpty()) out.put("device", device);

        boolean success = deviceOk && failureReason.isBlank();
        out.put("success", success);
        out.put("actions", actions);
        out.put("streamsClosed", streamsClosed);
        out.put("adbRestarted", adbRestarted);
        if (deviceId != null) out.put("deviceId", String.valueOf(deviceId));
        if (!serial.isBlank()) out.put("serial", serial);
        if (screenshotOk != null) out.put("screenshotOk", screenshotOk);
        out.put("failureReason", failureReason);
        out.put("message", success
                ? "投屏环境已重置，请让用户重新打开投屏/放大窗口确认实时画面"
                : "投屏恢复未完全成功：" + failureReason);
        return out;
    }

    private boolean isSharedClusterDevice(long deviceId) {
        try { return clusterDevices != null && clusterDevices.isSharedDeviceId(deviceId); } catch (Exception e) { return false; }
    }

    private String recentProjectionLogs() {
        Path log = home.resolve("logs").resolve("backend-console.log");
        if (!Files.isRegularFile(log)) return "";
        try (RandomAccessFile raf = new RandomAccessFile(log.toFile(), "r")) {
            long len = raf.length();
            int read = (int) Math.min(len, 256 * 1024L);
            byte[] buf = new byte[read];
            raf.seek(len - read);
            raf.readFully(buf);
            String tail = new String(buf, StandardCharsets.UTF_8).replace("\r\n", "\n");
            String[] lines = tail.split("\n");
            List<String> hit = new ArrayList<>();
            for (String line : lines) {
                String clean = line.replaceAll("\\u001B\\[[0-9;]*m", "");
                String lower = clean.toLowerCase(Locale.ROOT);
                boolean match = false;
                for (String k : LOG_KEYWORDS) if (lower.contains(k)) { match = true; break; }
                if (!match) continue;
                String t = clean.strip();
                if (t.length() > 300) t = t.substring(0, 300) + "…";
                hit.add(t);
            }
            if (hit.isEmpty()) return "";
            List<String> lastHit = hit.subList(Math.max(0, hit.size() - 40), hit.size());
            String text = LiteDiagnosticsController.redact(String.join("\n", lastHit));
            return text.length() > 2500 ? "…" + text.substring(text.length() - 2500) : text;
        } catch (Exception e) {
            return "";
        }
    }

    private static String sanitize(String text, int max) {
        if (text == null) return "";
        String s = LiteDiagnosticsController.redact(text.strip());
        return s.length() > max ? s.substring(0, max) + "…" : s;
    }

    private static String firstLine(String text) {
        if (text == null) return "";
        int i = text.indexOf('\n');
        String s = i < 0 ? text : text.substring(0, i);
        return s.strip();
    }

    private static Long parseLong(String v) {
        if (v == null || v.isBlank()) return null;
        try { return Long.parseLong(v.trim()); } catch (NumberFormatException e) { return null; }
    }

    private static String str(Object o) { return o == null ? "" : String.valueOf(o); }

    private ResponseEntity<?> guard(HttpServletRequest req, Supplier<Object> body) {
        if (!LiteRuntimeSwitchController.isLoopback(req)) return error(403, "只允许本机访问");
        try {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", 200);
            m.put("msg", "ok");
            m.put("data", body.get());
            return ResponseEntity.ok(m);
        } catch (IllegalArgumentException e) {
            return error(400, e.getMessage());
        } catch (Exception e) {
            return error(500, "操作失败（" + e.getClass().getSimpleName() + "）");
        }
    }

    private static ResponseEntity<?> error(int code, String msg) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", code);
        m.put("msg", msg);
        return ResponseEntity.status(code).body(m);
    }
}

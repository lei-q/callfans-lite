package cn.callfans.admin.lite;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

/** 真机投屏与控制接口（需要登录；挂在 /social 下，和前端其它社媒接口同一前缀）。 */
@RestController
@RequestMapping("/social/lite/device")
@ConditionalOnProperty(name = "callfans.lite.usb.enabled", havingValue = "true", matchIfMissing = true)
public class LiteDeviceScreenController {
    private final LiteDeviceScreenService svc;
    private final LiteClipboardService clipboard;
    private final LiteStreamService streams;

    public LiteDeviceScreenController(LiteDeviceScreenService svc, LiteClipboardService clipboard, LiteStreamService streams) { this.svc = svc; this.clipboard = clipboard; this.streams = streams; }

    @GetMapping("/{id}/screen")
    public ResponseEntity<?> screen(@PathVariable long id, @RequestParam(defaultValue = "540") int w, @RequestParam(defaultValue = "65") int q) {
        try {
            LiteDeviceScreenService.Frame f = svc.screen(id, Math.max(0, Math.min(w, 2000)), q);
            return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG).cacheControl(CacheControl.noStore())
                    .header("X-Screen-Width", String.valueOf(f.nativeWidth())).header("X-Screen-Height", String.valueOf(f.nativeHeight()))
                    .header("Access-Control-Expose-Headers", "X-Screen-Width, X-Screen-Height").body(f.jpeg());
        } catch (LiteDeviceScreenService.DeviceUnavailable e) {
            return error(e.getMessage());
        }
    }

    @PostMapping("/{id}/input")
    public ResponseEntity<?> input(@PathVariable long id, @RequestBody Map<String, Object> body) {
        try {
            svc.input(id, String.valueOf(body.get("type")), body);
            return ResponseEntity.ok(Map.of("code", 200, "msg", "ok"));
        } catch (IllegalArgumentException | LiteDeviceScreenService.DeviceUnavailable e) {
            return error(e.getMessage());
        }
    }

    /** 实时投屏的一次性票据（用于 WebSocket 握手，30 秒有效）。size/fps 会被吸附到允许的档位。 */
    @PostMapping("/{id}/stream-ticket")
    public ResponseEntity<?> streamTicket(@PathVariable long id, @RequestParam(defaultValue = "720") int size, @RequestParam(defaultValue = "30") int fps) {
        try {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", 200);
            m.put("ticket", streams.issueTicket(id, size, fps));
            m.put("path", LiteStreamWebSocketConfig.PATH + id);
            return ResponseEntity.ok(m);
        } catch (LiteDeviceScreenService.DeviceUnavailable e) {
            return error(e.getMessage());
        }
    }

    /** 读设备剪贴板（「从设备复制出来」）。 */
    @GetMapping("/{id}/clipboard")
    public ResponseEntity<?> getClipboard(@PathVariable long id) {
        try {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", 200);
            m.put("text", clipboard.get(id));
            return ResponseEntity.ok(m);
        } catch (IllegalArgumentException | LiteDeviceScreenService.DeviceUnavailable e) {
            return error(e.getMessage());
        }
    }

    /** 写设备剪贴板；paste=true 时随后在设备当前焦点处粘贴（「从外面粘贴进设备」，支持中文和任意字符）。 */
    @PostMapping("/{id}/clipboard")
    public ResponseEntity<?> setClipboard(@PathVariable long id, @RequestBody Map<String, Object> body) {
        try {
            Object text = body.get("text");
            if (!(text instanceof String s)) throw new IllegalArgumentException("缺少文本 text");
            clipboard.set(id, s, Boolean.TRUE.equals(body.get("paste")));
            return ResponseEntity.ok(Map.of("code", 200, "msg", "ok"));
        } catch (IllegalArgumentException | LiteDeviceScreenService.DeviceUnavailable e) {
            return error(e.getMessage());
        }
    }

    private static ResponseEntity<Map<String, Object>> error(String msg) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", 409);
        m.put("msg", msg);
        return ResponseEntity.status(HttpStatus.CONFLICT).body(m);
    }
}

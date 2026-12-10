package cn.callfans.admin.lite;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 设备直播接口（需要登录）：状态、预览票据、开始/停止（设备写操作，前端已展示指令与参数并确认）、AV 插件安装升级。
 * 预览画面走 {@link LiteLiveWebSocketConfig} 里的 WebSocket（媒体请求带不上登录头，用票据鉴权）。
 */
@RestController
@RequestMapping("/social/lite/device")
@ConditionalOnProperty(name = "callfans.lite.usb.enabled", havingValue = "true", matchIfMissing = true)
public class LiteLiveController {
    private final LiteLiveService live;

    public LiteLiveController(LiteLiveService live) {
        this.live = live;
    }

    private interface Call { Object run(); }

    private static ResponseEntity<Map<String, Object>> wrap(Call c) {
        Map<String, Object> m = new LinkedHashMap<>();
        try {
            Object r = c.run();
            m.put("code", 200);
            m.put("msg", r instanceof String s ? s : "ok");
            if (r != null && !(r instanceof String)) m.put("data", r);
            return ResponseEntity.ok(m);
        } catch (IllegalArgumentException | LiteDeviceScreenService.DeviceUnavailable e) {
            m.put("code", 409);
            m.put("msg", e.getMessage());
            return ResponseEntity.status(HttpStatus.CONFLICT).body(m);
        } catch (Exception e) {
            m.put("code", 500);
            m.put("msg", e.getMessage() == null ? "直播操作失败" : e.getMessage());
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(m);
        }
    }

    /** 状态（只读）。key 是页面上当前填写的推流码：确认框里的指令必须和真正要执行的参数一致。 */
    @GetMapping("/{id}/live/status")
    public ResponseEntity<Map<String, Object>> status(@PathVariable long id,
                                                      @RequestParam(required = false) String key) {
        return wrap(() -> live.status(id, key));
    }

    /** 开始直播：body = { streamKey }。执行 dg av write，属于设备写操作。 */
    @PostMapping("/{id}/live/start")
    public ResponseEntity<Map<String, Object>> start(@PathVariable long id, @RequestBody(required = false) Map<String, Object> body) {
        String key = body == null ? null : String.valueOf(body.get("streamKey"));
        return wrap(() -> live.start(id, key));
    }

    /** 停止直播：执行 dg av close，属于设备写操作。 */
    @PostMapping("/{id}/live/stop")
    public ResponseEntity<Map<String, Object>> stop(@PathVariable long id) {
        return wrap(() -> live.stop(id));
    }

    /** 安装 / 升级 AV 插件：body = { op: 'install' | 'upgrade' }，属于设备写操作。 */
    @PostMapping("/{id}/live/av")
    public ResponseEntity<Map<String, Object>> av(@PathVariable long id, @RequestBody(required = false) Map<String, Object> body) {
        String op = body == null ? "install" : String.valueOf(body.get("op"));
        return wrap(() -> live.avPlugin(id, op));
    }

    /** 预览票据：页面拿 path 拼上 ws(s)://当前主机 去拉 FLV（只读）。 */
    @GetMapping("/{id}/live/preview")
    public ResponseEntity<Map<String, Object>> preview(@PathVariable long id, @RequestParam String key) {
        return wrap(() -> Map.of("path", "/lite-ws/live/" + live.issuePreviewTicket(id, key)));
    }
}
package cn.callfans.admin.lite;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/** 设备工具接口（需要登录）：即时操作、应用、安装 APK、文件管理。云机不走这里（它们有自己的云平台脚本接口）。 */
@RestController
@RequestMapping("/social/lite/device")
@ConditionalOnProperty(name = "callfans.lite.usb.enabled", havingValue = "true", matchIfMissing = true)
public class LiteDeviceToolsController {
    private final LiteDeviceToolsService tools;

    public LiteDeviceToolsController(LiteDeviceToolsService tools) { this.tools = tools; }

    private interface Call { Object run() throws Exception; }

    private static ResponseEntity<Map<String, Object>> wrap(Call c) {
        Map<String, Object> m = new LinkedHashMap<>();
        try {
            Object r = c.run();
            m.put("code", 200);
            m.put("msg", r instanceof String s ? s : "ok");
            if (r != null && !(r instanceof String)) m.put("data", r);
            return ResponseEntity.ok(m);
        } catch (LiteDeviceToolsService.BadRequest | LiteDeviceScreenService.DeviceUnavailable e) {
            m.put("code", 409); m.put("msg", e.getMessage());
            return ResponseEntity.status(HttpStatus.CONFLICT).body(m);
        } catch (Exception e) {
            m.put("code", 500); m.put("msg", "操作失败：" + e.getClass().getSimpleName());
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(m);
        }
    }

    @PostMapping("/{id}/action")
    public ResponseEntity<Map<String, Object>> action(@PathVariable long id, @RequestBody Map<String, Object> body) {
        return wrap(() -> tools.action(id, String.valueOf(body.get("op")), body));
    }

    @GetMapping("/{id}/apps")
    public ResponseEntity<Map<String, Object>> apps(@PathVariable long id, @RequestParam(defaultValue = "false") boolean system) {
        return wrap(() -> tools.apps(id, system));
    }

    @PostMapping("/{id}/apk")
    public ResponseEntity<Map<String, Object>> apk(@PathVariable long id, @RequestParam("file") MultipartFile file) {
        return wrap(() -> {
            String name = LiteDeviceToolsService.cleanFileName(file.getOriginalFilename());
            if (!name.toLowerCase().endsWith(".apk")) throw new LiteDeviceToolsService.BadRequest("只能安装 .apk 文件");
            Path tmp = Files.createTempFile("lite-apk-", ".apk");
            try {
                file.transferTo(tmp);
                return tools.installApk(id, tmp);
            } finally { Files.deleteIfExists(tmp); }
        });
    }

    // ---- 文件管理

    @GetMapping("/{id}/files")
    public ResponseEntity<Map<String, Object>> list(@PathVariable long id, @RequestParam String path) {
        return wrap(() -> tools.list(id, path));
    }

    @GetMapping("/{id}/files/download")
    public ResponseEntity<StreamingResponseBody> download(@PathVariable long id, @RequestParam String path) {
        String p = LiteDeviceToolsService.cleanPath(path);
        String name = p.substring(p.lastIndexOf('/') + 1);
        if (name.isEmpty()) name = "download";
        StreamingResponseBody body = out -> {
            try { tools.download(id, p, out); } catch (IOException e) { /* 客户端取消 */ }
        };
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(name, StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.APPLICATION_OCTET_STREAM).body(body);
    }

    @PostMapping("/{id}/files/upload")
    public ResponseEntity<Map<String, Object>> upload(@PathVariable long id, @RequestParam String dir, @RequestParam("file") MultipartFile file) {
        return wrap(() -> {
            String name = LiteDeviceToolsService.cleanFileName(file.getOriginalFilename());
            Path tmpDir = Files.createTempDirectory("lite-up-");
            Path tmp = tmpDir.resolve(name);
            try {
                file.transferTo(tmp);
                tools.upload(id, dir, name, tmp);
                return "已上传 " + name;
            } finally { Files.deleteIfExists(tmp); Files.deleteIfExists(tmpDir); }
        });
    }

    @PostMapping("/{id}/files/mkdir")
    public ResponseEntity<Map<String, Object>> mkdir(@PathVariable long id, @RequestBody Map<String, Object> body) {
        return wrap(() -> { tools.mkdir(id, String.valueOf(body.get("path"))); return "已新建文件夹"; });
    }

    @PostMapping("/{id}/files/delete")
    public ResponseEntity<Map<String, Object>> delete(@PathVariable long id, @RequestBody Map<String, Object> body) {
        return wrap(() -> { tools.delete(id, String.valueOf(body.get("path"))); return "已删除"; });
    }

    @PostMapping("/{id}/files/rename")
    public ResponseEntity<Map<String, Object>> rename(@PathVariable long id, @RequestBody Map<String, Object> body) {
        return wrap(() -> { tools.rename(id, String.valueOf(body.get("path")), String.valueOf(body.get("name"))); return "已重命名"; });
    }
}

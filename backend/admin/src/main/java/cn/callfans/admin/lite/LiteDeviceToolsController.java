package cn.callfans.admin.lite;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/** 设备工具接口（需要登录）：即时操作、应用、安装 APK、文件上传（固定到相册目录）。云机不走这里（它们有自己的云平台脚本接口）。 */
@RestController
@RequestMapping("/social/lite/device")
@ConditionalOnProperty(name = "callfans.lite.usb.enabled", havingValue = "true", matchIfMissing = true)
public class LiteDeviceToolsController {
    private final LiteDeviceToolsService tools;
    private final LiteApkLibrary apks;

    public LiteDeviceToolsController(LiteDeviceToolsService tools, LiteApkLibrary apks) {
        this.tools = tools;
        this.apks = apks;
    }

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

    /**
     * 上传安装包：先存进「历史」（同一个包按 sha256 去重），再装到当前设备。
     * appName/packageName/versionName/appIcon 由前端解析 APK 得到，只做展示用，缺失也能用。
     */
    @PostMapping("/{id}/apk")
    public ResponseEntity<Map<String, Object>> apk(@PathVariable long id,
                                                   @RequestParam("file") MultipartFile file,
                                                   @RequestParam(required = false) String appName,
                                                   @RequestParam(required = false) String packageName,
                                                   @RequestParam(required = false) String versionName,
                                                   @RequestParam(required = false) String appIcon) {
        return wrap(() -> {
            String name = LiteDeviceToolsService.cleanFileName(file.getOriginalFilename());
            if (!name.toLowerCase().endsWith(".apk")) throw new LiteDeviceToolsService.BadRequest("只能安装 .apk 文件");
            Path tmp = Files.createTempFile("lite-apk-", ".apk");
            try {
                file.transferTo(tmp);
                LiteApkLibrary.Apk apk = apks.save(tmp, name, appName, packageName, versionName, appIcon);
                String msg = tools.installApk(id, apks.file(apk.id));
                apks.used(apk.id);
                return msg;
            } finally { Files.deleteIfExists(tmp); }
        });
    }

    // ---- 安装包历史 / 常用 App（本机，不依赖设备在线）

    @GetMapping("/apk-library")
    public ResponseEntity<Map<String, Object>> apkLibrary() {
        return wrap(() -> Map.of("often", apks.often(), "all", apks.list()));
    }

    @PostMapping("/apk-library/{libId}/often")
    public ResponseEntity<Map<String, Object>> apkOften(@PathVariable String libId, @RequestBody Map<String, Object> body) {
        return wrap(() -> {
            boolean often = !(body.get("often") instanceof Boolean b) || b;
            apks.setOften(libId, often);
            return often ? "已设为常用 App" : "已取消常用";
        });
    }

    @PostMapping("/{id}/apk-library/{libId}/install")
    public ResponseEntity<Map<String, Object>> apkInstall(@PathVariable long id, @PathVariable String libId) {
        return wrap(() -> {
            String msg = tools.installApk(id, apks.file(libId));
            apks.used(libId);
            return msg;
        });
    }

    @DeleteMapping("/apk-library/{libId}")
    public ResponseEntity<Map<String, Object>> apkDelete(@PathVariable String libId) {
        return wrap(() -> { apks.delete(libId); return "已从历史中删除"; });
    }

    // ---- 文件上传（只保留上传到相册，不提供目录浏览/下载/建目录/删除/重命名）

    @PostMapping("/{id}/files/upload")
    public ResponseEntity<Map<String, Object>> upload(@PathVariable long id, @RequestParam("file") MultipartFile file) {
        return wrap(() -> {
            String name = LiteDeviceToolsService.cleanFileName(file.getOriginalFilename());
            Path tmpDir = Files.createTempDirectory("lite-up-");
            Path tmp = tmpDir.resolve(name);
            try {
                file.transferTo(tmp);
                String remote = tools.uploadToGallery(id, name, tmp);
                return "已上传到手机相册：" + remote;
            } finally { Files.deleteIfExists(tmp); Files.deleteIfExists(tmpDir); }
        });
    }
}

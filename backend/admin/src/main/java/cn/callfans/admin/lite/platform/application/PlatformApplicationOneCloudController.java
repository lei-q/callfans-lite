package cn.callfans.admin.lite.platform.application;

import cn.callfans.framework.local.LocalMenuService;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Platform「应用管理」里新增的应用要在 OneCloud 授权后才展示菜单：
 * 这里给出该应用的 OneCloud 权限码，并提供「已在 OneCloud 启用」开关（个人账号读不到权限快照，靠它判断；企业账号按真实权限快照）。
 * 随包菜单目录里已有的应用（TikTok 等）不需要这套，返回 builtin=true。
 */
@RestController
@RequestMapping("/platform/application/management")
public class PlatformApplicationOneCloudController {
    private final LocalMenuService menus;
    private final JdbcTemplate jdbc;

    public PlatformApplicationOneCloudController(LocalMenuService menus, JdbcTemplate jdbc) { this.menus = menus; this.jdbc = jdbc; }

    /** 全部「需要 OneCloud 授权」的应用：{应用ID: {code, menuId, enabled}}。 */
    @GetMapping("/onecloud")
    public ResponseEntity<Map<String, Object>> list() {
        Map<String, Object> data = new LinkedHashMap<>();
        for (var d : menus.dynamicApps()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", LocalMenuService.permissionCode(d.appId()));
            m.put("menuId", d.menuId());
            m.put("enabled", d.onecloudEnabled());
            data.put(String.valueOf(d.appId()), m);
        }
        return ResponseEntity.ok(Map.of("code", 200, "data", data));
    }

    @PostMapping("/{id}/onecloud/{enabled}")
    public ResponseEntity<Map<String, Object>> set(@PathVariable long id, @PathVariable int enabled) {
        boolean dynamic = menus.dynamicApps().stream().anyMatch(d -> d.appId() == id);
        if (!dynamic) return ResponseEntity.badRequest().body(Map.of("code", 400, "msg", "该应用的菜单已随安装包提供，不需要在 OneCloud 单独启用"));
        if (enabled != 0 && enabled != 1) return ResponseEntity.badRequest().body(Map.of("code", 400, "msg", "参数不合法"));
        jdbc.update("UPDATE social_application_management SET onecloud_enabled = ? WHERE id = ?", enabled, id);
        return ResponseEntity.ok(Map.of("code", 200, "msg", "ok"));
    }
}

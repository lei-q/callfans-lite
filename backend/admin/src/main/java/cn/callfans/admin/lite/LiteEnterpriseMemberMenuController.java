package cn.callfans.admin.lite;

import cn.callfans.commons.utils.SecurityUtils;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 企业管理员给本企业成员分配菜单（头像下拉菜单「成员菜单」入口）。
 * 所有请求由本机后端使用当前企业账号令牌代理到 OneCloud 外部接口，前端不接触平台令牌；
 * 平台返回的 400/401/403/404 按原状态码返回，前端按状态码展示提示。
 */
@RestController
@RequestMapping("/lite/enterprise/member-menus")
public class LiteEnterpriseMemberMenuController {
    private final LiteEnterpriseMembersService service;

    public LiteEnterpriseMemberMenuController(LiteEnterpriseMembersService service) {
        this.service = service;
    }

    @GetMapping("/members")
    public Map<String, Object> members() {
        return ok(service.members(SecurityUtils.getUserId()));
    }

    @GetMapping("/catalog")
    public Map<String, Object> catalog() {
        return ok(service.catalog(SecurityUtils.getUserId()));
    }

    @GetMapping("/members/{memberRef}/permissions")
    public Map<String, Object> memberPermissions(@PathVariable("memberRef") String memberRef) {
        return ok(service.memberPermissions(SecurityUtils.getUserId(), memberRef));
    }

    @PutMapping("/members/{memberRef}/permissions")
    public Map<String, Object> saveMemberPermissions(@PathVariable("memberRef") String memberRef,
                                                     @RequestBody Map<String, Object> body) {
        return ok(service.saveMemberPermissions(SecurityUtils.getUserId(), memberRef, body));
    }

    @ExceptionHandler(LiteEnterpriseException.class)
    public ResponseEntity<Map<String, Object>> onEnterpriseError(LiteEnterpriseException e) {
        int status = e.getStatus() <= 0 ? 400 : e.getStatus();
        HttpStatus resolved = HttpStatus.resolve(status);
        if (resolved == null) resolved = HttpStatus.BAD_GATEWAY;
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", status);
        body.put("msg", e.getMessage() == null ? "操作失败" : e.getMessage());
        body.put("data", null);
        return ResponseEntity.status(resolved).body(body);
    }

    private static Map<String, Object> ok(Object data) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("code", 200);
        r.put("msg", "操作成功");
        r.put("data", data);
        return r;
    }
}

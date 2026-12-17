package cn.callfans.admin.lite.team;

import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.commons.utils.SecurityUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 成员端「把主机资源拉到本机」的本机接口（始终走本机，不被主机模式转发）：
 * <ul>
 *   <li>{@code POST /social/team/host/pull/list}：列出当前启用主机上可拉取的账号 / 代理 / 设备；</li>
 *   <li>{@code POST /social/team/host/pull}：把选中的资源复制进本机库并分配给当前本机用户。</li>
 * </ul>
 */
@RestController
public class LiteTeamPullController {
    private static final Logger log = LoggerFactory.getLogger(LiteTeamPullController.class);
    private final LiteTeamPullService pull;

    public LiteTeamPullController(LiteTeamPullService pull) {
        this.pull = pull;
    }

    @PostMapping("/social/team/host/pull/list")
    public AjaxResult<?> list(@RequestBody(required = false) Map<String, Object> body) {
        Long uid = currentUserId();
        if (uid == null) return AjaxResult.error(401, "请先登录");
        try {
            String type = body == null || body.get("type") == null ? null : String.valueOf(body.get("type"));
            String keyword = body == null || body.get("keyword") == null ? null : String.valueOf(body.get("keyword"));
            int page = intOf(body == null ? null : body.get("current"), 1);
            int size = intOf(body == null ? null : body.get("size"), 50);
            return AjaxResult.success(pull.list(uid, type, keyword, page, size));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return AjaxResult.error(e.getMessage());
        } catch (Exception e) {
            log.warn("拉取资源列表失败：{}", e.toString());
            return AjaxResult.error("读取可拉取资源失败：" + e.getClass().getSimpleName());
        }
    }

    @PostMapping("/social/team/host/pull")
    public AjaxResult<?> pull(@RequestBody Map<String, Object> body) {
        Long uid = currentUserId();
        if (uid == null) return AjaxResult.error(401, "请先登录");
        try {
            String type = body == null || body.get("type") == null ? null : String.valueOf(body.get("type"));
            List<Long> ids = parseIds(body == null ? null : body.get("ids"));
            return AjaxResult.success(pull.pull(uid, type, ids));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return AjaxResult.error(e.getMessage());
        } catch (Exception e) {
            log.warn("拉取主机资源到本机失败：{}", e.toString());
            return AjaxResult.error("拉到本机失败：" + e.getClass().getSimpleName());
        }
    }

    private static Long currentUserId() {
        try { return SecurityUtils.getUserId(); } catch (Exception e) { return null; }
    }

    private static int intOf(Object o, int def) {
        if (o instanceof Number n) return n.intValue();
        if (o instanceof String s && !s.isBlank()) {
            try { return Integer.parseInt(s.trim()); } catch (NumberFormatException ignored) { }
        }
        return def;
    }

    private static List<Long> parseIds(Object raw) {
        List<Long> out = new ArrayList<>();
        if (raw instanceof List<?> list) {
            for (Object x : list) {
                Long id = null;
                if (x instanceof Number n) id = n.longValue();
                else if (x instanceof String s && s.trim().matches("\\d{1,18}")) id = Long.parseLong(s.trim());
                if (id == null || id <= 0) throw new IllegalArgumentException("资源 id 不合法");
                out.add(id);
            }
        }
        if (out.isEmpty()) throw new IllegalArgumentException("请选择要拉到本机的资源");
        return out;
    }
}

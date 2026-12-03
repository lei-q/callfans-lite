package cn.callfans.admin.lite.platform.notify;

import jakarta.servlet.http.HttpServletRequest;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * Platform 项目「飞书管理」：接口路径与 platform 一致（{@code /platform/config/notify/**}），成功码 100000。
 * 不回显 webhook / 签名密钥 / App Secret；需要登录（SecurityConfig 默认 authenticated）。
 */
@RestController
@RequestMapping("/platform/config/notify")
public class NotifyChannelController {
    private static final Log log = LogFactory.getLog(NotifyChannelController.class);

    private final NotifyChannelService channels;
    private final NotifyDispatchService dispatch;

    public NotifyChannelController(NotifyChannelService channels, NotifyDispatchService dispatch) {
        this.channels = channels;
        this.dispatch = dispatch;
    }

    @GetMapping("/channels")
    public NotifyResult<List<Map<String, Object>>> list(@RequestParam(required = false) String scope) {
        return NotifyResult.ok(channels.list(scope));
    }

    @GetMapping("/channel/{id}")
    public NotifyResult<Map<String, Object>> detail(@PathVariable long id) {
        return NotifyResult.ok(channels.detail(id));
    }

    @PostMapping("/channel")
    public NotifyResult<Long> save(@RequestBody NotifyChannelService.ChannelSaveDTO dto, HttpServletRequest request) {
        return NotifyResult.ok(channels.save(dto, request));
    }

    @DeleteMapping("/channel/{id}")
    public NotifyResult<Void> delete(@PathVariable long id, HttpServletRequest request) {
        channels.delete(id, request);
        return NotifyResult.ok();
    }

    @PostMapping("/rule/batch")
    public NotifyResult<Void> saveRules(@RequestBody NotifyChannelService.RuleBatchDTO dto, HttpServletRequest request) {
        channels.saveRules(dto, request);
        return NotifyResult.ok();
    }

    @PostMapping("/log/page")
    public NotifyResult<Map<String, Object>> logs(@RequestBody NotifyChannelService.LogQueryDTO query) {
        return NotifyResult.ok(channels.pageLogs(query));
    }

    @GetMapping("/events")
    public NotifyResult<List<Map<String, Object>>> events() {
        return NotifyResult.ok(channels.listEvents());
    }

    /** 测试发送：只有用户在页面上点击「发送消息」才会调用；同步执行、不重试、超时 4 秒。 */
    @PostMapping("/channel/{id}/test")
    public NotifyResult<Void> test(@PathVariable long id, HttpServletRequest request) {
        dispatch.sendTest(id, request);
        return NotifyResult.ok();
    }

    @PostMapping("/log/{id}/resend")
    public NotifyResult<Void> resend(@PathVariable long id, HttpServletRequest request) {
        dispatch.resend(id, request);
        return NotifyResult.ok();
    }

    @GetMapping("/app")
    public NotifyResult<Map<String, Object>> getApp() {
        return NotifyResult.ok(channels.getAppConfig());
    }

    @PutMapping("/app")
    public NotifyResult<Void> saveApp(@RequestBody NotifyChannelService.AppConfigDTO dto) {
        channels.saveAppConfig(dto);
        return NotifyResult.ok();
    }

    @ExceptionHandler(NotifyBizException.class)
    public NotifyResult<Void> onBiz(NotifyBizException e) {
        return NotifyResult.fail(e.getCode(), e.getMessage());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public NotifyResult<Void> onBadBody(HttpMessageNotReadableException e) {
        return NotifyResult.fail(NotifyBizException.BAD_PARAM, "请求内容格式不对");
    }

    /** 兜底：返回 500050（不是 401，避免前端误判成登录失效）；日志只记异常类型，避免把请求内容带进日志。 */
    @ExceptionHandler(Exception.class)
    public NotifyResult<Void> onOther(Exception e) {
        log.warn("飞书通知接口异常：" + e.getClass().getName());
        return NotifyResult.fail(NotifyBizException.UNKNOWN, "服务异常，请稍后重试");
    }
}

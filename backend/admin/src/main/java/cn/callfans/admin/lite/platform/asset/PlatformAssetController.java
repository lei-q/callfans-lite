package cn.callfans.admin.lite.platform.asset;

import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.*;

/**
 * Platform 资产类接口（{@code /platform/asset/*}，前端 platformClient 的前缀 /platform）。
 * 路径、请求体、返回体与 platform 的 AssociationCenterController 一致：成功 {@code {code:100000,msg,data}}，失败 {@code {code,msg}}。
 * 业务实现见 {@link PlatformAssetService}。
 */
@RestController
@RequestMapping("/platform/asset")
public class PlatformAssetController {
    private static final Logger log = LoggerFactory.getLogger(PlatformAssetController.class);
    private static final int SUCCESS = 100000;

    private final PlatformAssetService svc;
    private final PlatformAutoAssociateLogService autoAssociateLog;
    private final PlatformAssociationEnableTaskService enableTaskService;

    public PlatformAssetController(PlatformAssetService svc, PlatformAutoAssociateLogService autoAssociateLog,
                                   PlatformAssociationEnableTaskService enableTaskService) {
        this.svc = svc;
        this.autoAssociateLog = autoAssociateLog;
        this.enableTaskService = enableTaskService;
    }

    private static Map<String, Object> ok(Object data) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("code", SUCCESS);
        r.put("msg", "操作成功");
        r.put("data", data);
        return r;
    }

    private static Map<String, Object> ok() {
        return ok(null);
    }

    private static Map<String, Object> ok(String msg, Object data) {
        Map<String, Object> r = ok(data);
        r.put("msg", msg);
        return r;
    }

    @ExceptionHandler(PlatformAssetException.class)
    public Map<String, Object> onBusiness(PlatformAssetException e) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("code", e.getCode());
        r.put("msg", e.getMessage());
        r.put("data", null);
        return r;
    }

    // ───── 统计 / 字典 ─────
    @GetMapping("/summary")
    public Map<String, Object> summary() { return ok(svc.summary()); }

    @GetMapping("/account/num")
    public Map<String, Object> accountNum() { return ok(svc.accountNum()); }

    @GetMapping("/proxy/num")
    public Map<String, Object> proxyNum() { return ok(svc.proxyNum()); }

    @GetMapping("/container/num")
    public Map<String, Object> containerNum() { return ok(svc.containerNum()); }

    @GetMapping("/enums")
    public Map<String, Object> enums() { return ok(svc.enums()); }

    @GetMapping("/group")
    public Map<String, Object> group() { return ok(svc.groups()); }

    @GetMapping("/proxy/region-tree")
    public Map<String, Object> regionTree() { return ok(svc.proxyRegionTree()); }

    @PostMapping("/app/list")
    public Map<String, Object> appList(@RequestBody Map<String, Object> body) { return ok(svc.appList(body)); }

    /** platform 的「设备所属服务器」来自多服务器部署；Lite 单机没有，返回空列表。 */
    @GetMapping("/server/list")
    public Map<String, Object> serverList() { return ok(new ArrayList<>()); }

    // ───── 账号 ─────
    @PostMapping("/account/page")
    public Map<String, Object> accountPage(@RequestBody Map<String, Object> body) { return ok(svc.accountPage(body)); }

    @GetMapping("/account/detail/{accountId}")
    public Map<String, Object> accountDetail(@PathVariable String accountId) { return ok(svc.accountDetail(accountId)); }

    @PostMapping("/add/account")
    public Map<String, Object> addAccount(@RequestBody Map<String, Object> body) { svc.addAccount(body); return ok(); }

    @PostMapping("/add/account-remark")
    public Map<String, Object> addAccountRemark(@RequestBody Map<String, Object> body) { svc.addAccountRemark(body); return ok(); }

    @DeleteMapping("/batch/del-account")
    public Map<String, Object> batchDelAccount(@RequestBody Map<String, Object> body) { svc.batchDelAccount(body); return ok(); }

    @PostMapping("/batch/update-account")
    public Map<String, Object> batchUpdAccount(@RequestBody Map<String, Object> body) { svc.batchUpdateAccount(body); return ok(); }

    @PostMapping("/batch/unbind-account")
    public Map<String, Object> batchUnbindAccount(@RequestBody Map<String, Object> body) { svc.batchUnbindAccount(body); return ok(); }

    @PostMapping("/lock-account")
    public Map<String, Object> lockAccount(@RequestBody Map<String, Object> body) { svc.lockAccount(body); return ok(); }

    @PostMapping("/add/account-group")
    public Map<String, Object> addAccountGroup(@RequestBody Map<String, Object> body) { svc.addAccountGroup(body); return ok(); }

    @PostMapping("/account/unbind")
    public Map<String, Object> accountUnbind(@RequestBody Map<String, Object> body) { svc.accountUnbind(body); return ok("解绑请求已提交", null); }

    @PostMapping("/account/import")
    public Map<String, Object> importAccount(@RequestParam("file") MultipartFile file, @RequestParam("appId") String appId) {
        return ok(svc.importAccount(file, appId));
    }

    @GetMapping("/template/account")
    public void accountTemplate(HttpServletResponse response) throws IOException { svc.downloadAccountTemplate(response); }

    // ───── 代理 ─────
    @PostMapping("/proxy/page")
    public Map<String, Object> proxyPage(@RequestBody Map<String, Object> body) { return ok(svc.proxyPage(body)); }

    @PostMapping("/add/proxy")
    public Map<String, Object> addProxy(@RequestBody Map<String, Object> body) { svc.addProxy(body); return ok(); }

    @PostMapping("/add/proxy-remark")
    public Map<String, Object> addProxyRemark(@RequestBody Map<String, Object> body) { svc.addProxyRemark(body); return ok(); }

    @DeleteMapping("/batch/del-proxy")
    public Map<String, Object> batchDelProxy(@RequestBody Map<String, Object> body) { svc.batchDelProxy(body); return ok(); }

    @PostMapping("/batch/unbind-proxy")
    public Map<String, Object> batchUnbindProxy(@RequestBody Map<String, Object> body) { svc.batchUnbindProxy(body); return ok(); }

    @PostMapping("/proxy/batch/update")
    public Map<String, Object> batchUpdateProxy(@RequestBody Map<String, Object> body) { svc.batchUpdateProxy(body); return ok(); }

    @PostMapping("/proxy/unbind")
    public Map<String, Object> proxyUnbind(@RequestBody Map<String, Object> body) { svc.proxyUnbind(body); return ok(); }

    @PostMapping("/add/proxy-group")
    public Map<String, Object> addProxyGroup(@RequestBody Map<String, Object> body) { svc.addProxyGroup(body); return ok(); }

    @PostMapping("/update/proxy-group")
    public Map<String, Object> updateProxyGroup(@RequestBody Map<String, Object> body) { svc.updateProxyGroup(body); return ok(); }

    @PostMapping({"/network/test", "/test"})
    public Map<String, Object> networkTest(@RequestBody Map<String, Object> body) { return ok(svc.networkTest(body)); }

    @PostMapping("/intelligent/recognition")
    public Map<String, Object> recognize(@RequestBody Map<String, Object> body) { return ok(svc.recognizeProxy(body)); }

    @PostMapping("/proxy/import")
    public Map<String, Object> importProxy(@RequestParam("file") MultipartFile file) { return ok(svc.importProxy(file)); }

    @GetMapping("/template/proxy")
    public void proxyTemplate(HttpServletResponse response) { svc.downloadProxyTemplate(response); }

    @PostMapping("/dedicated-line")
    public Map<String, Object> dedicatedLine(@RequestBody Map<String, Object> body) { svc.dedicatedLine(body, false); return ok(); }

    @DeleteMapping("/dedicated-line")
    public Map<String, Object> cancelDedicatedLine(@RequestBody Map<String, Object> body) { svc.dedicatedLine(body, true); return ok(); }

    // ───── 容器（设备） ─────
    @PostMapping("/container/page")
    public Map<String, Object> containerPage(@RequestBody Map<String, Object> body) { return ok(svc.containerPage(body)); }

    @PostMapping("/device/list")
    public Map<String, Object> deviceList(@RequestBody Map<String, Object> body) { return ok(svc.deviceList(body)); }

    @PostMapping("/device/remark")
    public Map<String, Object> deviceRemark(@RequestBody Map<String, Object> body) { svc.addDeviceRemark(body); return ok(); }

    @PostMapping("/lock-device")
    public Map<String, Object> lockDevice(@RequestBody Map<String, Object> body) { svc.lockDevice(body); return ok(); }

    @PostMapping("/add/device-group")
    public Map<String, Object> addDeviceGroup(@RequestBody Map<String, Object> body) { svc.addDeviceGroup(body); return ok(); }

    @PostMapping("/top")
    public Map<String, Object> top(@RequestBody Map<String, Object> body) { svc.top(ids(body), true); return ok(); }

    @PostMapping("/remove-top")
    public Map<String, Object> removeTop(@RequestBody Map<String, Object> body) { svc.top(ids(body), false); return ok(); }

    @PostMapping({"/container/reset", "/batch/reset-device"})
    public Map<String, Object> resetContainer(@RequestBody Map<String, Object> body) {
        return ok(svc.resetContainers(ids(body)), null);
    }

    @SuppressWarnings("unchecked")
    private static List<String> ids(Map<String, Object> body) {
        Object v = body.get("deviceIds");
        List<String> out = new ArrayList<>();
        if (v instanceof List<?> l) for (Object o : l) if (o != null) out.add(String.valueOf(o));
        return out;
    }

    // ───── 关联 ─────
    @PostMapping("/auto-associate/log")
    public Map<String, Object> saveAutoAssociateLog(@RequestBody Map<String, Object> body) {
        return ok(autoAssociateLog.save(body));
    }

    @PostMapping("/auto-associate/log/page")
    public Map<String, Object> autoAssociateLogPage(@RequestBody Map<String, Object> body) {
        return ok(autoAssociateLog.page(body));
    }

    @GetMapping("/auto-associate/log/{id}")
    public Map<String, Object> autoAssociateLogDetail(@PathVariable long id) {
        return ok(autoAssociateLog.detail(id));
    }

    @PostMapping("/enable")
    public Map<String, Object> enable(@RequestBody Map<String, Object> body) {
        return ok(enableTaskService.submit(body));
    }

    @GetMapping("/enable/tasks/{taskId}")
    public Map<String, Object> enableTaskDetail(@PathVariable String taskId) {
        return ok(enableTaskService.detail(taskId));
    }

    @GetMapping("/enable/tasks")
    public Map<String, Object> enableTaskList(@RequestParam(value = "status", required = false) String status,
                                              @RequestParam(value = "limit", required = false) Integer limit) {
        return ok(enableTaskService.list(status, limit));
    }

    @PostMapping("/check/account-device")
    public Map<String, Object> check(@RequestBody Map<String, Object> body) { svc.checkAccountDevice(body); return ok(); }

    @PostMapping("/reverse/query")
    public Map<String, Object> reverse(@RequestBody Map<String, Object> body) { return ok(svc.reverseQuery(body)); }

    @PostMapping("/batch/unbind")
    public Map<String, Object> batchUnbind(@RequestBody Map<String, Object> body) { svc.batchUnbind(body); return ok("批量解绑已成功", null); }

    @PostMapping("/user/allocation")
    public Map<String, Object> userAllocation(@RequestBody Map<String, Object> body) { svc.userAllocation(body); return ok("用户分配成功", null); }

    // ───── 设备能力：本机 /mcc/api 已有的透传，其余明确不支持 ─────
    @GetMapping("/operator")
    public Map<String, Object> operator() { return ok(svc.operators()); }

    @PutMapping("/operator/update")
    public Map<String, Object> operatorUpdate(@RequestBody Map<String, Object> body) throws IOException { return ok(svc.genDeviceInfo(body)); }

    @GetMapping({"/aibox-device", "/device/brand"})
    public Map<String, Object> aiboxDevice() throws IOException { return ok(svc.deviceBrands()); }

    @GetMapping("/cloud-device")
    public Map<String, Object> cloudDevice() throws IOException { return ok(svc.cloudBrands()); }

    @GetMapping("/device/detail/{deviceId}")
    public Map<String, Object> deviceDetail(@PathVariable String deviceId) { return ok(svc.deviceDetail(deviceId)); }

    @PostMapping("/update-device-info")
    public Map<String, Object> updateDeviceInfo(@RequestBody Map<String, Object> body) { return ok(svc.updateDeviceInfo(body)); }

    @PostMapping({"/new-device", "/batch/new-device"})
    public Map<String, Object> newDevice(@RequestBody(required = false) Map<String, Object> body) { throw svc.unsupported(); }

    @GetMapping({"/cloud/model/list", "/cloud/model/list/", "/cloud/image/list", "/cloud/image/list/"})
    public Map<String, Object> cloudModel() { throw svc.unsupported(); }
}

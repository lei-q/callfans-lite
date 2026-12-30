package cn.callfans.admin.lite.platform.system;

import cn.callfans.admin.social.controller.admin.suite.AccountSuiteController;
import cn.callfans.admin.social.controller.admin.suite.MobileSuiteController;
import cn.callfans.admin.social.controller.admin.suite.ProxySuiteController;
import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.dto.suite.SuiteDelDTO;
import cn.callfans.social.api.config.api.dto.suite.SuitePageDTO;
import cn.callfans.social.api.config.api.dto.suite.SuiteUpdDTO;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Platform「分组管理」：路径与 platform 的 {@code /suite/**}、{@code /account-suite/update} 一致。
 * 分组（social_mobile_suite）及其与设备/账号/代理的关系都在本机库，复用本机分组服务。
 * 代理分组更新对应 platform 的 {@code /asset/update/proxy-group}，Lite 里放在 {@code /platform/proxy-suite/update}。
 */
@RestController
@RequestMapping("/platform")
public class PlatformSuiteController {
    private final MobileSuiteController suites;
    private final AccountSuiteController accountSuites;
    private final ProxySuiteController proxySuites;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private cn.callfans.admin.lite.cluster.LiteClusterDeviceService liteClusterDevices;

    private String rejectSharedDevices(SuiteUpdDTO dto) {
        if (liteClusterDevices == null || dto == null || dto.getMobiles() == null) return null;
        java.util.List<String> ids = dto.getMobiles().stream()
                .map(SuiteUpdDTO.SuiteMobile::getDeviceId).filter(java.util.Objects::nonNull).toList();
        java.util.List<String> shared = liteClusterDevices.sharedIdsAmong(ids);
        return shared.isEmpty() ? null : "共享设备不支持在本机分组：" + String.join(",", shared);
    }

    public PlatformSuiteController(MobileSuiteController suites, AccountSuiteController accountSuites,
                                   ProxySuiteController proxySuites) {
        this.suites = suites;
        this.accountSuites = accountSuites;
        this.proxySuites = proxySuites;
    }

    @GetMapping("/suite/page")
    public AjaxResult<?> page(SuitePageDTO dto) {
        return suites.page(dto);
    }

    @GetMapping("/suite/detail/{suiteId}")
    public AjaxResult<?> detail(@PathVariable String suiteId) {
        return suites.detail(suiteId);
    }

    @GetMapping("/suite/list")
    public AjaxResult<?> list() {
        return suites.getSuiteList();
    }

    @PostMapping("/suite/update")
    public AjaxResult<?> update(@Validated @RequestBody SuiteUpdDTO dto) {
        String reject = rejectSharedDevices(dto);
        if (reject != null) return AjaxResult.error(reject);
        return suites.update(dto);
    }

    @PostMapping("/suite/device/add")
    public AjaxResult<?> addDevice(@Validated @RequestBody SuiteUpdDTO dto) {
        String reject = rejectSharedDevices(dto);
        if (reject != null) return AjaxResult.error(reject);
        return suites.addDevice(dto);
    }

    @DeleteMapping("/suite/del")
    public AjaxResult<?> del(@Validated @RequestBody SuiteDelDTO dto) {
        return suites.del(dto);
    }

    @PostMapping("/account-suite/update")
    public AjaxResult<?> updateAccountSuite(@Validated @RequestBody SuiteUpdDTO dto) {
        return accountSuites.update(dto);
    }

    @PostMapping("/proxy-suite/update")
    public AjaxResult<?> updateProxySuite(@RequestBody SuiteUpdDTO dto) {
        return proxySuites.updateAccountToSuite(dto);
    }
}

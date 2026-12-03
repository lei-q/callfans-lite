package cn.callfans.admin.lite.platform.application;

import cn.callfans.admin.social.controller.admin.application.ApplicationManagementController;
import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.dto.appllication.ApplicationDTO;
import cn.callfans.social.api.config.api.dto.appllication.ApplicationIdsDTO;
import cn.callfans.social.api.config.api.dto.appllication.ApplicationManagementAddOrUpdateDTO;
import cn.callfans.social.api.config.api.dto.appllication.ApplicationManagementDTO;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Platform「应用管理」：接口路径与 platform 的 {@code /application/management/**} 一致（Lite 前缀 /platform）。
 * platform 里这些接口是远程调 social；Lite 里应用表就在本机库，直接复用本机的应用管理服务（和社媒侧用的是同一份数据）。
 */
@RestController
@RequestMapping("/platform/application/management")
public class PlatformApplicationController {
    private final ApplicationManagementController apps;

    public PlatformApplicationController(ApplicationManagementController apps) {
        this.apps = apps;
    }

    @PostMapping("/page")
    public AjaxResult<?> page(@RequestBody ApplicationManagementDTO dto) {
        return apps.findPage(dto);
    }

    @PutMapping
    public AjaxResult<?> save(@RequestBody ApplicationManagementAddOrUpdateDTO dto, HttpServletRequest request) {
        return apps.save(dto, request);
    }

    @PostMapping
    public AjaxResult<?> update(@RequestBody ApplicationManagementAddOrUpdateDTO dto, HttpServletRequest request) {
        return apps.update(dto, request);
    }

    @DeleteMapping
    public AjaxResult<?> delete(@RequestBody ApplicationIdsDTO dto, HttpServletRequest request) {
        return apps.delete(dto, request);
    }

    @PostMapping("/{id}/{status}")
    public AjaxResult<?> updateStatus(@PathVariable Long id, @PathVariable Integer status, HttpServletRequest request) {
        return apps.updateStatus(id, status, request);
    }

    @GetMapping("/script")
    public AjaxResult<?> script() {
        return apps.getScript();
    }

    @PostMapping("/type")
    public AjaxResult<?> type(@RequestBody ApplicationDTO dto) {
        return apps.getAppType(dto);
    }

    @PostMapping("/duplicate")
    public AjaxResult<?> duplicate(@RequestBody ApplicationDTO dto) {
        return apps.getAppTypeDuplicate(dto);
    }

    @GetMapping("/{id}")
    public AjaxResult<?> detail(@PathVariable String id) {
        return apps.getById(id);
    }
}

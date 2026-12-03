package cn.callfans.admin.social.controller.admin.fingerprint;

import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.service.fingerprint.FingerprintCoreService;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 设备指纹
 *
 * @author leiqiang
 */
@RestController
@RequestMapping("/social/fingerprint")
public class FingerprintCoreController {
    @Resource
    private FingerprintCoreService fingerprintService;

    /**
     * 获取设备指纹
     *
     * @return 设备指纹
     */
    @GetMapping("/get")
    public AjaxResult<String> getFingerprint() {
        String fingerprint = fingerprintService.getFingerprint();
        return AjaxResult.success(fingerprint);
    }
}
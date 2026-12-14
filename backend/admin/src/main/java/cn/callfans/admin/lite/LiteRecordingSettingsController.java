package cn.callfans.admin.lite;

import cn.callfans.commons.core.domain.AjaxResult;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 任务录屏设置（「高性能设置 · 任务录屏」页）。
 * <p>
 * 保存到 {@code <home>/config/recording.json}，立即生效、不需要重启内置后端；
 * 不是凭据，接口需要登录（/lite/** 不在放行名单）。
 */
@RestController
@RequestMapping("/lite/recording-settings")
@ConditionalOnProperty(name = "callfans.lite.script.enabled", havingValue = "true")
public class LiteRecordingSettingsController {
    private final LiteRecordingSettings settings;

    public LiteRecordingSettingsController(LiteRecordingSettings settings) {
        this.settings = settings;
    }

    @GetMapping
    public AjaxResult<LiteRecordingSettings.Config> get() {
        return AjaxResult.success(settings.get().copy());
    }

    @PutMapping
    public AjaxResult<LiteRecordingSettings.Config> save(@RequestBody LiteRecordingSettings.Config config) {
        try {
            return AjaxResult.success(settings.save(config));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return AjaxResult.error(e.getMessage());
        }
    }
}

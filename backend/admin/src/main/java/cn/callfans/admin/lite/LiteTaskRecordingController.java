package cn.callfans.admin.lite;

import cn.callfans.commons.core.domain.AjaxResult;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * 任务执行录屏（任务管理 · 查看任务里的「录屏」页签）。
 * <p>
 * 只返回元数据与签名播放地址（{@code /lite/storage/task-recordings/...?exp=&sig=}），
 * 视频流由 {@link LiteStorageController} 按签名校验后输出（&lt;video&gt; 标签无法带 Authorization 头）。
 */
@RestController
@RequestMapping("/lite/task-recordings")
@ConditionalOnProperty(name = "callfans.lite.script.enabled", havingValue = "true")
public class LiteTaskRecordingController {
    private final LiteTaskRecordingService service;

    public LiteTaskRecordingController(LiteTaskRecordingService service) {
        this.service = service;
    }

    /** 按任务查（systemTaskId 或 rpaTaskId 二选一）；都没有时返回空列表。 */
    @GetMapping
    public AjaxResult<List<LiteTaskRecordingService.Item>> list(@RequestParam(required = false) Long systemTaskId,
                                                                @RequestParam(required = false) String rpaTaskId) {
        if (systemTaskId != null) return AjaxResult.success(service.listBySystemTask(systemTaskId));
        if (rpaTaskId != null && !rpaTaskId.isBlank()) return AjaxResult.success(service.listByRpaTask(rpaTaskId));
        return AjaxResult.success(List.of());
    }

    /** 批量查「哪些任务有录屏」：systemTaskIds=1,2,3 → {任务id: 录像条数}（只返回有录像的）。 */
    @GetMapping("/exists")
    public AjaxResult<Map<Long, Integer>> exists(@RequestParam("systemTaskIds") String systemTaskIds) {
        List<Long> ids = Arrays.stream(systemTaskIds.split(","))
                .map(String::trim)
                .filter(s -> s.matches("\\d{1,20}"))
                .limit(100)
                .map(Long::parseLong)
                .toList();
        return AjaxResult.success(service.countBySystemTasks(ids));
    }
}

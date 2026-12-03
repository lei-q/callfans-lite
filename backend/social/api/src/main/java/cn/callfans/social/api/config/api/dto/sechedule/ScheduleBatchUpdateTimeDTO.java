package cn.callfans.social.api.config.api.dto.sechedule;

import cn.callfans.social.api.config.api.enums.BatchTimeModeEnum;
import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 批量修改日程执行时间请求 DTO（REQ-2609-113）。
 * <p>
 * 支持两种模式：
 * <ul>
 *   <li>SHIFT（拖拽平移）：传 {@link #deltaMinutes}，新时间 = 原时间 + 偏移分钟数；</li>
 *   <li>SET（统一设定）：传 {@link #targetExecutionTime}，新时间 = 指定时间。</li>
 * </ul>
 *
 * @author lay
 * @since 2026-09-10
 */
@Data
public class ScheduleBatchUpdateTimeDTO {

    /**
     * 单次批量修改日程数量上限，控制 XXL-Job 远程调用次数与接口耗时
     */
    public static final int MAX_BATCH_SIZE = 200;

    /**
     * 日程 ID 列表（必填，上限 200）
     */
    @NotEmpty(message = "日程ID列表不能为空")
    @Size(max = MAX_BATCH_SIZE, message = "单次最多修改200条日程")
    private List<String> scheduleIds;

    /**
     * 修改模式：SHIFT 平移 / SET 设定（必填）
     */
    @NotNull(message = "修改模式不能为空")
    private BatchTimeModeEnum mode;

    /**
     * SHIFT 模式：偏移分钟数，正=延后，负=提前（SHIFT 模式必填，不能为 0）
     */
    private Long deltaMinutes;

    /**
     * SET 模式：目标执行时间（SET 模式必填，格式 yyyy-MM-dd HH:mm:ss）
     */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime targetExecutionTime;
}

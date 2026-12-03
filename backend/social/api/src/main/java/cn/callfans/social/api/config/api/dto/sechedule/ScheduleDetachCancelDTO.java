package cn.callfans.social.api.config.api.dto.sechedule;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * 取消循环日程脱离的请求 DTO。
 *
 * @author Harman/Kardon
 * @since 2026-11-19
 */
@Data
public class ScheduleDetachCancelDTO {

    /**
     * 脱离生成的单次日程 ID（必填）
     */
    @NotBlank(message = "脱离日程ID不能为空")
    private String detachedScheduleId;
}

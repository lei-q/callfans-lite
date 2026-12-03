package cn.callfans.social.api.config.api.dto.sechedule;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 循环日程脱离某一期的请求 DTO。
 * <p>
 * 脱离后，该期次由独立单次日程执行，源循环日程跳过该期；其余期次不受影响。
 *
 * @author Harman/Kardon
 * @since 2026-11-19
 */
@Data
public class ScheduleDetachDTO {

    /**
     * 源循环日程 ID（必填）
     */
    @NotBlank(message = "源日程ID不能为空")
    private String scheduleId;

    /**
     * 要脱离的期次时间（必填，格式 yyyy-MM-dd HH:mm:ss，必须落在源日程的周期序列上）
     */
    @NotNull(message = "脱离期次时间不能为空")
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime occurrenceTime;

    /**
     * 脱离项标题（可选，不传沿用源日程标题）
     */
    private String title;

    /**
     * 脱离项色块（可选，不传沿用源日程色块）
     */
    private String taskColour;

    /**
     * 脱离项延后执行范围（分钟，可选）：0/不传=准点执行，>0 时在 [1, delayTimeRange] 随机延后一次并固定
     */
    private Integer delayTimeRange;
}

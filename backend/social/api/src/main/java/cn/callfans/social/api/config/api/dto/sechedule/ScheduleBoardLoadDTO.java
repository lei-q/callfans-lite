package cn.callfans.social.api.config.api.dto.sechedule;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.Date;
import java.util.List;

/**
 * 日程看板板卡负载统计参数。
 * <p>
 * 用于统计"同一块芯片板卡（{@code nodeIp}）在给定时间段内有多少个日程任务"，
 * 前端据此按任务数量给看板格子上色，上限为 5 个。
 *
 * @author everyBody
 */
@Data
public class ScheduleBoardLoadDTO {

    /**
     * 看板当前展示的账号编号集合。
     * <p>与账号视图 {@code /social/system-schedule/acc/schedule} 的入参保持一致，
     * 统计范围限定在这些账号绑定的设备上。
     */
    @NotEmpty(message = "账号信息不可为空")
    private List<String> accountIds;

    /**
     * 统计窗口开始时间
     */
    @NotNull(message = "开始时间不可为空")
    private Date startTime;

    /**
     * 统计窗口结束时间
     */
    @NotNull(message = "结束时间不可为空")
    private Date endTime;

    /**
     * 时间格粒度（分钟），用于把任务落到具体时间格返回给前端。
     * <p>不传默认 10 分钟；前端按周视图时间行粒度传（如 10 / 15 / 30 / 60）。
     */
    private Integer slotMinutes;
}
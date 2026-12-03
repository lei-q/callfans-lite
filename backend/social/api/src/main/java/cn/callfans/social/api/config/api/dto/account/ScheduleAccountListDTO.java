package cn.callfans.social.api.config.api.dto.account;

import cn.callfans.commons.core.domain.BaseDO;
import jakarta.validation.constraints.NotNull;
import lombok.*;

import java.util.Date;
import java.util.List;

/**
 * @描述：获取账号下日程信息
 * @創建人： Harman/Kardon
 * @創建時間：2025年02月26日 9:46
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
public class ScheduleAccountListDTO extends BaseDO {

    /**
     * 账号信息
     */
    @NotNull(message = "账号信息不可为空")
    private List<String> accountIds;

    /**
     * 执行开始时间
     */
    private Date startTime;

    /**
     * 执行结束时间
     */
    private Date endTime;
}

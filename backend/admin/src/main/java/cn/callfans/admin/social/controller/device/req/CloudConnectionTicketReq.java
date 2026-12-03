package cn.callfans.admin.social.controller.device.req;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import jakarta.validation.constraints.NotEmpty;
import java.util.List;

/**
 * 云机投屏连接凭证-入参（单控 / 群控统一）
 * <p>
 * 只用 deviceIds 一个集合：只有 1 台就是单控，多台就是群控（主控 + 从控合计不超过 100 台）。
 *
 * @author everyBody
 */
@EqualsAndHashCode(callSuper = true)
@Data
public class CloudConnectionTicketReq extends BaseEntity {

    /**
     * 设备编号集合（mobile_device.id），第 1 台是主控，其余是从控；只有 1 台时按单控处理
     */
    @NotEmpty(message = "设备编号集合不可为空")
    private List<String> deviceIds;

    /**
     * 连接凭证有效时长（毫秒），可选，5000～300000，缺省 25000
     */
    private Integer durationMs;
}

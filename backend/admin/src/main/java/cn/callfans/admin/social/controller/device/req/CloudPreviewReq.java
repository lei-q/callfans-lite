package cn.callfans.admin.social.controller.device.req;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import jakarta.validation.constraints.NotEmpty;
import java.util.List;

/**
 * 云机截图预览地址-入参
 *
 * @author everyBody
 */
@EqualsAndHashCode(callSuper = true)
@Data
public class CloudPreviewReq extends BaseEntity {

    /**
     * 设备编号集合（mobile_device.id），最多 100 台
     */
    @NotEmpty(message = "设备编号集合不可为空")
    private List<String> deviceIds;

    /**
     * 预览令牌有效时长（毫秒），可选，1～1200000，缺省 120000
     */
    private Integer durationMs;
}

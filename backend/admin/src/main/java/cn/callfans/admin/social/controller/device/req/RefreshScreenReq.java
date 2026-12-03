package cn.callfans.admin.social.controller.device.req;

import cn.callfans.commons.core.domain.BaseDO;
import jakarta.validation.constraints.NotNull;
import lombok.*;

import java.util.List;

/**
 * @描述：刷新投屏服务入参信息
 * @創建人： Harman/Kardon
 * @創建時間：2025年01月21日 10:33
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@EqualsAndHashCode(callSuper = false)
public class RefreshScreenReq extends BaseDO {

    /**
     * 需检查投屏服务的设备ID集合
     */
    @NotNull(message = "设备编号不可为空")
    private List<String> deviceIds;

    /**
     * 是否强制刷新投屏服务，true强制停止后重启
     * false 则检查服务是否启动，若服务未启动则执行
     */
    private Boolean isRestart;
}

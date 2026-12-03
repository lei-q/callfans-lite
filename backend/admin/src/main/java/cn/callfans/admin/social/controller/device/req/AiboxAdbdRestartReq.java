package cn.callfans.admin.social.controller.device.req;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.*;

import java.util.List;

/**
 * @描述：重启 AIBOX 容器 adbd（5555 端口）入参
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@EqualsAndHashCode(callSuper = false)
public class AiboxAdbdRestartReq extends BaseDO {

    /**
     * 需重启 adbd 的设备ID集合（AIBOX 设备）
     */
    private List<String> deviceIds;

    /**
     * 需重启 adbd 的设备IP集合（AIBOX 设备容器 IP），与 {@link #deviceIds} 取并集
     */
    private List<String> deviceIps;
}

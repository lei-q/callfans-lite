package cn.callfans.social.api.config.api.dto.device;

import cn.callfans.commons.core.page.PageDomain;
import cn.callfans.commons.core.page.PageDomain;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * @描述：获取未使用设备信息
 * @創建人： Harman/Kardon
 * @創建時間：2024年10月28日 14:27
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class GetUnusedMobileDTO extends PageDomain {

    /**
     * 芯片类型
     */
    private String chipType;
    /**
     * 设备地址
     */
    private String deviceIp;
    /**
     * 节点序号
     */
    private String nodeCode;
    /**
     * 节点地址
     */
    private String nodeIp;
    /**
     * 设备序号
     */
    private String deviceIdx;
    /**
     * 应用类型
     */
    @NotNull(message = "应用编号不可为空")
    private String appId;
}

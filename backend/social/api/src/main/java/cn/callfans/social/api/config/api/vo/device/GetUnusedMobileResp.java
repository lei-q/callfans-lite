package cn.callfans.social.api.config.api.vo.device;

import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.commons.core.domain.BaseDO;
import lombok.*;

/**
 * @描述：获取未使用设备信息返回
 * @創建人： Harman/Kardon
 * @創建時間：2024年10月28日 14:32
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@EqualsAndHashCode(callSuper = false)
public class GetUnusedMobileResp extends BaseDO {

    /**
     * 设备归属编号（存在则该设备已绑定账号）
     */
    private String orgId;
    /**
     * 应用Id
     */
    private String appId;
    /**
     * 应用类型
     */
    private String appType;
    /**
     * 账号
     */
    private String appAccount;
    /**
     * 设备编号
     */
    private String deviceId;
    /**
     * 设备序号-组合
     */
    private String deviceIdx;
    /**
     * 设备序号
     */
    private String deviceNo;
    /**
     * 设备状态
     */
    private String deviceState;
    /**
     * 芯片类型
     */
    private ArmChipEnum chipType;
    /**
     * 设备ip
     */
    private String deviceIp;
    /**
     * 设备别名
     */
    private String deviceAliases;
}

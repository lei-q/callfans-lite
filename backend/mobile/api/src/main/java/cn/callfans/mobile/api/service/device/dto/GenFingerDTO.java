package cn.callfans.mobile.api.service.device.dto;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * @描述：python脚本执行
 * @創建人： Harman/Kardon
 * @創建時間：2025年12月23日 14:27
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class GenFingerDTO extends BaseEntity {

    private String phoneNum;

    private String power;

    private String serialNumber;

    private String imei;

    private String imsi;

    private String sn;

    private String iccid;

    private String androidId;

    /**
     * 时区
     */
    private String areaCodeZone;
}

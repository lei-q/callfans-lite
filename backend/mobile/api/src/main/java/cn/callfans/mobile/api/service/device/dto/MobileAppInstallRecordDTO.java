package cn.callfans.mobile.api.service.device.dto;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.Data;

@Data
public class MobileAppInstallRecordDTO extends BaseEntity {

    private Long deviceId;

    private String port;

    private String deviceIp;

    private String nodeAddress;

    private Long appId;

    private String nodeCode;

    private Long recordId;

    private String packageName;

    private String deviceStatus;

    private Integer installResult;

    private String proxyIp;
}

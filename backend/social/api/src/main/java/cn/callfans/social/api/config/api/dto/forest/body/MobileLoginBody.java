package cn.callfans.social.api.config.api.dto.forest.body;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.Data;

/**
 * @描述：
 * @创建人： Harman/Kardon
 * @创建时间：2024年05月09日 15:07
 * @Copyright (c) SH-GUYUAN-版权所有
 */
@Data
public class MobileLoginBody extends BaseDO {

    private String deviceId;

    private String deviceIp;

    private String appAccount;

    private String appType;

    private String nodeIp;

    private String armId;

    public MobileLoginBody deviceId(String deviceId) {
        this.deviceId = deviceId;
        return this;
    }


    public MobileLoginBody deviceIp(String deviceIp) {
        this.deviceIp = deviceIp;
        return this;
    }

    public MobileLoginBody appAccount(String appAccount) {
        this.appAccount = appAccount;
        return this;
    }

    public MobileLoginBody appType(String appType) {
        this.appType = appType;
        return this;
    }

    public MobileLoginBody nodeIp(String nodeIp) {
        this.nodeIp = nodeIp;
        return this;
    }

    public MobileLoginBody armId(String armId) {
        this.armId = armId;
        return this;
    }
}

package cn.callfans.social.api.config.api.dto.account;

import cn.callfans.social.api.config.api.dataobject.BaseDTO;
import cn.callfans.social.api.config.api.entities.AccountUserInfo;
import lombok.Data;

@Data
public class AccountUserInfoDTO extends BaseDTO<AccountUserInfo> {

    private String id;

    /**
     * 设备ip
     */
    private String deviceIp;

    /**
     * 应用id
     */
    private String appId;

    /**
     * 账号名称
     */
    private String appAccount;

    /**
     * 账号id
     */
    private String AccountId;

    /**
     * 用户信息表主键id
     */
    private String userInfoId;

    /**
     * 同步类型
     */
    private String syncType;

    @Override
    public AccountUserInfo toEntity() {
        return this.convert2entity(this, AccountUserInfo.class);
    }
}

package cn.callfans.social.api.config.api.dto.account;

import lombok.Data;

import java.util.List;

@Data
public class AccountBindDeviceDTO {

    /**
     * 账号id集合
     */
    private List<String> accountIds;
}

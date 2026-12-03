package cn.callfans.social.api.config.api.dto.datacenter;

import cn.callfans.social.api.config.api.enums.PointsEnum;
import lombok.Data;

import java.util.List;

@Data
public class AccountsDataLockOrUnlockDTO {
    /**
     * id集合
     */
    private List<String> ids;

    /**
     * 数据自定义枚举(ACCOUNT/HOTPOST/OTHER)
     */
    private PointsEnum custom;

    /**
     * 账号id
     */
    private String accountId;
}

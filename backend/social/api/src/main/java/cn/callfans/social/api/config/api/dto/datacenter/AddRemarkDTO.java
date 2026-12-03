package cn.callfans.social.api.config.api.dto.datacenter;

import cn.callfans.social.api.config.api.enums.PointsEnum;
import lombok.Data;

@Data
public class AddRemarkDTO {
    /**
     * 账号id
     */
    private String accountId;

    /**
     * 备注
     */
    private String remark;

      /**
     * 数据自定义枚举(ACCOUNT/HOTPOST/OTHER)
     */
    private PointsEnum custom;
}

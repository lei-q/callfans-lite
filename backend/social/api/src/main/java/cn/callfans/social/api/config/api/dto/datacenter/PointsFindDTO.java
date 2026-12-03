package cn.callfans.social.api.config.api.dto.datacenter;

import cn.callfans.social.api.config.api.enums.PointsEnum;
import lombok.Data;

@Data
public class PointsFindDTO {

    /**
     * 应用id
     */
    private String appId;

    /**
     * 数据自定义枚举(ACCOUNT/HOTPOST/OTHER)
     */
    private PointsEnum custom;
}

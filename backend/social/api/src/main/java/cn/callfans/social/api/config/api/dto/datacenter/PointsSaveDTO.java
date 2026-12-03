package cn.callfans.social.api.config.api.dto.datacenter;

import cn.callfans.social.api.config.api.enums.PointsEnum;
import lombok.Data;

import java.util.List;

@Data
public class PointsSaveDTO {
    /**
     * 应用id
     */
    private String appId;

    /**
     * 测点id
     */
    private List<String> pointIds;

    /**
     * 数据自定义枚举(ACCOUNT/HOTPOST/OTHER)
     */
    private PointsEnum custom;
}

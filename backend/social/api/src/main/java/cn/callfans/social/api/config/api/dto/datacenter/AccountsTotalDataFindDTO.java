package cn.callfans.social.api.config.api.dto.datacenter;

import cn.callfans.social.api.config.api.enums.PointsEnum;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
public class AccountsTotalDataFindDTO {

    /**
     * 应用id
     */
    private String appId;

    /**
     * 账号id集合
     */
    private List<String> accountIds;

    /**
     * 数据自定义枚举(ACCOUNT/HOTPOST/OTHER)
     */
    private PointsEnum custom;

    /**
     * 开始时间
     */
    private LocalDateTime startTime;

    /**
     * 结束时间
     */
    private LocalDateTime endTime;
}

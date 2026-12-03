package cn.callfans.social.api.config.api.dto.maesure;

import cn.callfans.social.api.config.api.enums.AccountDateEnum;
import lombok.Data;

@Data
public class MeasurePointDataDTO {
    /**
     * 年月日枚举
     */
    private AccountDateEnum accountDateEnum;

    /**
     * 应用id
     */
    private String appId;
}

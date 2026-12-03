package cn.callfans.social.api.config.api.dto.maesure;

import cn.callfans.social.api.config.api.enums.AccountDateEnum;
import cn.callfans.social.api.config.api.enums.AccountViewEnum;
import lombok.Data;

import java.util.List;

@Data
public class MeasurePointDTO {

    /**
     * 年月日枚举
     */
    private AccountDateEnum accountDateEnum;

    /**
     * 增量/总览枚举
     */
    private AccountViewEnum accountViewEnum;

    /**
     * 账号id
     */
    private List<String> accountIds;
}

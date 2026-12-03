package cn.callfans.social.api.config.api.dto.maesure;

import cn.callfans.social.api.config.api.enums.AccountHotPostDateEnum;
import lombok.Data;

import java.util.List;

@Data
public class MeasurePointHotPostDTO {
    /**
     * 账号id集合
     */
    private List<String> accountIds;

    /**
     * 热帖枚举
     */
    private AccountHotPostDateEnum postDateEnum;
}

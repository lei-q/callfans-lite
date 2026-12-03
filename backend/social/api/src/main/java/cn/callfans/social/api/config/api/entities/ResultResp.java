package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class ResultResp extends BaseDO {
    /**
     * 脚本id
     */
    private String id;
    /**
     * 脚本名称
     */
    private String name;
}

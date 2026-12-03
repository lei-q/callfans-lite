package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class TaskProgram extends BaseDO {
    /**
     * 任务名称
     */
    private String programName;

    /**
     * 任务图标地址
     */
    private String logoPath;

    /**
     * 脚本id
     */
    private String scriptId;
}

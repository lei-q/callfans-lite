package cn.callfans.social.api.config.api.dto.forest.body;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * @author lay
 * @描述：运行脚本
 * @创建人： Harman/Kardon
 * @创建时间：2024年05月10日 11:29
 * @Copyright (c) SH-GUYUAN-版权所有
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class StopJobBody extends BaseDO {

    /**
     * 作业 id
     */
    private String job_id;

}

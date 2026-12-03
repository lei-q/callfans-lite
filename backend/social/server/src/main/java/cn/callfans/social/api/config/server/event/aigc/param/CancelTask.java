package cn.callfans.social.api.config.server.event.aigc.param;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.*;

/**
 * @描述：取消任务
 * @創建人： Harman/Kardon
 * @創建時間：2025年08月26日 11:12
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@EqualsAndHashCode(callSuper = true)
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class CancelTask extends BaseDO {

    /**
     * 模板编号
     */
    private Long tempId;
    /**
     * 文本库编号
     */
    private String textId;
    /**
     * 任务编号
     */
    private String taskId;
}

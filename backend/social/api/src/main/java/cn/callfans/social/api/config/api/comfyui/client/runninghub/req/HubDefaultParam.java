package cn.callfans.social.api.config.api.comfyui.client.runninghub.req;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2025年08月20日 13:47
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class HubDefaultParam extends BaseDO {

    /**
     * running Hub api key
     */
    private String apiKey;

    /**
     * RunningHub返回任务编号
     */
    private String taskId;

}

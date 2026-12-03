package cn.callfans.social.api.config.server.event.aigc.param;

import cn.callfans.commons.core.domain.BaseDO;
import cn.callfans.social.api.config.api.enums.AigcExecSource;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * @描述：开始aigc任务
 * @創建人： Harman/Kardon
 * @創建時間：2025年08月26日 11:10
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class StartTask extends BaseDO {

    /**
     * 模板编号
     */
    private Long tempId;
    /**
     * 触发来源
     */
    private AigcExecSource execSource;
    /**
     * 触发来源ID
     */
    private String execId;

    public void setTempId(Long tempId) {
        this.tempId = tempId;
        if (tempId == null) {
            this.tempId = 0L;
        }
    }

    /**
     * 组件链接
     */
    private List<Map<String, Object>> assembles;
}

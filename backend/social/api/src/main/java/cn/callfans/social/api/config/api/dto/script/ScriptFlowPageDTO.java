package cn.callfans.social.api.config.api.dto.script;

import cn.callfans.social.api.config.api.dataobject.Page;
import cn.callfans.social.api.config.api.entities.MobileNetwork;
import cn.callfans.social.api.config.api.entities.ScriptFlow;
import lombok.Data;

import java.time.LocalDateTime;

@Data
public class ScriptFlowPageDTO extends Page<ScriptFlow> {

    /**
     * 脚本名称
     */
    private String name;

    /**
     * 开始时间
     */
    private LocalDateTime startTime;

    /**
     * 结束时间
     */
    private LocalDateTime endTime;

    @Override
    public ScriptFlow toEntity() {
        return super.convert2entity(this, ScriptFlow.class);
    }
}

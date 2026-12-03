package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum SchedulingEngine implements BaseEnum<String> {

    /**
     * rpa调度
     */
    RPA("scheduling.engine.rpa"),
    /**
     * 无障碍调度
     */
    BARRIER_FREE("scheduling.engine.barrier.free"),

    ;

    private final String i18nKey;

    @Override
    public String getValue() {
        return this.name();
    }

    /**
     * 枚举中文含义（用于前端展示）
     *
     * @return
     */
    @Override
    public String getContent() {
        return i18nKey;
    }

    @Override
    public String getName() {
        return this.name();
    }

    @Override
    public String group() {
        return "SCHEDULING_ENGINE";
    }

    @Override
    public String getGroupContent() {
        return "Scheduling.Engine";
    }
}

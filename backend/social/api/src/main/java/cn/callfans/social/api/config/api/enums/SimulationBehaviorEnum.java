package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum SimulationBehaviorEnum implements BaseEnum<String> {
    /**
     * 智能停留
     */
    SMART_STAY("dispatch.project.simulation.behavior.smart_stay"),
  /*  STATIC_LURK("dispatch.project.simulation.behavior.static_lurk"),*/
    ;

    private final String i18nKey;

    @Override
    public String getValue() {
        return this.name();
    }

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
        return "SIMULATION_BEHAVIOR";
    }

    @Override
    public String getGroupContent() {
        return "simulation.behavior";
    }
}

package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum InteractionEnum implements BaseEnum<String> {
    PULSE("dispatch.project.interaction.mode.pulse"),
    RANDOM("dispatch.project.interaction.mode.random"),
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
        return "INTERACTION_MODE";
    }

    @Override
    public String getGroupContent() {
        return "dispatch.project.interaction.mode";
    }
}

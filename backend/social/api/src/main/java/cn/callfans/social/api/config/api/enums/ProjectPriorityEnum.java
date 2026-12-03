package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 项目优先级枚举
 */
@Getter
@AllArgsConstructor
public enum ProjectPriorityEnum implements BaseEnum<String> {
    /**
     * 高/中/低
     */
    HIGH("dispatch.project.priority.high"),
    MIDDLE("dispatch.project.priority.middle"),
    LOW("dispatch.project.priority.low"),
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
        return "PROJECT_PRIORITY";
    }

    @Override
    public String getGroupContent() {
        return "project.Priority";
    }
}

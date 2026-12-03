package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum TagEnum implements BaseEnum<String> {
    /**
     * 权重匹配
     */
    WEIGHT_MATCH("dispatch.project.tag.weight_match"),
    /**
     * 强制锁屏
     */
    FORCE_LOCK("dispatch.project.tag.force_lock"),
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
        return "TAG_MATCH";
    }

    @Override
    public String getGroupContent() {
        return "tag.match";
    }
}

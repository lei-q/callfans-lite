package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum TopicPoolTypeEnum implements BaseEnum<String> {
    /**
     * 手动编辑
     */
    MANUAL_EDIT("dispatch.project.topic.pool.type.manual_edit"),
    /**
     * 同义词替换
     */
    SYNONYM_REPLACE("dispatch.project.topic.pool.type.synonym_replace"),
    /**
     * AI动态评论
     */
    AI_DYNAMIC_COMMENT("dispatch.project.topic.pool.type.ai_dynamic_comment"),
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
        return "TOPIC_POOL_TYPE";
    }

    @Override
    public String getGroupContent() {
        return "topic.pool.type";
    }
}

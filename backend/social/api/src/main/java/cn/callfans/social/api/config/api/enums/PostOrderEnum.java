package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum PostOrderEnum implements BaseEnum<String> {
    RANDOM("post.order.random"),
    NAME_ASC("post.order.name.asc"),
    NAME_DESC("post.order.name.desc"),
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
        return "POST_ORDER";
    }

    @Override
    public String getGroupContent() {
        return "post.order";
    }
}

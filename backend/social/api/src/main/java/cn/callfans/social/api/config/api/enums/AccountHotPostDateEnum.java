package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum AccountHotPostDateEnum implements BaseEnum<String> {
    DAYS_7("account.hot.post.date.days.7"),
    DAYS_28("account.hot.post.date.days.28"),
    DAYS_60("account.hot.post.date.days.60"),
    DAYS_365("account.hot.post.date.days.365");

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
        return "ACCOUNT_HOT";
    }

    @Override
    public String getGroupContent() {
        return "account.hot.post.date";
    }
}

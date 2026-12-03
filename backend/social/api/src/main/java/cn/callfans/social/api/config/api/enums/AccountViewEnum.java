package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum AccountViewEnum implements BaseEnum<String> {
    INCREMENT("account.view.increment", "新增值"),
    TOTAL("account.view.total", "累计值"),
    ;

    private final String i18nKey;
    private final String mark;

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
    public String getMark() {
        return this.mark;
    }

    @Override
    public String group() {
        return "ACCOUNT_VIEW";
    }

    @Override
    public String getGroupContent() {
        return "account.view";
    }
}

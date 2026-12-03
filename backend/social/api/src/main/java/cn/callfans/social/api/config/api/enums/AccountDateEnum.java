package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.time.temporal.ChronoUnit;

@Getter
@AllArgsConstructor
public enum AccountDateEnum implements BaseEnum<String> {
    DAY("account.date.day",ChronoUnit.DAYS),
    MONTH("account.date.month",ChronoUnit.MONTHS),
    YEAR("account.date.year",ChronoUnit.YEARS)
    ;

    private final String i18nKey;
    private final ChronoUnit unit;
    private final int period = 0;
    private final String format_type = null;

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
        return "ACCOUNT_DATE";
    }

    @Override
    public String getGroupContent() {
        return "account.date";
    }

    public static ChronoUnit getByName(String name) {
        for (AccountDateEnum accountDateEnum : values()) {
            if (accountDateEnum.name().equals(name)) {
                return accountDateEnum.unit;
            }
        }
        return null;
    }
}

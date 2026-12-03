package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum RiskLevel implements BaseEnum<String> {
    UNUSED("risk.level.unused"),
    NONE("risk.level.none"),
    LOW("risk.level.low"),
    HIGH("risk.level.high"),
    DISABLE("risk.level.disable")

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
        return "ACCOUNT_RISK_LEVEL";
    }

    @Override
    public String getGroupContent() {
        return "risk.level";
    }
}

package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 账号排序
 */
@Getter
@AllArgsConstructor
public enum AccountSortTypeEnum implements BaseEnum<String> {
    /**
     * 按风险排序（低风险的靠前）
     */
    RISK("按风险排序"),

    /**
     * 按录入时间排序（新录入的先显示）
     */
    TIME("按录入时间排序");


    private final String content;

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
        return content;
    }

    @Override
    public String getName() {
        return this.name();
    }

    @Override
    public String group() {
        return "ACCOUNT_ORDER";
    }

    @Override
    public String getGroupContent() {
        return "账号排序";
    }
}

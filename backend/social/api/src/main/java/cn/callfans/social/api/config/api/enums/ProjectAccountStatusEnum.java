package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum ProjectAccountStatusEnum implements BaseEnum<String> {
    /**
     * 空闲 蓝色/活动中 绿色/队列中 黄色/禁用 灰色/异常状态 红色
     */
    IDLE("dispatch.project.account.idle", "blue"),
    ACTIVE("dispatch.project.account.active", "green"),
    QUEUE("dispatch.project.account.queue", "yellow"),
    DISABLED("dispatch.project.account.disabled", "gray"),
    EXCEPTION("dispatch.project.account.exception", "red"),
    ;


    private final String i18nKey;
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
        return i18nKey;
    }


    @Override
    public String getName() {
        return this.name();
    }

    @Override
    public String group() {
        return "PROJECT_ACCOUNT_STATUS";
    }

    @Override
    public String getGroupContent() {
        return "account.status";
    }
}

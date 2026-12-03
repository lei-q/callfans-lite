package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum TemplateStatusEnum implements BaseEnum<String> {

    BE_EXECUTED("template.status.be.executed"),
    IN_EXECUTION("template.status.in.execution"),
    SUCCESS("template.status.success"),
    FAIL("template.status.fail"),
    CANCEL("template.status.cancel"),
    IN_QUEUE("template.status.in.queue")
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
        return "TEMPLATE_STATUS";
    }

    @Override
    public String getGroupContent() {
        return "template.status";
    }
}

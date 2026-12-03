package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 调度项目状态枚举
 */
@Getter
@AllArgsConstructor
public enum ProjectStatusEnum implements BaseEnum<String> {
    /**
     * 配置中/执行中/已结束/暂停
     */
    CONFIGURING("dispatch.project.status.configuring"),
    EXECUTING("dispatch.project.status.executing"),
    FINISHED("dispatch.project.status.finished"),
    PAUSED("dispatch.project.status.paused"),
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
        return "PROJECT_STATUS";
    }

    @Override
    public String getGroupContent() {
        return "project.status";
    }


}

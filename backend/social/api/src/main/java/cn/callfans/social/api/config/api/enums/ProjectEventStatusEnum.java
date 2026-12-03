package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 项目事件状态枚举
 */
@Getter
@AllArgsConstructor
public enum ProjectEventStatusEnum implements BaseEnum<String> {
    /**
     * 未开始/已开始/已结束/暂停/已取消/已失败
     */
    NOT_STARTED("dispatch.project.event.status.not_started"),
    STARTED("dispatch.project.event.status.started"),
    PAUSED("dispatch.project.event.status.paused"),
    FINISHED("dispatch.project.event.status.finished"),
    CANCELLED("dispatch.project.event.status.cancelled"),
    FAILED("dispatch.project.event.status.failed"),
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
        return "PROJECT_EVENT_STATUS";
    }

    @Override
    public String getGroupContent() {
        return "project.event.status";
    }
}

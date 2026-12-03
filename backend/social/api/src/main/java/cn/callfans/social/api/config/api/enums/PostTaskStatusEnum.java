package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;

/**
 * 发帖任务状态
 * @author lay
 */
public enum PostTaskStatusEnum implements BaseEnum<String> {

    SUCCESS("post.task.status.success"),
    FAILED("post.task.status.failed"),
    RUNNING("post.task.status.running"),
    CANCELED("post.task.status.canceled"),
    READ_RUN("post.task.status.read.run"),

    ;

    private String i18nKey;

    @Override
    public String getContent() {
        return i18nKey;
    }

    PostTaskStatusEnum(String i18nKey){
        this.i18nKey = i18nKey;
    }


    @Override
    public String getValue() {
        return this.name();
    }

    @Override
    public String getName() {
        return this.name();
    }

    @Override
    public String group() {
        return "POST_TASK_STATUS";
    }

    @Override
    public String getGroupContent() {
        return "post.task.status";
    }
}

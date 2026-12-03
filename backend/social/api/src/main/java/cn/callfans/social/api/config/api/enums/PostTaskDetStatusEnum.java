package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;

/**
 * 发帖任务明细状态
 * @author lay
 */
public enum PostTaskDetStatusEnum implements BaseEnum<String> {

    SUCCESS("post.task.det.status.success"),
    FAILED("post.task.det.status.failed"),
    RUNNING("post.task.det.status.running"),
    CANCELED("post.task.det.status.canceled"),
    READ_RUN("post.task.det.status.read.run"),

    ;

    private String i18nKey;

    @Override
    public String getContent() {
        return i18nKey;
    }

    PostTaskDetStatusEnum(String i18nKey){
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
        return "POST_TASK_DET_STATUS";
    }

    @Override
    public String getGroupContent() {
        return "post.task.det.status";
    }
}

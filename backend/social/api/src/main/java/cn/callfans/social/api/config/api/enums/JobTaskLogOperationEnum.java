package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import cn.hutool.core.util.StrUtil;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 任务调度日志操作类型
 * <p>
 * 用于 {@link cn.callfans.social.api.config.api.entities.DispatchJobTaskLog} 区分该条日志是
 * 「调度任务新增」还是「调度任务状态变更」。指令控制台据此展示指令流水。
 *
 * @author lay
 */
@Getter
@AllArgsConstructor
public enum JobTaskLogOperationEnum implements BaseEnum<String> {
    /**
     * 新增调度任务（DispatchJobTask 落库）
     */
    CREATE("job.task.log.operation.create"),
    /**
     * 调度任务状态变更（taskStatus 发生变化）
     */
    UPDATE("job.task.log.operation.update"),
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
        return "JOB_TASK_LOG_OPERATION";
    }

    @Override
    public String getGroupContent() {
        return "job.task.log.operation";
    }

    public static JobTaskLogOperationEnum convert(String operation) {
        if (StrUtil.isBlank(operation)) {
            return UPDATE;
        }
        for (JobTaskLogOperationEnum value : JobTaskLogOperationEnum.values()) {
            if (value.name().equals(operation.toUpperCase())) {
                return value;
            }
        }
        return UPDATE;
    }
}

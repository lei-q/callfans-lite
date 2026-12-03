package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum ImportDataTaskEnum implements BaseEnum<String> {

    /**
     * PENDING-待处理，PROCESSING-处理中，SUCCESS-成功，FAILED-失败
     */
    PENDING("importDataTask.pending"),
    PROCESSING("importDataTask.processing"),
    SUCCESS("importDataTask.success"),
    FAILED("importDataTask.failed");
    private final String i18nKey;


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
        return "IMPORT_TASK";
    }

    @Override
    public String getGroupContent() {
        return "import_task";
    }

    @Override
    public String getContent() {
        return i18nKey;
    }
}

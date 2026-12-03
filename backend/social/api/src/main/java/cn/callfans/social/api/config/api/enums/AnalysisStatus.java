package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2026年01月27日 16:42
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Getter
@AllArgsConstructor
public enum AnalysisStatus implements BaseEnum<String> {
    NOT_STARTED("analysis.status.not_started"),
    IN_PROGRESS("analysis.status.in_progress"),
    COMPLETED("analysis.status.completed"),
    FAILED("analysis.status.failed"),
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
        return "ANALYSIS_STATUS";
    }

    @Override
    public String getGroupContent() {
        return "analysis.status";
    }
}

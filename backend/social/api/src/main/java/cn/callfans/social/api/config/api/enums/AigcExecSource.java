package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import cn.hutool.core.util.StrUtil;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum AigcExecSource implements BaseEnum<String> {
    TEMPLATE("aigc.exec.source.template"),
    TEXT_LIBRARY("aigc.exec.source.text.library"),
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
        return "AIGC_EXEC_SOURCE";
    }

    @Override
    public String getGroupContent() {
        return "aigc.exec.source";
    }


    public static AigcExecSource convert(String name) {
        if (StrUtil.isNotEmpty(name)) {
            for (AigcExecSource value : AigcExecSource.values()) {
                if (value.getName().equals(name.toUpperCase())) {
                    return value;
                }
            }
        }
        return null;
    }
}

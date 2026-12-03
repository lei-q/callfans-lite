package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import cn.hutool.core.util.StrUtil;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum AigcFileType implements BaseEnum<String> {
    IMAGE("aigc.file.type.image"),
    AUDIO("aigc.file.type.audio"),
    VIDEO("aigc.file.type.video"),
    DOCUMENT("aigc.file.type.document"),
    TEXT("aigc.file.type.text"),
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
        return "AIGC_FILE_TYPE";
    }

    @Override
    public String getGroupContent() {
        return "aigc.file.type";
    }


    public static AigcFileType convert(String name) {
        if (StrUtil.isNotEmpty(name)) {
            for (AigcFileType value : AigcFileType.values()) {
                if (value.getName().equals(name.toUpperCase())) {
                    return value;
                }
            }
        }
        return null;
    }
}

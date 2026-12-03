package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import cn.hutool.core.util.StrUtil;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * @描述：引擎类型枚举
 * @創建人： Harman/Kardon
 * @創建時間：2025年05月19日 13:47
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Getter
@AllArgsConstructor
public enum EngineType implements BaseEnum<String> {
    COMFYUI("engine.type.comfyui"),
    RUNNING_HUB("engine.type.running.hub"),
    ;
    private final String i18nKey;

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
        return "ENGINE_TYPE";
    }

    @Override
    public String getGroupContent() {
        return "engine.type";
    }

    @Override
    public String getValue() {
        return this.name();
    }


    public static EngineType getByValue(String value) {
        if (StrUtil.isNotEmpty(value)) {
            for (EngineType type : EngineType.values()) {
                if (type.getValue().equals(value.toUpperCase())) {
                    return type;
                }
            }
        }
        return null;
    }
}

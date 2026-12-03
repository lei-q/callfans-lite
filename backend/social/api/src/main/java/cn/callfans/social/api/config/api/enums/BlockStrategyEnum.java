package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum BlockStrategyEnum implements BaseEnum<String> {
    /**
     * 全局暂停
     */
    GLOBAL_PAUSE("dispatch.project.block.strategy.global_pause"),
    /**
     * 全局退出
     */
    GLOBAL_EXIT("dispatch.project.block.strategy.global_exit"),
    ;

    private final String i18nKey;

    @Override
    public String getValue() {
        return this.name();
    }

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
        return "BLOCK_STRATEGY";
    }

    @Override
    public String getGroupContent() {
        return "block.strategy";
    }
}

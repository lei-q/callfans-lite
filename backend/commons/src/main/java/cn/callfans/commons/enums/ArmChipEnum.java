package cn.callfans.commons.enums;

import cn.callfans.commons.config.BaseEnum;
import cn.hutool.core.util.StrUtil;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * ARM 芯片类型枚举。
 * <p>实现 {@link BaseEnum},国际化策略:每个枚举值的显示文本就是其枚举名本身
 * (如 {@code ARM_3588}),中 / 英 / 繁 / 越 / 泰 等所有 locale 均直接展示枚举名,
 * 不再走 i18n 资源键翻译。这样前端无论当前是哪种语言,看到的都是同一个技术标识。
 * <p>落库值 = 枚举 name()(与 ARM_3399 / REAL_MOBILE / C_ARM_392000 / AIBOX_L02 一致)。
 *
 * @author lja
 * @since 2026-09-02
 */
@Getter
@AllArgsConstructor
public enum ArmChipEnum implements BaseEnum<String> {

    ARM_3588,
    ARM_3399,
    REAL_MOBILE,
    /** 小红书机器 */
    C_ARM_392000,
    /** 百度盒子 */
    AIBOX_L02,
    /**
     * 云机（云 IaaS 开放平台）
     * <p>设备不在本地节点上，设备信息统一从云平台开放平台查询后落库到 {@code mobile_device}。
     */
    CLOUD_PHONE
    ;

    @Override
    public String getValue() {
        return this.name();
    }

    /**
     * 枚举展示文本:直接返回枚举名(中英繁体越南泰国等都展示 name() 本身,不翻译)。
     */
    @Override
    public String getContent() {
        return this.name();
    }

    @Override
    public String getName() {
        return this.name();
    }

    @Override
    public String group() {
        return "ARM_CHIP";
    }

    @Override
    public String getGroupContent() {
        return "arm.chip";
    }

    /**
     * 按字符串值转换为枚举。空串 / 不匹配时回退 C_ARM_392000(默认)。
     */
    public static ArmChipEnum convert(String chip) {
        if (StrUtil.isBlank(chip)) return C_ARM_392000;
        for (ArmChipEnum value : ArmChipEnum.values()) {
            if (chip.equalsIgnoreCase(value.name())) return value;
        }
        return C_ARM_392000;
    }
}
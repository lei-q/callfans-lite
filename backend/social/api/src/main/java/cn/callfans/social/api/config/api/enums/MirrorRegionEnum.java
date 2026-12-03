package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 镜像区域(国内 / 国外)。
 * <p>落库值 = 枚举 name(),对应 {@code mobile_arm_server.arm_area} 字段;
 * 取值固定为 {@大 / CN} 或 {@大 / OVERSEAS},与列定义一致。
 * <p>i18n:每个值有独立的 i18n key(中文/英文/繁体/越南/泰国 由前端 i18n 资源解析),
 *
 * @author lja
 * @since 2026-09-02
 */
@Getter
@AllArgsConstructor
public enum MirrorRegionEnum implements BaseEnum<String> {

    /** 国内 */
    CN("mirror.region.cn"),
    /** 国外 */
    OVERSEAS("mirror.region.overseas")
    ;

    private final String i18nKey;

    @Override
    public String getValue() {
        return this.name();
    }

    /** 中文展示文案(由前端按 locale 取 i18n 资源) */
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
        return "MIRROR_REGION";
    }

    @Override
    public String getGroupContent() {
        return "mirror.region";
    }
}
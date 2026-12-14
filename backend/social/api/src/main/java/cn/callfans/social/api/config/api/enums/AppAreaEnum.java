package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 应用地区枚举。
 * <p>接口与落库均为枚举 {@code name()}；旧数据中文（国内/国外）由 {@link #normalize(String)} 兼容。
 * <p>前端通过字典接口 {@code /dict/pull-array} 的 {@code APP_AREA} 分组获取选项，不再维护中文值。
 */
@Getter
@AllArgsConstructor
public enum AppAreaEnum implements BaseEnum<String> {
    /**
     * 国内
     */
    CN("enum.app.area.cn"),
    /**
     * 国外
     */
    OVERSEAS("enum.app.area.overseas"),
    ;

    private final String i18nKey;

    /** 历史/缺省数据默认地区 */
    public static final AppAreaEnum DEFAULT = CN;

    /**
     * 按枚举编码或旧中文值解析，不匹配返回 null。
     */
    public static AppAreaEnum ofCode(String area) {
        if (area == null) {
            return null;
        }
        String value = area.trim();
        if (value.isEmpty()) {
            return null;
        }
        for (AppAreaEnum item : values()) {
            if (item.name().equalsIgnoreCase(value)) {
                return item;
            }
        }
        String lower = value.toLowerCase();
        if (lower.contains("国内") || lower.contains("china")) {
            return CN;
        }
        if (lower.contains("国外") || lower.contains("海外")
                || lower.contains("overseas") || lower.contains("oversea")
                || lower.contains("abroad")) {
            return OVERSEAS;
        }
        return null;
    }

    /**
     * 归一化为枚举编码：兼容旧中文值，无法识别时返回默认值。
     */
    public static String normalize(String area) {
        AppAreaEnum item = ofCode(area);
        return item == null ? DEFAULT.name() : item.name();
    }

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
        return "APP_AREA";
    }

    @Override
    public String getGroupContent() {
        return "enum.app.area";
    }
}
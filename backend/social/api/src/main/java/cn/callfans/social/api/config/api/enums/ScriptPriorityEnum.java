package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 脚本执行优先级枚举。
 * <p>
 * 当前只开放「高 / 中 / 低」三档：高=1、中=4、低=7，数值越小越优先；
 * 同一优先级按入队先后顺序执行。默认中（4），兼容历史空数据。
 * 前端下拉选项直接取后端枚举组 {@code SCRIPT_PRIORITY}；
 * 后续需要 1~7 细粒度时，放开下方注释即可，无需改表与排序逻辑。
 */
@Getter
@AllArgsConstructor
public enum ScriptPriorityEnum implements BaseEnum<String> {

    HIGH(1, "enum.script.priority.high"),
    MEDIUM(4, "enum.script.priority.medium"),
    LOW(7, "enum.script.priority.low"),
    // 预留 1~7 细粒度等级，当前只开放高/中/低，其余暂时注释
    // LEVEL_2(2, "enum.script.priority.level2"),
    // LEVEL_3(3, "enum.script.priority.level3"),
    // LEVEL_5(5, "enum.script.priority.level5"),
    // LEVEL_6(6, "enum.script.priority.level6"),
    ;

    /** 默认优先级（中） */
    public static final int DEFAULT_PRIORITY = 4;
    public static final int MIN_PRIORITY = 1;
    public static final int MAX_PRIORITY = 7;

    private final int priority;
    private final String i18nKey;

    @Override
    public String getValue() {
        return String.valueOf(priority);
    }

    @Override
    public String getContent() {
        return i18nKey;
    }

    @Override
    public String getName() {
        return String.valueOf(priority);
    }

    @Override
    public String group() {
        return "SCRIPT_PRIORITY";
    }

    @Override
    public String getGroupContent() {
        return "enum.script.priority";
    }

    /**
     * 收敛到 1~7；null 原样返回（更新时表示不修改）。
     */
    public static Integer normalize(Integer priority) {
        if (priority == null) {
            return null;
        }
        return Math.max(MIN_PRIORITY, Math.min(MAX_PRIORITY, priority));
    }

    /**
     * 空值兜底为默认中优先级，并收敛到 1~7。
     */
    public static int normalizeOrDefault(Integer priority) {
        Integer normalized = normalize(priority);
        return normalized == null ? DEFAULT_PRIORITY : normalized;
    }

    /**
     * 优先级来源：脚本优先级优先，未配置时回退到项目优先级，最后默认中。
     */
    public static int resolve(Integer scriptPriority, ProjectPriorityEnum projectPriority) {
        Integer normalized = normalize(scriptPriority);
        if (normalized != null) {
            return normalized;
        }
        return fromProjectPriority(projectPriority);
    }

    private static int fromProjectPriority(ProjectPriorityEnum projectPriority) {
        if (projectPriority == null) {
            return DEFAULT_PRIORITY;
        }
        switch (projectPriority) {
            case HIGH:
                return 1;
            case LOW:
                return MAX_PRIORITY;
            case MIDDLE:
            default:
                return DEFAULT_PRIORITY;
        }
    }
}

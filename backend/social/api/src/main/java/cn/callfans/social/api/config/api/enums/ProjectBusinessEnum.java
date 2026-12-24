package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * 调度项目业务枚举。
 * <p>同时作为应用功能「业务场景」多选字段（{@code bizTypes}）的取值：接口与落库均为枚举 {@code name()}。
 * <p>历史数据（biz_types 为 NULL / 空）统一视为 {@link #DEFAULT}（日常任务）。
 */
@Getter
@AllArgsConstructor
public enum ProjectBusinessEnum implements BaseEnum<String> {
    /**
     * 日常任务。
     * <p>绝大多数任务类目默认业务场景；仅用于应用功能，不作为调度项目业务类型。
     */
    DAILY_TASK("dispatch.project.business.daily_task"),
    /**
     * 直播间运维/社媒内容分发/聊天群聊维护
     */
    LIVE_ROOM_OPERATION("dispatch.project.business.live_room_operation"),
    /**
     * 口碑维护。
     * <p>
     * 不复用 {@link #LIVE_ROOM_OPERATION} 的调度/水位逻辑；
     * 项目简报导出（/social/dispatch/exportBriefing）使用口碑维护专用模板。
     */
    WORD_OF_MOUTH_MAINTENANCE("dispatch.project.business.word_of_mouth_maintenance"),
    /**
     * 账号登录。
     * <p>批量登录时按该业务场景在应用（{@code social_app_form}）下匹配登录脚本：
     * 命中多个时取 {@code update_time} 最接近当前时间的一条。
     */
    LOGIN("dispatch.project.business.login"),
//    SOCIAL_MEDIA_CONTENT_DISTRIBUTION("dispatch.project.business.social_media_content_distribution"),
//    CHAT_GROUP_MAINTENANCE("dispatch.project.business.chat_group_maintenance"),
    ;


    private final String i18nKey;

    /** 历史数据默认业务场景 */
    public static final ProjectBusinessEnum DEFAULT = DAILY_TASK;

    /**
     * 按枚举编码解析，不匹配返回 null
     */
    public static ProjectBusinessEnum ofCode(String code) {
        if (code == null) {
            return null;
        }
        String trimmed = code.trim();
        for (ProjectBusinessEnum value : values()) {
            if (value.name().equals(trimmed)) {
                return value;
            }
        }
        return null;
    }

    /**
     * 查询筛选值规范化：去空、去重、保持入参顺序，不校验合法性。
     * 非法值参与匹配时自然匹配不到任何数据（返回空集合），不抛业务异常。
     */
    public static List<String> filterValues(Collection<String> raw) {
        List<String> result = new ArrayList<>();
        if (raw == null) {
            return result;
        }
        for (String item : raw) {
            if (item == null || item.isBlank()) {
                continue;
            }
            String trimmed = item.trim();
            if (!result.contains(trimmed)) {
                result.add(trimmed);
            }
        }
        return result;
    }

    /**
     * 落库值规范化：仅保留合法枚举编码，去空、去重、保持入参顺序。
     */
    public static List<String> normalize(Collection<String> raw) {
        List<String> result = new ArrayList<>();
        if (raw == null) {
            return result;
        }
        for (String item : raw) {
            ProjectBusinessEnum type = ofCode(item);
            if (type != null && !result.contains(type.name())) {
                result.add(type.name());
            }
        }
        return result;
    }

    /**
     * 读取兼容：落库值为 NULL / 空 / 全部非法时（历史数据）回退为默认业务场景。
     */
    public static List<String> orDefault(Collection<String> stored) {
        List<String> result = new ArrayList<>();
        if (stored != null) {
            for (String item : stored) {
                ProjectBusinessEnum type = ofCode(item);
                if (type != null && !result.contains(type.name())) {
                    result.add(type.name());
                }
            }
        }
        if (result.isEmpty()) {
            result.add(DEFAULT.name());
        }
        return result;
    }

    /**
     * 是否复用直播间运营的调度/水位逻辑。
     * <p>
     * 口碑维护（{@link #WORD_OF_MOUTH_MAINTENANCE}）业务语义不同，不再复用。
     */
    public boolean isLiveRoomLike() {
        return this == LIVE_ROOM_OPERATION;
    }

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
        return "PROJECT_BUSINESS";
    }

    @Override
    public String getGroupContent() {
        return "project.business";
    }
}

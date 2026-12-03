package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import cn.hutool.core.util.StrUtil;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 评论派单记录状态枚举（social_dispatch_comment_record.status）。
 * <p>
 * 状态生命周期：
 * <ul>
 *     <li>{@link #SEND}：内容策略（{@code ContentScheduleService}）选完内容、调 RPA 前插入的占位记录</li>
 *     <li>{@link #SENT}：RPA 实际投递成功后由 {@code RpaExecutionService} 写入或刷新</li>
 *     <li>{@link #SUCCESS} / {@link #FAIL} / {@link #CANCEL}：任务终态，由 {@code SyncTaskStatusListen}
 *         把 {@code SEND} / {@code SENT} 刷成对应的终态</li>
 * </ul>
 * <p>
 * 落库存的是 {@code name()}（{@code SEND/SENT/SUCCESS/FAIL/CANCEL}），与旧 String 实现完全兼容，
 * 无需数据迁移；前端通过 {@link #getContent()} 拿 i18n key 展示本地化文案。
 *
 * @author lay
 */
@Getter
@AllArgsConstructor
public enum CommentRecordStatusEnum implements BaseEnum<String> {
    /**
     * 已选内容、待发（内容策略阶段）
     */
    SEND("comment.record.status.send"),
    /**
     * RPA 已发送成功（RpaExecutionService 阶段）
     */
    SENT("comment.record.status.sent"),
    /**
     * 任务执行成功
     */
    SUCCESS("comment.record.status.success"),
    /**
     * 任务执行失败
     */
    FAIL("comment.record.status.fail"),
    /**
     * 任务已取消
     */
    CANCEL("comment.record.status.cancel"),
    ;

    private final String i18nKey;

    @Override
    public String getValue() {
        return this.name();
    }

    /**
     * 枚举中文含义（用于前端展示）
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
        return "COMMENT_RECORD_STATUS";
    }

    @Override
    public String getGroupContent() {
        return "comment.record.status";
    }

    /**
     * 字符串 → 枚举（大小写不敏感）。失败返回 null（不要兜底，避免静默把脏数据当成合法值）。
     *
     * @param state 数据库 / 事件里携带的字符串状态
     * @return 匹配到的枚举，未匹配返回 null
     */
    public static CommentRecordStatusEnum parse(String state) {
        if (StrUtil.isBlank(state)) {
            return null;
        }
        for (CommentRecordStatusEnum v : CommentRecordStatusEnum.values()) {
            if (v.name().equalsIgnoreCase(state.trim())) {
                return v;
            }
        }
        return null;
    }

    /**
     * 判断当前状态是否处于"未终态"（仍可被 SyncTaskStatusListen 刷成终态）。
     */
    public boolean isPending() {
        return this == SEND || this == SENT;
    }
}
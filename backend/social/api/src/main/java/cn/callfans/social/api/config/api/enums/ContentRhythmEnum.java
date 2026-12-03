package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 内容策略节奏 —— 决定事件下各设备发送 dispatch_content（评论/互动）的"时间轴分布"。
 * <p>
 * 与 {@link EntryRhythmEnum}（入场节奏，控制设备何时进入直播间）无任何关联，
 * 是独立的内容投放节奏模型，只在调用 {@code ContentScheduleService} 时生效，
 * 不会影响普通事件执行。
 * <p>
 * 语义：
 * <ul>
 *     <li>S_LINEAR —— 慢→快→慢，符合真实用户涌入</li>
 *     <li>LINEAR —— 全程匀速</li>
 *     <li>WAVE_INCREMENT —— 多轮脉冲，每轮波峰递增，轮间间歇</li>
 *     <li>IMMEDIATE —— 立即执行（并发），所有设备 delaySeconds=0 同时派发，不铺时间轴</li>
 * </ul>
 */
@Getter
@AllArgsConstructor
public enum ContentRhythmEnum implements BaseEnum<String> {

    S_LINEAR("dispatch.content.rhythm.s_linear"),
    LINEAR("dispatch.content.rhythm.linear"),
    WAVE_INCREMENT("dispatch.content.rhythm.wave_increment"),
    IMMEDIATE("dispatch.content.rhythm.immediate"),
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
        return "CONTENT_RHYTHM";
    }

    @Override
    public String getGroupContent() {
        return "content.rhythm";
    }
}

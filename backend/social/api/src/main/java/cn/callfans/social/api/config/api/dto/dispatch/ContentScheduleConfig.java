package cn.callfans.social.api.config.api.dto.dispatch;

import cn.callfans.social.api.config.api.enums.ContentRhythmEnum;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/**
 * 内容策略节奏配置 —— 在事件策略（CONTENT_STRATEGY）content Map 中以
 * {@code contentSchedule} 键存储。描述该事件下所有设备按何种时间轴发送 dispatch_content。
 *
 * <pre>
 * {
 *   "contentSchedule": {
 *     "rhythm": "S_LINEAR",         // S_LINEAR / LINEAR / WAVE_INCREMENT / IMMEDIATE
 *     "durationMinutes": 10,        // 事件持续时间（分钟），决定调度时间轴长度
 *     "interactionDensity": 30,     // 互动密度 N = 条/分钟（事件整体）
 *     "params": {                   // 节奏模式特定参数
 *       "steepness": 6              // S_LINEAR: S 曲线陡峭度，越大中段越集中（默认 6）
 *       // WAVE_INCREMENT: rounds（轮数，默认 3）/ waveInterval（轮间间歇秒，默认 10）
 *       // IMMEDIATE: 无参数，全部 delaySeconds=0
 *     }
 *   }
 * }
 * </pre>
 *
 * <p>循环数量由 {@code social_dispatch_topic.expansion_count}（{@link cn.callfans.social.api.config.api.entities.DispatchTopic#getExpansionCount()}）
 * 字段控制，每条 (device, topic) 派单循环 N 次 —— 同一设备可能被多次选中发送不同行号内容，
 * DB 话题行数不变。null / &lt;=0 时默认 1（不循环）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ContentScheduleConfig {

    /** 节奏模式（默认 S_LINEAR） */
    private ContentRhythmEnum rhythm;

    /** 事件持续时间（分钟），必填 */
    private Integer durationMinutes;

    /** 互动密度：条/分钟；null 时退化为设备数 */
    private Integer interactionDensity;

    /** 节奏特定参数 */
    private Map<String, Object> params;
}

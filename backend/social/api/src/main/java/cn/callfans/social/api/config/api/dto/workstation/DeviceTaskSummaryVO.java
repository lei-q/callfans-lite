package cn.callfans.social.api.config.api.dto.workstation;

import cn.callfans.social.api.config.api.enums.workstation.CurrentTaskStatusEnum;
import lombok.Data;
import lombok.experimental.Accessors;

/**
 * 设备任务摘要(矩阵总览设备卡 · 卡片底部"5 选 1"单行文案)。
 *
 * <p>单选徽标优先级:
 * <ol>
 *   <li>FATAL     —— 今日有失败任务</li>
 *   <li>RUNNING   —— 今日有正在执行的任务</li>
 *   <li>PENDING   —— 今日有待执行日程,且无执行中</li>
 *   <li>COMPLETED —— 今日任务全部完成(无失败/无运行/无待执行,但有成功记录)</li>
 *   <li>IDLE      —— 今日无任何任务</li>
 * </ol>
 *
 * <p>前端只渲染 {@link #text}(后端按当前 locale 已组装好的整行文案),
 * 无需按枚举再拼任务名 / 时间 / 失败数;{@link #badge} 仅供前端按状态选颜色/图标。
 *
 * @author lja
 * @since 2026-09-07
 */
@Data
@Accessors(chain = true)
public class DeviceTaskSummaryVO {

    /**
     * 卡片底部"5 选 1"主态枚举,前端按此选图标/颜色。
     * 优先级 FATAL &gt; RUNNING &gt; PENDING &gt; COMPLETED &gt; IDLE。
     */
    private CurrentTaskStatusEnum badge;

    /**
     * 后端按当前 locale 组装好的整行文案(已注入失败数 / 任务名 / 时间等变量)。
     * <p>例:
     * <ul>
     *   <li>FATAL     → "有 2 条失败任务"</li>
     *   <li>RUNNING   → "正在执行 养号 A"</li>
     *   <li>PENDING   → "20:00 养号 B"</li>
     *   <li>COMPLETED → "今日任务全完成"</li>
     *   <li>IDLE      → "" (前端按"无任务"占位)</li>
     * </ul>
     */
    private String text;
}
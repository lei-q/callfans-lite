package cn.callfans.social.api.config.api.dto.dispatch;

import cn.callfans.social.api.config.api.enums.EntryModeEnum;
import lombok.Data;

import java.util.List;

@Data
public class DispatchWaterLevelUpdateDTO {
    /**
     * 项目ID
     */
    private String projectId;

    /**
     * 水位
     * <p>
     * 单值场景：{@link #waterLevelSteps} 为空时，本字段作为"立即生效"的单阶梯点水位写入 det 子表，
     * {@code timePoint} 兜底为当前时间。
     */
    private Integer waterLevel;

    /**
     * 坡度
     */
    private Integer slope;

    /**
     * 功能id
     */
    private String programId;

    /**
     * 进入模式
     * <p>
     * 控制水位入场路径的来源策略：自然进入 / 直接进入 / 搜索进入 / 智能混合。
     * 缺省时由调用方回填为 {@link EntryModeEnum#SMART_MIXED}。
     */
    private EntryModeEnum entryMode;

    /**
     * 水位峰值上限 —— 直播间当前人数达到该值后,水位入场自动停止触发。
     * <p>
     * 与 {@link #slope} 同属项目级固定配置。{@code null} 表示不更新(保留主表现有值);
     * 显式传 {@code 0} 表示清空峰值上限(回到无上限默认行为)。
     */
    private Integer peak;

    /**
     * 多组水位子表数据 —— 可选。
     * <p>
     * 非空时作为阶梯点位列表写入 det 子表（timePoint + waterLevel），
     * {@link #waterLevel} 字段被忽略。空时回退到 {@link #waterLevel} 单值兼容路径。
     * <p>
     * 与 {@link DispatchWaterLevelStepsUpdateDTO#getSteps()} 类型一致（共享 {@link WaterLevelStep}），
     * 这样单值 DTO 与阶梯 DTO 可在同一调用方代码里通用。
     */
    private List<DispatchWaterLevelStepsUpdateDTO.WaterLevelStep> waterLevelSteps;
}

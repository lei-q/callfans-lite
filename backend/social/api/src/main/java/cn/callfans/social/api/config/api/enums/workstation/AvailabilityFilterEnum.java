package cn.callfans.social.api.config.api.enums.workstation;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 设备可用性筛选项(矩阵总览「设备状态」筛选项取值)。
 *
 * <p>与设计 §九 对齐,共 3 类,互斥:
 * <ul>
 *   <li>{@link #AVAILABLE} —— 通过全部就绪检查:deployed=true 且 isLock=false 且已配置并开启代理
 *       且无近期任务失败。概览卡顶部「可用 157」对应的就是这一档。</li>
 *   <li>{@link #UNAVAILABLE} —— 结构性不可用:任一命中即落入此档
 *       (deployed=false 一键未新机 / isLock=true 人工标注 / 无代理)。概览卡顶部目前没有独立「不可用」
 *       计数,但 filter 可下钻命中。</li>
 *   <li>{@link #ANOMALY} —— 结构上 OK,但最近 7 天内最近一条 SystemTask=FAIL。
 *       概览卡顶部「异常 17」对应的就是这一档。</li>
 * </ul>
 *
 * <p>优先级:UNAVAILABLE > ANOMALY > AVAILABLE。同一台设备只会被分到其中一档,
 * 互斥 3 分,与 /stats 顶部卡保持一致,保证"概览下钻"口径对得上。
 *
 * <p>注:本枚举与 {@link AvailabilityStatusEnum} 同名不同义 —— 后者是"设备卡底色"
 * (AVAILABLE/UNAVAILABLE/PERMISSION_DENIED),受当前用户权限影响;本枚举是"设备状态筛选器",
 * 不看权限,只看设备本身的可用性 + 近期任务失败。
 *
 * @author lja
 * @since 2026-09-24
 */
@Getter
@AllArgsConstructor
public enum AvailabilityFilterEnum implements BaseEnum<String> {
    /** 通过全部就绪检查。 */
    AVAILABLE("availability.filter.available"),
    /** 结构性不可用:未一键新机 / 无代理 / ADB 无响应 / 人工标注。 */
    UNAVAILABLE("availability.filter.unavailable"),
    /** 异常:最近 7 天内最近一条 SystemTask=FAIL。 */
    ANOMALY("availability.filter.anomaly")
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
        return "AVAILABILITY_FILTER";
    }

    @Override
    public String getGroupContent() {
        return "availability.filter";
    }
}

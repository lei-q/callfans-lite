package cn.callfans.social.api.config.api.dto.workstation;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 矩阵总览分页响应体(在 {@link Page} 基础上叠加"当前筛选下"的两项聚合)。
 * <p>
 * 设计目的:避免前端在 {@code /page} 之后再发一次 {@code /stats} 来拿"筛选后的并发数"。
 * <ul>
 *   <li>{@code records} — 当前页的 chip 行(与 {@code Page&lt;ChipVO&gt;} 一致)</li>
 *   <li>{@code total / current / size / pages} — 沿用 Page 字段,直接序列化给前端</li>
 *   <li>{@link #filteredMaxConcurrency} — 当前筛选命中的"动态最大并发"
 *       = Σ 各节点 min(节点命中设备数, imageNum)</li>
 *   <li>{@link #filteredRunning} — 当前筛选命中设备中,正在执行任务的设备数(去重)</li>
 * </ul>
 *
 * @author lja
 * @since 2026-09-04
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class MatrixOverviewPageVO<T> extends Page<T> {

    /**
     * 当前筛选命中设备所属节点的"动态最大并发"累加。
     * <p>口径:Σ 各节点 min(命中筛选设备数, 5) —— 每个节点贡献
     * {@code min(命中筛选设备数, 5)};命中 0 设备不贡献,命中 N ≥ 5 设备贡献 5,
     * 3 设备贡献 3。与"读 ArmServer.maxConcurrency 兜底 5"的区别:不再把节点的
     * 并发数固定为 5,而是按实际命中设备数算上限 —— 节点 3 台设备只占 3 并发,
     * 不被配置项放大。
     * <p>聚合范围:累计到当前页的 chip 范围(chips[0..min(current*size, total)])。
     * 前端是滚动加载:page 1 仅当前页 chips 命中;翻到 page 2 时累加 page 1 + page 2;
     * 翻到末页时累加全集。翻页会单调递增,直到 current*size ≥ total 触顶;
     * 仅 chip-level 或 device-level 筛选条件变化时才跳变。
     */
    private Long filteredMaxConcurrency;

    /**
     * Σ 累计到当前页的 chip 范围上"通过筛选"的设备总数。
     * <p>口径:对 chips[0..min(current*size, total)] 上的设备应用全部设备级筛选后,
     * 累加命中设备数。前端是滚动加载:page 1 仅当前页 chips 命中;翻到 page 2
     * 时累加 page 1 + page 2;翻页会单调递增,直到 current*size ≥ total 触顶;
     * 仅 chip-level 或 device-level 筛选条件变化时才跳变。
     */
    private Long filteredRunning;
}
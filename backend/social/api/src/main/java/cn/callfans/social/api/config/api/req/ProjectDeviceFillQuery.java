package cn.callfans.social.api.config.api.req;

import lombok.Data;

import java.util.List;

/**
 * 项目矩阵总览 · 设备选择面板 · 智能补选请求。
 * <p>纯计算接口,无副作用;按"可用 → 不同芯片分散 → 芯片并发上限"从全库可用设备中
 * 补到 {@code fillCount} 台,返回"已选 + 补选"两份设备 ID 集合。
 *
 * @author lja
 * @since 2026-09-04
 */
@Data
public class ProjectDeviceFillQuery {

    /**
     * 当前已选设备 ID 集合(来自 {@code /device-selector} 查询接口的结果)。
     * 补选范围 = "全库可用设备" - 此集合。
     */
    private List<String> deviceIds;

    /**
     * 目标总数 = 已选 + 补选。
     * <ul>
     *   <li>{@code <= |deviceIds|} → 直接返回已选,补选为空(无需补)</li>
     *   <li>{@code > |deviceIds|} → 补足到该数</li>
     *   <li>{@code <= 0} / null → 视为 0,不补选</li>
     * </ul>
     */
    private Integer fillCount;
}

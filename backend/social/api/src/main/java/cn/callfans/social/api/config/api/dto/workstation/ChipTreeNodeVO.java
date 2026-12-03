package cn.callfans.social.api.config.api.dto.workstation;

import lombok.Data;
import lombok.experimental.Accessors;

/**
 * 芯片类型 → 节点 二级菜单中的节点项。
 * <p>对应 {@code mobile_arm_node} 行,id 字段为节点主键(字符串,防 JS 长整数丢精度),
 * 前端在多选筛选时直接传 {@code chipNodeIds=[...id]}。
 * <p>来源接口 {@code GET /social/workstation/matrix/chip-tree},仅作下拉 / 级联选择数据源,
 * 不含运行时信息(设备数、并发等),如需这些数据请调 {@code /stats} 或 {@code /page}。
 *
 * @author lja
 * @since 2026-10-08
 */
@Data
@Accessors(chain = true)
public class ChipTreeNodeVO {

    /** 节点主键(字符串),用于 OverviewQueryDTO.chipNodeIds 多选传参 */
    private String nodeId;

    /** 节点连接 IP(mobile_arm_node.node_address),运维定位用 */
    private String nodeIp;

    /** 节点状态 ONLINE / OFFLINE(mobile_arm_node.node_state.name()) */
    private String nodeState;
}

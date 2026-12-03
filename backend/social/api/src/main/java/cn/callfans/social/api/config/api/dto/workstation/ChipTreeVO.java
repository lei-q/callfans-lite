package cn.callfans.social.api.config.api.dto.workstation;

import cn.callfans.commons.enums.ArmChipEnum;
import lombok.Data;
import lombok.experimental.Accessors;

import java.util.ArrayList;
import java.util.List;

/**
 * 芯片类型 → 节点 二级菜单的一级项(按 {@link ArmChipEnum} 产出)。
 * <p>来源接口 {@code GET /social/workstation/matrix/chip-tree}:
 * <ul>
 *   <li>无 {@code chip} 参数 → 固定返回全部 chip 项,顺序与 {@link ArmChipEnum#values()} 一致</li>
 *   <li>有 {@code chip} 参数 → 只返回该 chip 的一项(其 {@code nodes} 即该 chip 下全部节点)</li>
 * </ul>
 * <p>{@code nodes} 可能是空列表(代表该芯片类型下暂无挂载节点 / 设备),前端按空数组占位而非隐藏。
 *
 * @author lja
 * @since 2026-10-08
 */
@Data
@Accessors(chain = true)
public class ChipTreeVO {

    /** 芯片类型枚举(枚举 name() 即 chipCode) */
    private ArmChipEnum chip;

    /** 芯片枚举名(= chip.name()),冗余字段方便前端兜底展示 */
    private String chipName;

    /** 该芯片下的节点列表(可能为空列表) */
    private List<ChipTreeNodeVO> nodes;

    /**
     * 防御性 getter:反序列化时 nodes 为 null 自动给空列表,
     * 避免前端遍历 NPE。沿用项目内 DTO 的同样模式。
     */
    public List<ChipTreeNodeVO> getNodes() {
        return nodes == null ? new ArrayList<>(0) : nodes;
    }
}

package cn.callfans.social.api.config.api.dto.workstation;

import lombok.Data;
import lombok.experimental.Accessors;

import java.util.List;

/**
 * 项目矩阵总览 · 设备选择面板的 chip(一组设备 = 一颗芯片 = 一行)。
 *
 * @author lja
 * @since 2026-09-04
 */
@Data
@Accessors(chain = true)
public class ProjectChipGroupVO {

    /** 节点 ID(字符串,防 JS 长整数丢精度) */
    private String chipId;

    /** 节点编号(芯片标识) */
    private String chipCode;

    /** 芯片名称(mobile_arm_server.arm_name) */
    private String chipName;

    /** 节点 IP,运维定位用 */
    private String nodeIp;

    /**
     * 芯片镜像槽位上限 = mobile_arm_node.image_num。
     * 智能补选时按这个判断"本芯片还能补几台" —— 不会超过这个数。
     */
    private int capacity;

    /** 槽位列表,长度固定 = capacity,按 slotNumber 升序;空设备槽位的 slot.device 为 null */
    private List<ProjectSelectorSlotVO> slots;
}

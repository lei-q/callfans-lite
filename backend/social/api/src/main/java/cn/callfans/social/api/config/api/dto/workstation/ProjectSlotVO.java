package cn.callfans.social.api.config.api.dto.workstation;

import lombok.Data;
import lombok.experimental.Accessors;

/**
 * 项目-槽位视图(出参)。ID 字段全部 String,防止 JS Number 丢精度。
 *
 * @author lja
 * @since 2026-08-27
 */
@Data
@Accessors(chain = true)
public class ProjectSlotVO {
    /** 槽位记录主键(workstation_project_slot.id) */
    private String id;

    /** 所属项目 ID(workstation_project.id) */
    private String projectId;

    /** 所属节点 ID(mobile_arm_node.id) */
    private String nodeId;

    /** 槽位序号,同一节点内从 1 起 */
    private Integer slotNumber;

    /** 绑定的设备 ID(mobile_device.id),未绑定时为 null */
    private String deviceId;
}
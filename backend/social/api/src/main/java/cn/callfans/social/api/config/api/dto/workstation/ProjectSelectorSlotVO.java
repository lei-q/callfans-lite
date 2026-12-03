package cn.callfans.social.api.config.api.dto.workstation;

import lombok.Data;
import lombok.experimental.Accessors;

/**
 * 项目矩阵总览 · 设备选择面板的单个 slot(对应一张设备卡片)。
 *
 * @author lja
 * @since 2026-09-04
 */
@Data
@Accessors(chain = true)
public class ProjectSelectorSlotVO {

    /** 槽位序号(1-capacity) */
    private int slotNumber;

    /** 所属节点 ID */
    private String chipId;

    /** 设备 ID(字符串,防 JS 长整数丢精度);空槽位时为 null */
    private String deviceId;

    /** 是否被选中。已选设备 = true;空槽位 = false */
    private boolean selected;

    /**
     * 灰色态:用户在面板里"点掉了"某设备 → 不会真正从已选集合中移除,
     * 而是把对应 slot 标 dimmed,这样前端可保留视觉位置,后续"取消选择"按钮一键清空。
     * 仅 "当前已选" 中的设备可能 dimmed;补选结果不被 dimmed。
     */
    private boolean dimmed;

    /**
     * 补选标记:本次请求"智能补选"新增的设备 → dimmed=false 但 addedByFill=true,
     * 前端可高亮"新补的"作为提示。空槽 / 已选设备 = false。
     */
    private boolean addedByFill;
}

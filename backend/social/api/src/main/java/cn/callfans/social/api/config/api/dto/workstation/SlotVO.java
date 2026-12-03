package cn.callfans.social.api.config.api.dto.workstation;

import lombok.Data;
import lombok.experimental.Accessors;

/**
 * 槽位视图模型(网格中的一张卡片)。
 *
 * @author lja
 * @since 2026-08-27
 */
@Data
@Accessors(chain = true)
public class SlotVO {
    /** 所属节点 ID,字符串防 JS 丢精度 */
    private String chipId;
    /** 设备(可能为 null:未新机) */
    private DeviceVO device;
}
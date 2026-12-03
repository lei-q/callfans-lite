package cn.callfans.social.api.config.api.dto.workstation;

import cn.callfans.social.api.config.api.enums.DeviceStatus;
import lombok.Data;
import lombok.experimental.Accessors;

import java.util.List;

/**
 * 单个项目详情 VO(项目主体 + 已绑定槽位列表 + 设备统计摘要)。
 * 取代 controller 里的 Map&lt;String, Object&gt; 组装,字段全部具名。
 *
 * @author lja
 * @since 2026-08-27
 */
@Data
@Accessors(chain = true)
public class ProjectDetailVO {

    /** 项目 ID(来自 workstation_project) */
    private String projectId;

    /** 项目主体(来自 workstation_project) */
    private String projectName;

    /** 关联芯片数(distinct mobile_arm_node.id from bound slots) */
    private Integer chipCount;

    /** 关联范围 = 已绑定设备总数(slots 行数,每行对应一台设备) */
    private Integer scopeCount;

    /** 可用设备数(满足 6 条件:已初始化 / 在线 / ADB 通 / 检测成功 / 代理开 / 未禁用) */
    private Integer availableCount;

    /** 不可用设备数(6 条件任一不满足) */
    private Integer unavailableCount;

    /** 设备状态摘要(枚举) */
    private DeviceStatus deviceStatus;
}
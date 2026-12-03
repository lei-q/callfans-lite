package cn.callfans.social.api.config.api.dto.workstation;

import lombok.Data;
import lombok.experimental.Accessors;

import java.util.List;

/**
 * 项目矩阵总览 · 设备选择面板 · 智能补选响应。
 * <p>仅返回"最终选中的设备 ID 集合":已选在前、补选在后、去重。
 *
 * @author lja
 * @since 2026-09-04
 */
@Data
@Accessors(chain = true)
public class ProjectDeviceFillVO {

    /**
     * 最终选中的设备 ID 集合:
     * <ul>
     *   <li>顺序 = 已选(入参 deviceIds)在前,补选设备接其后</li>
     *   <li>去重(同一 ID 只保留一份)</li>
     *   <li>size = 已选数 + 补选数 - 重叠数</li>
     * </ul>
     * <p>受"全库可用设备数"上限影响 —— 候选不足时该集合可能小于"已选 + 补选目标数"。
     */
    private List<String> deviceIds;
}

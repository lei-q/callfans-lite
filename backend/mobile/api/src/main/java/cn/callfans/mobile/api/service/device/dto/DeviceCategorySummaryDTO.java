package cn.callfans.mobile.api.service.device.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 设备类别汇总DTO
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class DeviceCategorySummaryDTO {

    /**
     * 设备类别
     */
    private String deviceCategory;

    /**
     * 设备总数
     */
    private Long totalCount;

    /**
     * 在线设备数
     */
    private Long onlineCount;

    /**
     * 离线设备数
     */
    private Long offlineCount;

    /**
     * 已绑定设备数
     */
    private Long boundCount;

    /**
     * 未绑定设备数
     */
    private Long unboundCount;
}
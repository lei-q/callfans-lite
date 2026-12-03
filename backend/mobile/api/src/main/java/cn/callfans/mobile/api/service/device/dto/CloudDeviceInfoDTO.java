package cn.callfans.mobile.api.service.device.dto;

import cn.callfans.commons.enums.ArmChipEnum;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 云机设备信息（投屏时使用）。
 * <p>
 * 云机的画面在云平台容器内，投屏时前端拿不到容器 IP，必须由后端用平台云机编号
 * （{@code phoneCode}）向云平台申请一次性连接凭证，这里的 {@code deviceCode} 就是
 * 平台云机编号。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudDeviceInfoDTO {

    /**
     * 设备主键 ID
     */
    private Long deviceId;

    /**
     * 平台云机编号（phoneCode），投屏时传给云平台
     */
    private String deviceCode;

    /**
     * 设备状态（ONLINE / OFFLINE），为刷新节点时落的运行状态快照
     */
    private String deviceStatus;

    /**
     * 节点（板卡）编号
     */
    private Long nodeId;

    /**
     * 容器序号（板卡槽位）
     */
    private Integer conIdx;

    /**
     * 所属服务器的芯片类型，云机为 {@link ArmChipEnum#CLOUD_PHONE}
     */
    private ArmChipEnum chip;
}

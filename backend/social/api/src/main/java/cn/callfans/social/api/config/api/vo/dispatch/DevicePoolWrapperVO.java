package cn.callfans.social.api.config.api.vo.dispatch;

import lombok.Data;

import java.util.List;

@Data
public class DevicePoolWrapperVO {

    /**
     * 项目设备池
     */
    private List<DevicePoolVO> projectDevicePool;

    /**
     * 事件设备池
     */
    private List<DevicePoolVO> eventDevicePool;
}

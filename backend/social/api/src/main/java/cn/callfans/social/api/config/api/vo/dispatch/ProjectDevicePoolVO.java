package cn.callfans.social.api.config.api.vo.dispatch;

import cn.callfans.social.api.config.api.enums.DeviceStateEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import lombok.Data;

import java.util.List;

@Data
public class ProjectDevicePoolVO {

    /**
     * 项目id
     */
    private String projectId;

    /**
     * 设备ID
     */
    private String deviceId;

    /**
     * 设备IP
     */
    private String deviceIp;

    /**
     * 账号名称
     */
    private String accountName;

    /**
     * 设备状态
     */
    private DeviceStateEnum deviceStatus;

    /**
     * 设备状态值
     */
    private String deviceStatusName;

    /**
     * 运行次数
     */
    private Long operationNum = 0L;

    /**
     * 事件任务状态
     */
    private TaskStatusEnum eventTaskStatus;

    /**
     * 设备标签
     */
    private List<String> deviceTagList;

    /**
     * 事件集合
     */
    private List<ProjectEventVO> eventList;


}

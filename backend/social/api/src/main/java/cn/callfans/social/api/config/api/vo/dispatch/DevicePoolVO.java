package cn.callfans.social.api.config.api.vo.dispatch;

import cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum;
import lombok.Data;

import java.util.List;

@Data
public class DevicePoolVO {

    /**
     * 设备id
     */
    private String deviceId;

    /**
     * 设备ip
     */
    private String deviceIp;

    /**
     * 账号ID
     */
    private String accountId;
    /**
     * 账号名称
     */
    private String accountName;

    /**
     * 设备标签
     */
    private List<String> deviceTagList;

    /**
     * 账号状态 空闲 蓝色/活动中 绿色/队列中 黄色/禁用 灰色/异常状态 红色
     */
    private ProjectAccountStatusEnum accountStatus = ProjectAccountStatusEnum.IDLE;
    /**
     * 账号状态值
     */
    private String accountStatusName;
    /**
     * 运行次数
     */
    private Integer operationNum = 0;

    /**
     * 是否人工调度禁用（来自 Redis Set 标记，与 accountStatus=DISABLED 配合区分禁用来源）
     */
    private Boolean manuallyDisabled = false;

    /**
     * 今日运行次数（自然日 0 点起，本项目内该设备创建的任务数；operationNum 仍为累计）。
     */
    private Integer todayOperationNum = 0;

    /**
     * 平台账号类型名称（如 小红书 / TikTok），由设备池 accountId -> social_account 解析。
     */
    private String platformName;

    /**
     * 设备名称/别名（mobile_device.device_aliases，缺省回退 device_name / deviceIp）。
     */
    private String deviceName;

    /**
     * 「活动中」原因（只读，R21）：EXECUTING=有未结束任务（执行中/待执行/排队）；
     * STANDBY_IN_ROOM=无未结束任务但设备在直播间待命（池状态 ACTIVE 或 RC 入场保留）；NONE=其它。
     */
    private String activeReason;
}

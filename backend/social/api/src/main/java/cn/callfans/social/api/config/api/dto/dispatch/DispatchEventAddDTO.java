package cn.callfans.social.api.config.api.dto.dispatch;

import cn.callfans.social.api.config.api.enums.*;
import cn.callfans.social.api.config.api.vo.dispatch.DeviceInfoVO;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Data
public class DispatchEventAddDTO {
    /**
     * 关联项目ID
     */
    private String projectId;

    /**
     * 事件名称
     */
    private String eventName;

    // ================= 设备选择 =================
    /**
     * 设备指派模式 (对应下拉框，如：RANDOM_DEVICE, SPECIFIC_DEVICE)
     */
    private DeviceAssignModeEnum deviceAssignMode;

    /**
     * 设备列表（含 deviceId + deviceIp）
     */
    private List<DeviceInfoVO> devices;

    /**
     * 执行数量
     */
    private Integer executeCount;


    // ================= 默认策略 =================
//    /**
//     * 事件模式 (例如：EventModeEnum.ONE_TIME_TASK)
//     */
//    private EventModeEnum eventMode;

    /**
     * 入场节奏
     */
    private EntryRhythmEnum entryRhythm;

    /**
     * 离场节奏
     */
    private ExitRhythmEnum exitRhythm;

//    /**
//     * 进入模式
//     */
//    private EntryModeEnum entryMode;

    /**
     * 单台操作频率
     */
    private OperationFrequencyEnum operationFrequency;

    /**
     * 自定义单台操作频率
     */
    private String customOperationFrequency;

//    /**
//     * 仿真行为
//     */
//    private SimulationBehaviorEnum simulationBehavior;

    // ================= 风控策略=================
    /**
     * 动作失败率阈值
     */
    private Double actionFailureRate;

    /**
     * 熔断策略 (可定义为 String 或对应的枚举)
     */
    private BlockStrategyEnum blockStrategy;

    /**
     * 设备排除 (开关)
     */
    private Boolean deviceExclusion = true;

    /**
     * 异常设备记录 (开关)
     */
    private Boolean abnormalDeviceRecord = true;

    // 内容策略
    /**
     * 互动模式
     */
    private InteractionEnum interactionMode;

    /**
     * 互动亲密(条/min)
     */
    private Integer interactionIntimacy;

    /**
     * 话题控制台
     */
    private Map<String, Object> topicControl;

    /**
     * 匹配标签
     */
    private TagEnum matchTag;

    /**
     * 设备类型
     */
    private String topicDeviceType;

    /**
     * 设备指定
     */
    private String topicDeviceAssign;

    /**
     *  扩容模式
     */
    private ExpansionEnum expansionMode;

    /**
     * 预设话题池类型
     */
    private TopicPoolTypeEnum topicPoolType;

    /**
     * 预设话题池
     */
    private List<String> topicPool;

    /**
     * 话题配置列表（含权重、话术等）
     */
    private List<Map<String, Object>> topics;

    // ================= 执行时间 =================
    /**
     * 执行周期
     */
    private ExecuteCycleEnum executeCycle;

    /**
     * 自定义周期
     */
    private String customCycle;

    /**
     * 事件开始时间
     */
    private LocalDateTime startTime;

    /**
     * 事件结束时间
     */
    private LocalDateTime endTime;

    // ================= 任务脚本 =================
    /**
     * 应用ID
     */
    private String appId;

    /**
     * 任务功能id
     */
    private String programId;

    /**
     * 任务数据
     */
    private Map<String, Object> taskData;


    /**
     * 事件轨道
     */
    private String track;

    /**
     * 事件状态
     */
    private String eventStatus;

    /**
     * 设备总数
     */
    private Integer totalDevices;
}
package cn.callfans.social.api.config.api.dto.dispatch;

import cn.callfans.social.api.config.api.enums.*;
import cn.callfans.social.api.config.api.vo.dispatch.DeviceInfoVO;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Data
public class DispatchEventUpdateDTO {
    /**
     * 事件ID
     */
    private String eventId;
    /**
     * 事件名称
     */
    private String eventName;
    /**
     * 开始 时间
     */
    private LocalDateTime startTime;
    /**
     * 结束 时间
     */
    private LocalDateTime endTime;
    /**
     * 功能id
     */
    private String programId;
    /**
     * 执行次数
     */
    private Integer executeCount;
    /**
     * 设备列表（含 deviceId + deviceIp）
     */
    private List<DeviceInfoVO> devices;
    /**
     * 任务数据
     */
    private Map<String, Object> taskData;
    /**
     * 轨迹
     */
    private String track;

    // ================= 设备选择 =================
    /**
     * 设备分配模式
     */
    private DeviceAssignModeEnum deviceAssignMode;

    // ================= 默认策略 =================
//    /**
//     * 事件模式
//     */
//    private EventModeEnum eventMode;
    /**
     * 入口模式
     */
    private EntryRhythmEnum entryRhythm;
    /**
     * 出口模式
     */
    private ExitRhythmEnum exitRhythm;
//    /**
//     * 进入模式
//     */
//    private EntryModeEnum entryMode;
    /**
     * 操作频率
     */
    private OperationFrequencyEnum operationFrequency;
    /**
     * 自定义操作频率
     */
    private String customOperationFrequency;
//    /**
//     * 模拟行为
//     */
//    private SimulationBehaviorEnum simulationBehavior;

    // ================= 风控策略 =================
    /**
     * 行为失败率
     */
    private Double actionFailureRate;
    /**
     * 屏蔽策略
     */
    private BlockStrategyEnum blockStrategy;
    /**
     * 设备排除
     */
    private Boolean deviceExclusion;
    /**
     * 异常设备记录
     */
    private Boolean abnormalDeviceRecord;

    // ================= 内容策略 =================
    /**
     * 互动模式
     */
    private String interactionMode;
    /**
     * 互动亲密度
     */
    private Integer interactionIntimacy;
    /**
     * 互动数量
     */
    private Map<String, Object> topicControl;
    /**
     * 匹配标签
     */
    private TagEnum matchTag;
    /**
     * 匹配标签数量
     */
    private String topicDeviceType;
    /**
     * 设备分配
     */
    private String topicDeviceAssign;
    /**
     * 扩容模式
     */
    private String expansionMode;
    /**
     * 扩容数量
     */
    private TopicPoolTypeEnum topicPoolType;
    /**
     * 扩容标签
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
     * 自定义执行周期
     */
    private String customCycle;

    /**
     * 事件状态
     */
    private String eventStatus;

    /**
     * 设备总数
     */
    private Integer totalDevices;

    /**
     * 是否霸屏
     */
    private Boolean isScreenDominance;
}

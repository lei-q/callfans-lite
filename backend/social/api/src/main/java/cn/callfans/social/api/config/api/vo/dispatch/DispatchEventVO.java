package cn.callfans.social.api.config.api.vo.dispatch;

import cn.callfans.social.api.config.api.enums.MobileTaskCategory;
import cn.callfans.social.api.config.api.enums.ProjectEventStatusEnum;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Data
public class DispatchEventVO {
    private String eventId;
    private String eventName;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private String programId;
    private String track;

    // 行为策略
    private String eventMode;
    private String entryRhythm;
    private String exitRhythm;
    private String entryMode;
    private String operationFrequency;
    private String customOperationFrequency;
    private String simulationBehavior;
    private String executeCycle;
    private String customCycle;
    private String expansionMode;
    private String extractMode;
    private Integer totalDevices;

    // 风控策略
    private Double actionFailureRate;
    private String blockStrategy;
    private Boolean deviceExclusion;
    private Boolean abnormalDeviceRecord;

    // 内容策略
    private String interactionMode;
    private Integer interactionIntimacy;
    private Map<String, Object> topicControl;
    private String matchTag;
    private String topicDeviceType;
    private String topicDeviceAssign;
    private String topicPoolType;
    private List<String> topicPool;

    // 设备统计
    /**
     * 已执行设备数
     */
    private Integer executedDeviceCount;

    /**
     * 任务成功数（taskStatus = SUCCESS）
     */
    private Integer successCount;

    /**
     * 任务失败数（taskStatus = FAIL / CANCEL / TIMEOUT）
     */
    private Integer failureCount;

    /**
     * 设备列表
     */
    private List<DeviceInfoVO> devices;

    /**
     * 事件状态枚举值
     */
    private ProjectEventStatusEnum eventStatus;
    /**
     * 事件状态中文名
     */
    private String eventStatusName;

    /**
     * 失败原因 i18n key（仅风控触发的 PAUSED/FAILED 时非空）
     */
    private String failReasonKey;

    /**
     * 失败原因本地化名称（仅风控触发的 PAUSED/FAILED 时非空）
     */
    private String failReasonName;

    /**
     * 任务数据
     */
    private Map<String, Object> taskData;

    /**
     * 话题配置列表
     */
    private List<Map<String, Object>> topics;

    /**
     * 应用ID
     */
    private String appId;

    /**
     * 任务类型
     */
    private MobileTaskCategory taskCategory;

    /**
     * 脚本名称
     */
    private String programName;

    /**
     * 内容数量
     */
    private Integer contentCount;

    /**
     * 该事件当前正在执行（未结束）的 RPA 任务 id（最新一条未结束任务的 rpaJobId）；没有则 null。
     */
    private String rapTaskId;

    /**
     * 该事件当前是否处于霸屏中（取 CONTENT_STRATEGY.isFullScreen；霸屏任务全部终态/取消霸屏后为 false）。
     */
    private Boolean screenDominance;

    /**
     * 正在霸屏的话题 id（霸屏触发时传入的 topicId，Redis dispatch:event:screen-dominance-topic:{eventId}）；取不到为 null。
     */
    private String screenDominanceTopicId;

    /**
     * 设备不足：事件已结束分配阶段且分配到的设备少于计划数（failReason 为 device_shortage）。
     * 前端用它区分「爬坡中」与「设备不足」。
     */
    private Boolean deviceShortage;
}

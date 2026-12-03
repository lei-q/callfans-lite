package cn.callfans.social.api.config.api.vo.dispatch;

import cn.callfans.social.api.config.api.enums.EntryModeEnum;
import cn.callfans.social.api.config.api.enums.MobileTaskCategory;
import cn.callfans.social.api.config.api.enums.ProjectBusinessEnum;
import cn.callfans.social.api.config.api.enums.ProjectPriorityEnum;
import cn.callfans.social.api.config.api.enums.ProjectStatusEnum;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProjectPageVO {
    /**
     * 项目ID
     */
    private String projectId;
    /**
     * 项目名称
     */
    private String projectName;
    /**
     * 业务场景 直播间运维/社媒内容分发/聊天群聊维护
     */
    private ProjectBusinessEnum business;
    /**
     * 业务场景名称
     */
    private String businessName;

    /**
     * 应用ID
     */
    private String appId;
    /**
     * 平台名称
     */
    private String appName;
    /**
     * 目标URL
     */
    private String targetUrl;
    /**
     * 开始时间
     */
    private LocalDateTime startTime;
    /**
     * 结束时间
     */
    private LocalDateTime endTime;
    /**
     * 优先级 高/中/低
     */
    private ProjectPriorityEnum priority;
    /**
     * 优先级名称
     */
    private String priorityName;
    /**
     * 项目状态 配置中/执行中/已结束
     */
    private ProjectStatusEnum projectStatus;
    /**
     * 项目状态名称
     */
    private String projectStatusName;
    /**
     * 设备范围(设备数量)
     */
    private Integer deviceScope;

    /**
     * 设备ID集合
     */
    private List<String> deviceIds;

    /**
     * 项目开始时间
     */
    private LocalDateTime projectStartTime;

    /**
     * 水位数量
     */
    private Integer waterLevel;

    /**
     * 创建时间
     */
    private LocalDateTime crateTime;

    /**
     * 功能id
     */
    private String programId;

    /**
     * 坡度
     */
    private Integer slope;

    /**
     * 入场模式
     */
    private EntryModeEnum entryMode;

    /**
     * 主播号
     */
    private String anchorId;

    /**
     * 主播名称
     */
    private String anchorName;

    /**
     * 直播间观众清单抓取开关：开启=true / 关闭=false。
     * <p>
     * 透传给前端做表单回显；{@code ClueConvertDispatchJob} 据此判断是否触发 CLUE 脚本派单。
     */
    private Boolean audienceListCapture;

    /**
     * 直播间评论用户抓取开关：开启=true / 关闭=false。
     */
    private Boolean commentUserCapture;

    /**
     * 水位阶梯点位列表 —— 项目详情接口返回该项目的全部阶梯水位值。
     * <p>
     * 来源：{@code social_dispatch_water_level_config_det} 子表，按 timePoint 升序。
     * 与 {@link #waterLevel}（当前生效水位，按 timePoint &lt;= NOW() 取最大）配套：
     * 前端可同时拿到"当前生效水位 + 完整阶梯曲线"，完整可视化水位阶梯配置。
     */
    private List<WaterLevelStepVO> waterLevelSteps;

    /**
     * 水位峰值上限 —— 直播间当前人数达到该值后水位入场自动停止。
     * <p>
     * 来源：{@code social_dispatch_water_level_config.peak}，项目级固定配置。
     * {@code null} 表示未设置(无上限)。前端可配套展示"当前水位 / 峰值"。
     */
    private Integer peak;

    /**
     * 直播间结束倒计时分钟数，默认 15。
     * <p>
     * 来源：{@code social_dispatch_project.live_room_over_countdown_minutes}，项目级固定配置。
     * {@code null} 时 {@code LiveRoomOverCountdownJob} 与 {@code WaterLevelWebSocketHandler}
     * 均按 15 fallback。
     */
    private Integer liveRoomOverCountdownMinutes;

    /**
     * 到达开始时间后是否自动启动项目（历史项目为 false）。
     */
    private Boolean autoStart;
}

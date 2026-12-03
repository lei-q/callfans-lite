package cn.callfans.social.api.config.api.dto.dispatch;

import cn.callfans.social.api.config.api.enums.ProjectBusinessEnum;
import cn.callfans.social.api.config.api.enums.ProjectPriorityEnum;
import cn.callfans.social.api.config.api.enums.ProjectStatusEnum;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 项目添加参数
 */
@Data
public class ProjectAddDTO {

    /**
     * 项目名称
     */
    private String projectName;
    /**
     * 业务场景 直播间运维/社媒内容分发/聊天群聊维护
     */
    private ProjectBusinessEnum business;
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
//    /**
//     * 项目状态 配置中/执行中/已结束
//     */
//    private ProjectStatusEnum projectStatus;
    /**
     * 设备范围(设备数量)
     */
    private Integer deviceScope;

    /**
     * 设备ID集合
     */
    private List<String> deviceIds;

    /**
     * 主播号
     */
    private String anchorId;

    /**
     * 主播名称（传给 RPA 脚本作为变量）
     */
    private String anchorName;

    /**
     * 直播间观众清单抓取开关：开启=true / 关闭=false（默认）。
     * <p>
     * {@code ClueConvertDispatchJob} 在派单循环中读取，任一开关开启才触发脚本派单；
     * 默认两个开关都是关闭（false），与"新增项目表单里默认全部为"否""对齐。
     */
    private Boolean audienceListCapture;

    /**
     * 直播间评论用户抓取开关：开启=true / 关闭=false（默认）。
     */
    private Boolean commentUserCapture;

    /**
     * 直播间结束倒计时分钟数，默认 15。可空，null 时按 15 入库。
     */
    private Integer liveRoomOverCountdownMinutes;

    /**
     * 到达开始时间后是否自动启动项目，默认 false（null 视为 false）。
     */
    private Boolean autoStart;
}

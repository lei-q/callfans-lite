package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import cn.callfans.social.api.config.api.enums.ProjectBusinessEnum;
import cn.callfans.social.api.config.api.enums.ProjectPriorityEnum;
import cn.callfans.social.api.config.api.enums.ProjectStatusEnum;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@AllArgsConstructor
@NoArgsConstructor
@TableName("social_dispatch_project")
public class DispatchProject extends BaseProfile {
    /**
     * 主键id
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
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
    /**
     * 项目状态 配置中/执行中/已结束
     */
    private ProjectStatusEnum projectStatus;
    /**
     * 设备范围(设备数量)
     */
    private Integer deviceScope;

    /**
     * 当前执行会话开始时间
     */
    private LocalDateTime executionStartTime;

    /**
     * 累计已执行秒数
     */
    private Long executedSeconds;

    /**
     * 主播号
     */
    private String anchorId;

    /**
     * 主播名称（传给 RPA 脚本作为变量）
     */
    private String anchorName;

    /**
     * 直播间观众清单抓取开关：开启=1（true）/ 关闭=0（false）。
     * 由 {@code ClueConvertDispatchJob} 在派单循环中读取 —— 任一开关开启才触发脚本派单。
     * <p>
     * 默认 false；新增项目入参为 {@code null} 时按 false 处理。
     */
    private Boolean audienceListCapture;

    /**
     * 直播间评论用户抓取开关：开启=1（true）/ 关闭=0（false）。
     * 语义同 {@link #audienceListCapture}，与 CLUE 脚本的"观众清单/评论用户抓取"一一对应。
     */
    private Boolean commentUserCapture;

    /**
     * 直播间结束倒计时分钟数，默认 15。写入 addProject / editProject 时由前端表单传入；
     * null 时 {@code LiveRoomOverCountdownJob} 与 {@code WaterLevelWebSocketHandler}
     * 均按 15 fallback（与历史硬编码行为一致）。
     * <ul>
     *   <li>{@code LiveRoomOverCountdownJob#handleKey} 用此值计算 "距首次触发多久后终止项目"</li>
     *   <li>{@code WaterLevelWebSocketHandler#attachLiveRoomOverFlag} 用此值计算 "点继续后多久内 isOver=false"</li>
     * </ul>
     */
    private Integer liveRoomOverCountdownMinutes;

    /**
     * 直播间人数监控 XXL-Job ID（每 10 秒一次，缓存与 currentLevel 偏差超 1 分钟触发入场脚本）
     */
    private Integer monitorJobId;

    /**
     * 直播线索转化 XXL-Job ID（每分钟一次，按枚举 CLUE 查询脚本并行派发到手机）
     * <p>
     * 项目开始时由 ClueConvertJobLifecycleManager 注册；项目暂停/终止/删除时移除。
     */
    private Integer clueConvertJobId;

    /**
     * 到达 startTime 后是否自动启动项目（0=否 1=是，默认 false）。
     * 由 {@code ProjectAutoStartJob} 每分钟扫描；仅对 CONFIGURING 且 startTime&lt;=now 的项目生效。
     */
    private Boolean autoStart;

    /**
     * 项目级默认策略 JSON：{behaviorStrategy:{..}, riskStrategy:{..}, contentStrategy:{..}}，
     * 对之后新建的事件生效；null 表示未保存过（取现有常量默认）。
     */
    private String defaultStrategy;
    /**
     * 实际终止/结束时间（R22）：紧急终止时写入当前时间；null 表示未提前终止（水位图以计划 endTime / 当前时间为准）。
     */
    private LocalDateTime actualEndTime;
}

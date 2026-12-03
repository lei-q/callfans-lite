package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import cn.callfans.social.api.config.api.enums.EntryModeEnum;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@AllArgsConstructor
@NoArgsConstructor
@TableName("social_dispatch_water_level_log")
public class DispatchWaterLevelLog extends BaseProfile {
    @TableId(value = "id", type = IdType.AUTO)
    /**
     * 主键id
     */
    private Long id;
    /**
     * 项目id
     */
    private Long projectId;
    /**
     * 水位
     */
    private Integer waterLevel;
    /**
     * 坡度
     */
    private Integer slope;
    /**
     * 当前水位
     */
    private Integer currentLevel;
    /**
     * 峰值
     */
    private Integer peakLevel;
    /**
     * 掉落率
     */
    private BigDecimal dropRate;
    /**
     * 记录时间
     */
    private LocalDateTime recordTime;

    /**
     * 功能id
     */
    private String programId;

    /**
     * 设备进入数量
     * <p>
     * 本分钟内调度成功的任务数（排除离场任务）。由 {@code WaterLevelLogPersistenceService} 独立
     * 统计后写入，{@code WaterLevelTaskManager} / {@code LiveRoomViewerMonitorJobHandler}
     * 都不再直接计算该字段。
     */
    private Integer entryDeviceNum;

    /**
     * 进入模式
     * <p>
     * 控制设备水位入场路径的来源策略：自然进入（NATURAL_ENTRY）/ 直接进入（DIRECT_ENTRY）/
     * 搜索进入（SEARCH_ENTRY）/ 智能混合（SMART_MIXED，默认）。
     * 由 {@code DispatchController.updateWaterLevel} 写入，并在入场时透传给 RPA 脚本
     * 作为 {@code entry_mode} 变量。
     */
    private EntryModeEnum entryMode;

    /**
     * 直播间结束"继续"时间（{@code yyyy-MM-dd HH:mm:ss} 字符串）。
     * <p>
     * 由 {@code DispatchController.liveOverContinue} 在用户点击继续时 INSERT 一条日志行写入，
     * 同一行的 {@link #currentLevel} 等字段为 NULL（continue 是离散事件，不是水位快照）。
     * <p>
     * {@code WaterLevelWebSocketHandler} 每次推送读该项目 {@code continue_time} 最大的那条，
     * 透传给前端作为 {@code continueTime} 字段 —— 解决"刷新/重连 WS 后 continueTime 丢失"。
     */
    private String continueTime;

    /**
     * 直播间是否结束（分钟级快照）。
     * <p>
     * 每分钟 {@code WaterLevelLogPersistenceService.persistOneMinute} 写入水位日志时，
     * 同步从 {@code LiveRoomViewerCache.readLatest} 取最新一条缓存的 {@code isOver} 一并存进来。
     * <p>
     * 三种值：
     * <ul>
     *     <li>{@code null} —— 旧日志（字段上线前的历史记录）或缓存里没上报过；handler 在
     *         该分钟不写 isOver 字段，前端按 false 兜底；</li>
     *     <li>{@code false} —— 直播间在该分钟"未结束"；</li>
     *     <li>{@code true} —— 直播间在该分钟"已结束"。</li>
     * </ul>
     * 用户点击"继续"时由 {@code persistContinue} 写入一行 {@code isOver=true} 的日志，
     * 与直播间真实状态（已结束）一致；前端 chart 在 continueTime 对应帧及其后 N 分钟内
     * 由 {@code WaterLevelWebSocketHandler} 按 continueTime 强制覆盖为 {@code false}，
     * 与 {@link #continueTime} 字段强一致 —— 详见
     * {@code WaterLevelWebSocketHandler.attachLiveRoomOverFlag} 的"继续窗口"逻辑。
     * <p>
     * 早期实现曾把这一行写为 {@code isOver=false}，但会让下一次 WS 推送读到
     * {@code dbIsOver=false} 后命中"清 countdownKey / continueKey"分支，把刚刚
     * 由 {@code liveOverContinue} 接口 SET 的倒计时 key 删掉，
     * {@code LiveRoomOverCountdownJob} 永远扫不到 key → 倒计时结束后不会自动终止项目。
     * 现统一为 {@code true}，前端 UI 不受影响（由"继续窗口"覆盖保证）。
     * <p>
     * {@code WaterLevelWebSocketHandler} 推 chart 时按分钟读这个字段，缺失时 carry-forward
     * 上一帧已知值；最后一帧再被"当前态"覆盖一次。
     */
    private Boolean isOver;
}

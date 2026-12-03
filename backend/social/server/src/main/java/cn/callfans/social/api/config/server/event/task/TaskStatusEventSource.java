package cn.callfans.social.api.config.server.event.task;

import cn.callfans.social.api.config.api.entities.SystemTask;
import cn.callfans.social.api.config.api.entities.SystemTaskLog;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class TaskStatusEventSource{
    /**
     * 任务
     */
    private SystemTask systemTask;

    /**
     * 任务日志
     */
    private SystemTaskLog systemTaskLog;

    /**
     * 用户id
     */
    private Long userId;

    /**
     * RPA 回调携带的任务结束时间戳（秒级，已归一化）。
     * 仅 RPA 主动回调场景有值；正常 execute 轮询场景为 null，由监听链路轮询 RPA 的 finishTime 获取。
     */
    private Long endTime;

    /**
     * RPA 回调携带的任务终态 state（SUCCESSFUL/FAILED/CANCELED/TIMEOUT）。
     * <p>
     * 方案 D（回调驱动 + 超时兜底）：RPA 回调到达时，MobileController 把 req.state 透传到本字段。
     * SyncTaskStatusListen 监听到事件后：
     * <ul>
     *   <li>本字段为终态 → 直接处理，不进入 while+sleep 轮询（线程占用 < 200ms）</li>
     *   <li>本字段为 null 或非终态 → 兜底走 ScheduledExecutor 轮询</li>
     * </ul>
     * 非回调场景（TaskExecutorService.execute 同步发布的事件）本字段为 null。
     */
    private String callbackState;
}

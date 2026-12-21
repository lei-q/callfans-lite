package cn.callfans.social.api.config.api.service;

import cn.callfans.social.api.config.api.dto.task.SystemTaskLogPageDTO;
import cn.callfans.social.api.config.api.dto.task.TaskCancelDTO;
import cn.callfans.social.api.config.api.dto.task.TaskIdsDTO;
import cn.callfans.social.api.config.api.vo.task.SystemTaskLogPageVO;
import cn.callfans.social.api.config.api.entities.SystemTaskLog;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.IService;

public interface ISystemTaskLogService extends IService<SystemTaskLog> {
    /**
     * 根据任务ID查询任务日志
     * @param systemTaskLogPageDTO 查询参数
     * @return 结果
     */
    Page<SystemTaskLogPageVO> queryTaskPageByTaskId(SystemTaskLogPageDTO systemTaskLogPageDTO);

    /**
     * 取消任务
     * @param taskCancelDTO 取消参数
     */
    void cancelTask(TaskCancelDTO taskCancelDTO);

    /**
     * 取消任务 —— 风控暂停场景专用重载。
     *
     * <p>与 {@link #cancelTask(TaskCancelDTO)} 的差异:
     * <ul>
     *   <li>当 {@code pauseEvent = true} 时,跳过事务 afterCommit 阶段对
     *       {@code social_dispatch_event.event_status} 的自动收敛
     *       (CANCELLED / FAILED / FINISHED) —— 由调用方自行写 PAUSED(可恢复)。</li>
     *   <li>不影响 SystemTaskLog / DispatchJobTask / DispatchDevicePool 的取消逻辑,
     *       这些步骤与 {@code pauseEvent = false} 完全一致。</li>
     * </ul>
     *
     * <p>使用方:
     * <ul>
     *   <li>{@link cn.callfans.social.api.config.server.impl.dispatch.EventExecutionService#pauseEventForRiskControl}
     *       —— 风控熔断暂停,以 {@code true} 调用</li>
     *   <li>管理后台"取消任务"按钮、{@code POST /social/task/log/cancel} —— 以 {@code false} 调用
     *       (走默认重载,内部转发到 {@code cancelTask(dto, false)})</li>
     * </ul>
     *
     * @param taskCancelDTO 取消参数
     * @param pauseEvent     true 表示"风控暂停"模式 —— 跳过 afterCommit 事件状态维护;
     *                      false 表示常规取消(与原 {@link #cancelTask(TaskCancelDTO)} 行为一致)
     */
    void cancelTask(TaskCancelDTO taskCancelDTO, boolean pauseEvent);

    /**
     * 批量取消任务：逐条复用 {@link #cancelTask(TaskCancelDTO)}，单条失败不影响其它任务。
     *
     * @param taskIdsDTO 任务id集合
     * @return 取消失败的任务数量
     */
    int batchCancelTask(TaskIdsDTO taskIdsDTO);
}

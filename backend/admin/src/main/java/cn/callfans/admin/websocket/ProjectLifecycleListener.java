package cn.callfans.admin.websocket;

import cn.callfans.social.api.config.api.event.ProjectLifecycleEvent;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class ProjectLifecycleListener {

    @Resource
    private JobTaskWebSocketHandler jobTaskWebSocketHandler;

    @Resource
    private WaterLevelWebSocketHandler waterLevelWebSocketHandler;

    @Resource
    private DevicePoolWebSocketHandler devicePoolWebSocketHandler;

    @Resource
    private DeviceStatusNumWebSocketHandler deviceStatusNumWebSocketHandler;

    @Resource
    private DispatchEventWebSocketHandler dispatchEventWebSocketHandler;

    @EventListener
    public void onProjectLifecycleEvent(ProjectLifecycleEvent event) {
        log.info("项目生命周期事件, projectId={}, type={}", event.getProjectId(), event.getType());
        if (event.getType() == ProjectLifecycleEvent.Type.FINISHED) {
            // 项目结束：
            // - JobTask / DevicePool / DeviceStatusNum / DispatchEvent 这些 WS 每分钟推送一次（已有逻辑，依赖事件驱动）
            // - WaterLevel + Monitor 共用同一个 Handler，仅在 EXECUTING 状态分钟推送，
            //   项目结束后客户端发"refresh"或新建连接查询历史数据
            // 这里主动广播一次历史快照给已连接的客户端，让它们缓存结束时刻的数据
            log.info("项目已结束, 主动广播最后一次历史数据快照, projectId={}", event.getProjectId());
            try {
                jobTaskWebSocketHandler.broadcastByProjectId(event.getProjectId());
                waterLevelWebSocketHandler.broadcastByProjectId(event.getProjectId());
                devicePoolWebSocketHandler.broadcastByProjectId(event.getProjectId(), null);
                deviceStatusNumWebSocketHandler.broadcastByProjectId(event.getProjectId(), null);
                dispatchEventWebSocketHandler.broadcastByProjectId(event.getProjectId());
            } catch (Exception ex) {
                log.warn("项目结束广播最后一次历史快照异常, projectId={}", event.getProjectId(), ex);
            }
            return;
        }
        // 项目删除：关闭连接（waterLevelWebSocketHandler.closeByProjectId 现在同时关闭 monitor 和 waterLevel 会话）
        jobTaskWebSocketHandler.closeByProjectId(event.getProjectId());
        waterLevelWebSocketHandler.closeByProjectId(event.getProjectId());
        devicePoolWebSocketHandler.closeByProjectId(event.getProjectId());
        deviceStatusNumWebSocketHandler.closeByProjectId(event.getProjectId());
        dispatchEventWebSocketHandler.closeByProjectId(event.getProjectId());
    }
}

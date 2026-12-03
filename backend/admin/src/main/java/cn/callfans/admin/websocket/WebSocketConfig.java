package cn.callfans.admin.websocket;

import cn.callfans.admin.websocket.common.GlobalWsSessionRegistry;
import cn.callfans.admin.websocket.common.SessionRegistryWebSocketHandlerDecorator;
import jakarta.annotation.Resource;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

@Configuration
@EnableWebSocket
public class WebSocketConfig implements WebSocketConfigurer {

    @Resource
    private JobTaskWebSocketHandler jobTaskWebSocketHandler;

    /**
     * 水位 + 监控 共用一个 Handler（合并自原 DispatchMonitorWebSocketHandler）
     * 通过 URL 路径 /ws/dispatch/waterLevel/... vs /ws/dispatch/monitor/... 路由
     */
    @Resource
    private WaterLevelWebSocketHandler waterLevelWebSocketHandler;

    @Resource
    private DispatchEventWebSocketHandler dispatchEventWebSocketHandler;

    @Resource
    private DevicePoolWebSocketHandler devicePoolWebSocketHandler;

    @Resource
    private DeviceStatusNumWebSocketHandler deviceStatusNumWebSocketHandler;

    /**
     * 全局 Session 注册表：由装饰器在连接建立/关闭时维护，供广播口子（WsBroadcastController）使用。
     */
    @Resource
    private GlobalWsSessionRegistry wsSessionRegistry;

    /**
     * 场外遥控器 WS（无鉴权，建连即用）
     */
    @Resource
    private RemoteControlWebSocketHandler remoteControlWebSocketHandler;

    @Resource
    private ProxySpeedWebSocketHandler proxySpeedWebSocketHandler;

    /**
     * 统一通知 WS：按 userId 路由，承载 task/device/report 多业务域消息。
     * 鉴权走首帧 {type:"auth",token}，通过后由 Redis Pub/Sub 异步推送实时通知。
     */
    @Resource
    private NotifyWebSocketHandler notifyWebSocketHandler;

    /**
     * 设备通知未读角标 WS：/ws/notify-alert 或 /ws/notify-alert/{lang}
     * 注意不能挂到 /ws/notify/alert 下，会被 /ws/notify/{lang} 抢路由。
     */
    @Resource
    private NotifyAlertWebSocketHandler notifyAlertWebSocketHandler;

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        // 全部 Handler 用装饰器包装，接入全局 Session 注册表（广播口子用），不改变各 Handler 原有业务逻辑
        registry.addHandler(new SessionRegistryWebSocketHandlerDecorator(jobTaskWebSocketHandler, wsSessionRegistry),
                        "/ws/dispatch/jobTask/{projectId}", "/ws/dispatch/jobTask/{lang}/{projectId}")
                .setAllowedOrigins("*");
        // 水位接口 + 监控接口 共用同一个 Handler
        registry.addHandler(new SessionRegistryWebSocketHandlerDecorator(waterLevelWebSocketHandler, wsSessionRegistry),
                        "/ws/dispatch/waterLevel/{projectId}", "/ws/dispatch/monitor/{projectId}")
                .setAllowedOrigins("*");
        registry.addHandler(new SessionRegistryWebSocketHandlerDecorator(dispatchEventWebSocketHandler, wsSessionRegistry),
                        "/ws/dispatch/event/{projectId}", "/ws/dispatch/event/{lang}/{projectId}")
                .setAllowedOrigins("*");
        registry.addHandler(new SessionRegistryWebSocketHandlerDecorator(devicePoolWebSocketHandler, wsSessionRegistry),
                        "/ws/dispatch/devicePool/**")
                .setAllowedOrigins("*");
        registry.addHandler(new SessionRegistryWebSocketHandlerDecorator(deviceStatusNumWebSocketHandler, wsSessionRegistry),
                        "/ws/dispatch/deviceStatusNum")
                .setAllowedOrigins("*");
        // 场外遥控器 WS（支持带 lang 路径：/ws/remote-control/{lang}/{projectId}）
        registry.addHandler(remoteControlWebSocketHandler,
                "/ws/remote-control/{projectId}",
                "/ws/remote-control/{lang}/{projectId}")
                .setAllowedOrigins("*");
        // 统一通知 WS（带 lang：/ws/notify/{lang}，无 lang：/ws/notify）
        registry.addHandler(new SessionRegistryWebSocketHandlerDecorator(notifyWebSocketHandler, wsSessionRegistry),
                        "/ws/notify", "/ws/notify/{lang}")
                .setAllowedOrigins("*");
        registry.addHandler(proxySpeedWebSocketHandler, "/ws/workstation/proxy-speed")
                .setAllowedOrigins("*");
        // 设备通知未读角标 WS（带 lang：/ws/notify-alert/{lang}，无 lang：/ws/notify-alert）
        registry.addHandler(new SessionRegistryWebSocketHandlerDecorator(notifyAlertWebSocketHandler, wsSessionRegistry),
                        "/ws/notify-alert", "/ws/notify-alert/{lang}")
                .setAllowedOrigins("*");
    }
}

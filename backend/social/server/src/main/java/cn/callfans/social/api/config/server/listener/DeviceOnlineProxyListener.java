package cn.callfans.social.api.config.server.listener;

import cn.callfans.social.api.config.api.service.network.NetworkService;
import cn.callfans.social.api.config.server.event.DeviceOnlineEvent;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 设备上线事件监听器：补发/补停待办代理配置。
 * <p>
 * 设备开机/重启后异步检查 Redis pending 记录：
 * <ul>
 *   <li>pending enable（待补发）：设备离线时写入，开机后补发代理配置</li>
 *   <li>pending disable（待补停）：解绑/停用时设备离线，开机后补停代理</li>
 * </ul>
 * 不阻塞开机接口返回。
 * <p>
 * 注意：设备刚开机时 ADB 服务（adbd）和 HTTP 服务尚未就绪，需要延迟等待后再尝试补发/补停。
 * 采用"延迟 + 重试"策略：首次延迟 30 秒，最多重试 3 次，每次间隔 30 秒。
 *
 * @author callfans
 */
@Slf4j
@Component
public class DeviceOnlineProxyListener {

    @Resource
    private NetworkService networkService;

    /** 设备开机后等待 ADB/HTTP 服务就绪的初始延迟（秒） */
    private static final long INITIAL_DELAY_SECONDS = 30;

    /** 重试间隔（秒） */
    private static final long RETRY_INTERVAL_SECONDS = 30;

    /** 最大重试次数 */
    private static final int MAX_RETRY = 3;

    @Async("eventExecutionExecutor")
    @EventListener
    public void onDeviceOnline(DeviceOnlineEvent event) {
        List<String> deviceIds = event.getDeviceIds();
        if (deviceIds == null || deviceIds.isEmpty()) {
            return;
        }
        log.info("收到设备上线事件，延迟 {} 秒后检查代理待办: deviceIds={}", INITIAL_DELAY_SECONDS, deviceIds);

        try {
            TimeUnit.SECONDS.sleep(INITIAL_DELAY_SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("设备上线代理补发/补停延迟等待被中断");
            return;
        }

        for (String deviceId : deviceIds) {
            for (int attempt = 0; attempt <= MAX_RETRY; attempt++) {
                try {
                    // 先补发，再补停（两者独立，各自从 Redis pending 读取）
                    boolean provisionSuccess = networkService.tryProvisionPendingProxy(deviceId);
                    boolean disableSuccess = networkService.tryDisablePendingProxy(deviceId);
                    if (provisionSuccess && disableSuccess) {
                        // 无待办或全部成功，无需重试
                        break;
                    }
                    // 有待办但补发/补停失败（设备服务未就绪），等待后重试
                    if (attempt < MAX_RETRY) {
                        log.info("设备 {} 代理待办未全部完成，attempt={}/{}, 等待 {} 秒后重试 (补发={}, 补停={})",
                                deviceId, attempt + 1, MAX_RETRY, RETRY_INTERVAL_SECONDS,
                                provisionSuccess, disableSuccess);
                        TimeUnit.SECONDS.sleep(RETRY_INTERVAL_SECONDS);
                    }
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return;
                } catch (Exception e) {
                    log.warn("设备上线代理补发/补停异常，deviceId={}, attempt={}/{}: {}",
                            deviceId, attempt + 1, MAX_RETRY, e.getMessage());
                    if (attempt < MAX_RETRY) {
                        try {
                            TimeUnit.SECONDS.sleep(RETRY_INTERVAL_SECONDS);
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                            return;
                        }
                    }
                }
            }
        }
    }
}

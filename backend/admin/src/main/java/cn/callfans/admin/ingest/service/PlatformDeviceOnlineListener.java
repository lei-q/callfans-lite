package cn.callfans.admin.ingest.service;

import cn.callfans.ingest.server.event.DeviceRegisteredEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 采集端 App 注册成功 → 平台设备置为在线。
 *
 * <p>场景：盒子/容器实际已经在跑，但平台侧 {@code mobile_device.device_status} 仍是离线
 * （关机后开不起来、状态没回写等）。此时通知采集 App 起来并注册成功，就以注册作为
 * 「设备可用」的证据，把离线改成在线。</p>
 *
 * <p>只改 {@code device_status} 一个字段，不动 {@code device_code / ws_port / device_ip}：
 * 这些是真实容器信息，由开机/对账链路负责，这里没有可信值可写。</p>
 *
 * <p><b>不要在本类上加 {@code @DS} 并直接写库</b>：事件监听方法由 Spring 反射调用，
 * 不经过 AOP 代理，注解不会生效，最终会沿用发布方（ingest，{@code rx}）的数据源上下文。
 * 写库必须走 {@link PlatformDeviceStatusService} 的跨 Bean 调用。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PlatformDeviceOnlineListener {

    private final PlatformDeviceStatusService platformDeviceStatusService;

    // 必须用 AFTER_COMPLETION：AFTER_COMMIT 时 rx 事务的连接资源尚未解绑，
    // 即便下游 @DS(DB.CS) 也无法切库，仍会落到 callfans_rx 报 mobile_device 不存在
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMPLETION, fallbackExecution = true)
    public void onDeviceRegistered(DeviceRegisteredEvent event) {
        Long platformDeviceId = event.getPlatformDeviceId();
        if (platformDeviceId == null) {
            log.debug("[PlatformDeviceOnline] 未上报平台设备 ID，跳过 ingestDeviceId={} ip={}",
                    event.getDeviceId(), event.getSourceIp());
            return;
        }
        try {
            int updated = platformDeviceStatusService.markOnlineIfOffline(platformDeviceId);
            if (updated > 0) {
                log.info("[PlatformDeviceOnline] 注册成功，平台设备置为在线 platformDeviceId={} ingestDeviceId={} ip={}",
                        platformDeviceId, event.getDeviceId(), event.getSourceIp());
            }
        } catch (Exception e) {
            // 状态同步失败不能影响注册结果（注册事务已提交），只记录日志
            log.error("[PlatformDeviceOnline] 更新平台设备状态失败 platformDeviceId={} ingestDeviceId={}",
                    platformDeviceId, event.getDeviceId(), e);
        }
    }
}

package cn.callfans.admin.ingest.service;

import cn.callfans.ingest.server.service.spi.PlatformDeviceIdResolver;
import cn.callfans.mobile.api.enums.DeviceStateEnum;
import cn.callfans.mobile.server.impl.device.mapper.MobileDeviceMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 注册时按来源 IP 绑定平台设备 ID（ingest 侧 {@link PlatformDeviceIdResolver} 的实现）。
 *
 * <p>App 未上报平台 ID 时，注册响应拿不到可识别的来源，前端与 WebSocket 只能看到
 * 32 位 hex 的采集端 ID。这里在注册事务提交后（Controller 调用点）按 IP 反查唯一的
 * {@code mobile_device}，回填 {@code rx_device.platform_device_id}，并把平台设备置为在线，
 * 让当次注册响应就能带上平台 ID。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class NotifyAlertPlatformDeviceIdResolver implements PlatformDeviceIdResolver {

    private final NotifyAlertDeviceBinder notifyAlertDeviceBinder;
    private final MobileDeviceMapper mobileDeviceMapper;

    @Override
    public Long bindByIp(String ingestDeviceId, String sourceIp) {
        try {
            // 已绑定直接返回：心跳等高频调用不再反查业务库，也不重复写平台设备状态
            Long existing = notifyAlertDeviceBinder.currentPlatformDeviceId(ingestDeviceId);
            if (existing != null) {
                return existing;
            }
            Long platformDeviceId = notifyAlertDeviceBinder.resolveByIp(ingestDeviceId, sourceIp);
            if (platformDeviceId == null) {
                return null;
            }
            mobileDeviceMapper.updateMobileState(platformDeviceId, DeviceStateEnum.ONLINE);
            log.info("[NotifyAlertBind] 按 IP 绑定成功 ingestDeviceId={} ip={} platformDeviceId={}",
                    ingestDeviceId, sourceIp, platformDeviceId);
            return platformDeviceId;
        } catch (Exception e) {
            // 绑定失败不能影响注册结果，交由事件链路后续按 IP 兜底
            log.warn("[NotifyAlertBind] 注册按 IP 绑定失败 ingestDeviceId={} ip={}",
                    ingestDeviceId, sourceIp, e);
            return null;
        }
    }
}

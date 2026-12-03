package cn.callfans.ingest.server.service.spi;

/**
 * 平台设备 ID 绑定扩展点。
 *
 * <p>采集端自生成的 32 位 hex {@code deviceId} 与平台业务库的 {@code mobile_device.id}
 * 分属两套 ID，只有平台 ID 才能被前端与 WebSocket 识别。App 未在注册请求里上报平台 ID 时，
 * 由本扩展点按来源 IP 兜底绑定 {@code rx_device.platform_device_id} 并返回绑定结果。</p>
 *
 * <p>业务库（CS 数据源）相关的实现放在 admin 模块；ingest 侧只依赖本接口，
 * 未装配实现时注册流程不受影响，仅响应中的 {@code platformDeviceId} 为 null。</p>
 */
public interface PlatformDeviceIdResolver {

    /**
     * 按来源 IP 绑定采集端设备与平台设备。
     *
     * @param ingestDeviceId 采集端设备 ID（rx_device.device_id）
     * @param sourceIp       本次注册请求的来源 IP
     * @return 绑定或已绑定的平台设备 ID；无法唯一识别返回 null
     */
    Long bindByIp(String ingestDeviceId, String sourceIp);
}

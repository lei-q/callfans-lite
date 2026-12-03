package cn.callfans.admin.ingest.service;

import cn.callfans.ingest.server.dao.mapper.RxDeviceMapper;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.server.impl.device.mapper.MobileDeviceMapper;
import com.baomidou.dynamic.datasource.annotation.DS;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.Collection;
import java.util.List;

/**
 * 平台设备 ID 与采集端设备的自动绑定（按 IP 兜底）。
 *
 * <p>采集端 App 只上报自生成的 32 位 hex {@code deviceId} + 来源 IP，平台 bigint 设备 ID
 * （{@code mobile_device.id}）本应由 App 在注册/心跳里带上；旧版本 App 不传时
 * {@code rx_device.platform_device_id} 会一直是 NULL，而 {@code /ws/notify-alert}
 * 的订阅与快照只认平台 ID，表现为「前端 sub 之后收不到任何弹窗」。</p>
 *
 * <p>这里用 IP 做兜底绑定：平台设备记录里的 {@code device_ip} 与采集端的
 * {@code rx_device.last_ingest_ip / lan_ip} 相等且唯一时，回填 {@code platform_device_id}。
 * 命中多台一律放弃（宁可绑定不上，也不能把设备绑错）。</p>
 */
@Slf4j
@Service
@DS("rx")
@RequiredArgsConstructor
public class NotifyAlertDeviceBinder {

    private final RxDeviceMapper rxDeviceMapper;
    private final MobileDeviceMapper mobileDeviceMapper;

    /**
     * 查询采集端设备当前已绑定的平台设备 ID（未绑定返回 null）
     */
    public Long currentPlatformDeviceId(String ingestDeviceId) {
        return StringUtils.hasText(ingestDeviceId) ? rxDeviceMapper.selectPlatformDeviceId(ingestDeviceId) : null;
    }

    /**
     * 按平台设备 ID 批量补绑（前端 sub 携带的设备 ID）。
     *
     * @return 本次实际绑定的采集端设备数
     */
    public int bindByPlatformDeviceIds(Collection<String> platformDeviceIds) {
        if (platformDeviceIds == null || platformDeviceIds.isEmpty()) {
            return 0;
        }
        int bound = 0;
        for (String raw : platformDeviceIds) {
            Long platformDeviceId = parse(raw);
            if (platformDeviceId != null && bindOne(platformDeviceId) > 0) {
                bound++;
            }
        }
        return bound;
    }

    /**
     * 按平台设备 ID 的 IP 补绑该 IP 上未绑定的采集端设备。
     *
     * @return 绑定成功的采集端设备数（0 = 无 IP / 无匹配 / 匹配不唯一 / 已被绑定）
     */
    public int bindOne(Long platformDeviceId) {
        MobileDevice device = mobileDeviceMapper.selectById(platformDeviceId);
        if (device == null) {
            log.warn("[NotifyAlertBind] 平台设备不存在 platformDeviceId={}", platformDeviceId);
            return 0;
        }
        String ip = device.getDeviceIp();
        if (!StringUtils.hasText(ip)) {
            log.debug("[NotifyAlertBind] 平台设备无 IP，跳过 platformDeviceId={}", platformDeviceId);
            return 0;
        }
        List<String> candidates = rxDeviceMapper.selectUnboundDeviceIdsByIp(ip.trim());
        if (candidates.isEmpty()) {
            return 0;
        }
        if (candidates.size() > 1) {
            log.warn("[NotifyAlertBind] IP={} 命中 {} 台未绑定采集端设备，放弃绑定 platformDeviceId={} candidates={}",
                    ip, candidates.size(), platformDeviceId, candidates);
            return 0;
        }
        String ingestDeviceId = candidates.get(0);
        int updated = rxDeviceMapper.bindPlatformDeviceId(ingestDeviceId, platformDeviceId);
        if (updated > 0) {
            log.info("[NotifyAlertBind] 按 IP 补绑成功 ip={} ingestDeviceId={} platformDeviceId={}",
                    ip, ingestDeviceId, platformDeviceId);
        }
        return updated;
    }

    /**
     * 未绑定事件的兜底识别：用事件来源 IP 反查唯一的平台设备并回填绑定。
     *
     * @param ingestDeviceId 采集端 32 位 hex
     * @param ip             事件来源 IP
     * @return 识别出的平台设备 ID；无法唯一识别返回 null
     */
    public Long resolveByIp(String ingestDeviceId, String ip) {
        if (!StringUtils.hasText(ingestDeviceId) || !StringUtils.hasText(ip)) {
            return null;
        }
        // 已绑定直接返回，避免心跳等高频调用每次都反查业务库（绑定关系不随 IP 变化改绑）
        Long boundBefore = rxDeviceMapper.selectPlatformDeviceId(ingestDeviceId);
        if (boundBefore != null) {
            return boundBefore;
        }
        List<MobileDevice> devices = mobileDeviceMapper.selectListByDeviceIp(ip.trim());
        if (devices.size() != 1) {
            if (devices.size() > 1) {
                log.warn("[NotifyAlertBind] IP={} 命中 {} 台平台设备，放弃兜底识别 ingestDeviceId={}",
                        ip, devices.size(), ingestDeviceId);
            }
            return null;
        }
        Long platformDeviceId = devices.get(0).getId();
        int updated = rxDeviceMapper.bindPlatformDeviceId(ingestDeviceId, platformDeviceId);
        if (updated <= 0) {
            // 已被别处绑定（并发注册 / 注册监听先补绑）：只有指向同一平台设备才算识别成功
            Long bound = rxDeviceMapper.selectPlatformDeviceId(ingestDeviceId);
            return platformDeviceId.equals(bound) ? platformDeviceId : null;
        }
        log.info("[NotifyAlertBind] 事件按 IP 兜底绑定 ip={} ingestDeviceId={} platformDeviceId={}",
                ip, ingestDeviceId, platformDeviceId);
        return platformDeviceId;
    }

    private static Long parse(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        try {
            return Long.valueOf(raw.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}

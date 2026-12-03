package cn.callfans.mobile.server.impl.forest;

import cn.callfans.mobile.server.impl.forest.client.AIBoxOpType;
import cn.callfans.mobile.server.impl.forest.client.AiBoxL02Client;
import cn.callfans.mobile.server.impl.forest.client.req.AIBOXOperation;
import cn.callfans.mobile.server.impl.forest.client.vo.DeviceVo;
import cn.hutool.core.util.StrUtil;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * AIBOX 盒子实况（info）读取入口。
 *
 * <p>盒子 info 是一次返回「整机全部容器」的全量接口，单次开销大，而一次页面/批量操作
 * 往往需要同一台盒子的实况多次（例如 50 台设备投屏刷新 = 50 次相同 info）。
 * 本类用 2s 本地缓存 + Caffeine 同 key 单飞把这类重复读取收敛为 1 次。</p>
 *
 * <p>使用约束：只用于「读现状」场景（投屏 IP 校正、状态对账）。
 * 选槽、开机认领等决策链路必须直接用实况（{@link AiBoxL02Client#devices_AiBox}），
 * 或在写操作成功后调用 {@link #invalidate(String)}，避免读到写前快照。</p>
 */
@Slf4j
@Component
public class BoxSnapshotProvider {

    /** 快照有效期：覆盖同一批操作的连续读取，同时保证状态变化能被较快感知 */
    private static final long SNAPSHOT_TTL_MILLIS = 2000L;

    /** 单机最多缓存的节点数，防止节点异常增多时无界增长 */
    private static final long SNAPSHOT_MAX_NODES = 256L;

    @Resource
    private AiBoxL02Client aiBoxL02Client;

    private final Cache<String, List<DeviceVo>> snapshotCache = Caffeine.newBuilder()
            .expireAfterWrite(SNAPSHOT_TTL_MILLIS, TimeUnit.MILLISECONDS)
            .maximumSize(SNAPSHOT_MAX_NODES)
            .build();

    /**
     * 读取盒子实况，同一 nodeIp 在 TTL 内复用，并发调用单飞。
     * 盒子调用异常会直接抛出（失败结果不缓存，下一次调用会重新拉取）。
     */
    public List<DeviceVo> get(String nodeIp) {
        if (StrUtil.isBlank(nodeIp)) {
            return Collections.emptyList();
        }
        List<DeviceVo> devices = snapshotCache.get(nodeIp, this::load);
        return devices == null ? Collections.emptyList() : devices;
    }

    /**
     * 读取盒子实况，异常时返回 null（调用方按「未知」处理）。
     */
    public List<DeviceVo> getOrNull(String nodeIp) {
        try {
            return get(nodeIp);
        } catch (Exception e) {
            log.warn("[BoxSnapshot] 读取盒子实况失败, nodeIp={}: {}", nodeIp, e.getMessage());
            return null;
        }
    }

    /**
     * 跳过缓存强制拉取一次（用于重试、写后校验）。
     */
    public List<DeviceVo> reload(String nodeIp) {
        invalidate(nodeIp);
        return get(nodeIp);
    }

    /**
     * 盒子容器发生启停/重启后失效快照，避免后续读取到写前状态。
     */
    public void invalidate(String nodeIp) {
        if (StrUtil.isNotBlank(nodeIp)) {
            snapshotCache.invalidate(nodeIp);
        }
    }

    private List<DeviceVo> load(String nodeIp) {
        List<DeviceVo> devices = aiBoxL02Client.devices_AiBox(nodeIp, AIBOXOperation.builder()
                .opType(AIBoxOpType.INFO).status("all").build());
        return devices == null ? Collections.emptyList() : devices;
    }
}

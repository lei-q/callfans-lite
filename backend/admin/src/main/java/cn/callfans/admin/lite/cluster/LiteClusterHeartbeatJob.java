package cn.callfans.admin.lite.cluster;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 节点心跳与故障告知（20–50 节点规模）：
 * 每 10 秒（可配）并发向所有直连 peer 发 /team/cluster/heartbeat（超时 3 秒、并发池 8、单轮总超时 15 秒）；
 * 连续 3 次失败判离线并记录/向直连 peer 推送 NODE_OFFLINE，设备派生离线；1 次成功恢复 ONLINE；
 * 心跳携带 deviceVersion/deviceHash，摘要变化时拉取对端共享设备快照对齐。
 */
@Service
public class LiteClusterHeartbeatJob {
    private static final Logger log = LoggerFactory.getLogger(LiteClusterHeartbeatJob.class);
    private static final ObjectMapper JSON = LiteClusterCodec.json();

    private final LiteClusterPeerService peers;
    private final LiteClusterDeviceService devices;
    private final LiteClusterEventService events;
    private final LiteClusterRouteService routes;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private LiteClusterNotify notify;
    private final int failThreshold;
    private final int timeoutSec;
    private final long roundTimeoutMs;
    private final Map<String, Integer> fails = new ConcurrentHashMap<>();
    private final Map<String, Long> lastSnapshotAt = new ConcurrentHashMap<>();
    private final ExecutorService pool = Executors.newFixedThreadPool(8, new ThreadFactory() {
        private final AtomicInteger seq = new AtomicInteger();
        @Override public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "lite-cluster-heartbeat-" + seq.incrementAndGet());
            t.setDaemon(true);
            return t;
        }
    });

    public LiteClusterHeartbeatJob(LiteClusterPeerService peers, LiteClusterDeviceService devices,
                                   LiteClusterEventService events, LiteClusterRouteService routes,
                                   @Value("${callfans.lite.cluster.heartbeat-fail-threshold:4}") int failThreshold,
                                   @Value("${callfans.lite.cluster.heartbeat-timeout-ms:6000}") int timeoutMs) {
        this.peers = peers;
        this.devices = devices;
        this.events = events;
        this.routes = routes;
        this.failThreshold = Math.max(1, failThreshold);
        this.timeoutSec = Math.max(1, (int) Math.ceil(Math.max(200, timeoutMs) / 1000.0));
        this.roundTimeoutMs = 15_000L;
    }

    @PreDestroy
    void shutdown() { pool.shutdownNow(); }

    @Scheduled(fixedDelayString = "${callfans.lite.cluster.heartbeat-ms:10000}",
            initialDelayString = "${callfans.lite.cluster.heartbeat-initial-ms:8000}")
    public void tick() {
        List<LiteClusterPeerService.Peer> list = peers.activePeers();
        if (list.isEmpty()) return;
        String selfId = peers.identity().nodeId();
        List<Callable<Void>> tasks = new ArrayList<>();
        for (LiteClusterPeerService.Peer p : list) {
            if (p.nodeId().equals(selfId)) continue;
            tasks.add(() -> { probe(p); return null; });
        }
        if (tasks.isEmpty()) return;
        try {
            List<Future<Void>> futures = pool.invokeAll(tasks, roundTimeoutMs, TimeUnit.MILLISECONDS);
            for (Future<Void> f : futures) {
                if (f.isCancelled()) log.debug("心跳单轮总超时（{}ms），部分节点本轮未完成", roundTimeoutMs);
                else {
                    try { f.get(); } catch (Exception ignored) { }
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** 加入节点/恢复连接后立即探测并拉取一次设备快照，避免等下一次心跳（最多 10 秒）才看到共享设备。 */
    public void syncNow(String nodeId) {
        if (nodeId == null || nodeId.isBlank()) return;
        LiteClusterPeerService.Peer p = peers.byNodeId(nodeId);
        if (p == null || !"active".equals(p.status())) return;
        // 手动同步/授权变更后强制拉一次快照，不受 60 秒周期限制
        lastSnapshotAt.remove(nodeId);
        Thread t = new Thread(() -> probe(p), "lite-cluster-sync-" + nodeId.substring(0, Math.min(8, nodeId.length())));
        t.setDaemon(true);
        t.start();
    }

    private void probe(LiteClusterPeerService.Peer p) {
        long start = System.currentTimeMillis();
        LiteClusterPeerService.HttpResult r;
        try {
            r = peers.call(p, "GET", "/team/cluster/heartbeat", null, timeoutSec);
        } catch (Exception e) {
            r = new LiteClusterPeerService.HttpResult(0, e.getClass().getSimpleName());
        }
        if (!r.ok()) {
            // 对端可能有多块网卡/地址变化：先尝试保存下来的其他候选地址，切换成功后按新地址重试
            LiteClusterPeerService.Peer alt = null;
            try { alt = peers.switchToReachable(p); } catch (Exception e) { log.debug("切换候选地址失败：{}", e.toString()); }
            if (alt != null) {
                p = alt;
                try {
                    r = peers.call(p, "GET", "/team/cluster/heartbeat", null, timeoutSec);
                } catch (Exception e) {
                    r = new LiteClusterPeerService.HttpResult(0, e.getClass().getSimpleName());
                }
            }
        }
        int latency = (int) Math.max(0, System.currentTimeMillis() - start);
        if (r.ok()) {
            JsonNode j;
            try { j = JSON.readTree(r.body()); } catch (Exception e) { j = null; }
            if (j == null || !j.isObject()) { failed(p); return; }
            Long version = j.hasNonNull("deviceVersion") ? j.get("deviceVersion").asLong() : null;
            String hash = j.hasNonNull("deviceHash") ? j.get("deviceHash").asText("") : "";
            fails.remove(p.nodeId());
            boolean wasOnline = p.online();
            peers.markOnline(p.nodeId(), true, latency, version, hash);
            if (j.hasNonNull("appVersion")) {
                peers.markRemoteMeta(p.nodeId(), j.get("appVersion").asText(""));
            }
            if (!wasOnline) {
                log.info("集群节点恢复在线：{}（{}ms）", p.name(), latency);
                try { events.recordLocalNodeState(p, true, "heartbeat_ok"); } catch (Exception ignored) { }
                if (notify != null) notify.notify(cn.callfans.mobile.api.enums.NotifyScene.CLUSTER_NODE_ONLINE,
                        "集群节点恢复在线：" + p.name(),
                        "节点「" + p.name() + "」已恢复连接，共享设备可继续使用",
                        java.util.Map.of("nodeId", p.nodeId(), "name", p.name()));
            }
            boolean changed = version != null && (p.remoteDeviceVersion() == null || !version.equals(p.remoteDeviceVersion()))
                    || !hash.equals(p.remoteDeviceHash() == null ? "" : p.remoteDeviceHash());
            // 节点从离线恢复或定期对齐一次快照，确保共享设备影子行（矩阵/设备管理展示）状态和基础信息最新
            Long lastSnap = lastSnapshotAt.get(p.nodeId());
            long now = System.currentTimeMillis();
            boolean periodic = lastSnap == null || now - lastSnap > 60_000L;
            if (changed || !wasOnline || periodic) {
                // 只有成功拉取并应用快照才记录时间；失败/503 时下一轮心跳立刻重试，避免 60 秒内一直不同步
                if (syncSnapshot(p)) lastSnapshotAt.put(p.nodeId(), now);
            }
        } else {
            failed(p);
        }
    }

    private void failed(LiteClusterPeerService.Peer p) {
        int n = fails.merge(p.nodeId(), 1, Integer::sum);
        if (n >= failThreshold && p.online()) {
            log.warn("集群节点离线：{}（连续 {} 次心跳失败）", p.name(), n);
            peers.markOnline(p.nodeId(), false, null, null, null);
            try { routes.markOwnerOffline(p.nodeId()); } catch (Exception ignored) { }
            try { events.recordLocalNodeState(p, false, "heartbeat_timeout"); } catch (Exception ignored) { }
            if (notify != null) notify.notify(cn.callfans.mobile.api.enums.NotifyScene.CLUSTER_NODE_OFFLINE,
                    "集群节点离线：" + p.name(),
                    "节点「" + p.name() + "」连续 " + n + " 次心跳失败，其共享设备暂时不可用",
                    java.util.Map.of("nodeId", p.nodeId(), "name", p.name()));
        }
    }

    private boolean syncSnapshot(LiteClusterPeerService.Peer p) {
        try {
            LiteClusterPeerService.HttpResult r = peers.call(p, "GET", "/team/cluster/devices", null, timeoutSec);
            if (!r.ok()) return false;
            JsonNode j = JSON.readTree(r.body());
            JsonNode arr = j.path("devices");
            if (!arr.isArray()) return false;
            events.reconcileSnapshot(p, arr);
            peers.markSynced(p.nodeId());
            return true;
        } catch (Exception e) {
            log.debug("拉取节点 {} 设备快照失败：{}", p.name(), e.toString());
            return false;
        }
    }

    /** 测试辅助：清空失败计数。 */
    void resetFails() { fails.clear(); }
}

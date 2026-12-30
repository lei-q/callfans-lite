package cn.callfans.admin.lite.cluster;

import cn.callfans.admin.lite.cluster.LiteClusterServer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 局域网节点发现：UDP 广播（默认 13203 端口，每 3 秒一次）。
 * 广播只用于展示「发现的节点」，加入仍需要对方的一次性邀请码（信任由邀请串里的证书指纹建立）。
 */
@Service
public class LiteClusterDiscovery {
    private static final Logger log = LoggerFactory.getLogger(LiteClusterDiscovery.class);
    private static final ObjectMapper JSON = LiteClusterCodec.json();

    public record Discovered(String nodeId, String name, String host, int port, String fingerprint, int deviceCount, long seenAt) { }

    private final LiteClusterPeerService peers;
    private final LiteClusterIdentity identity;
    private final LiteClusterServer server;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private LiteClusterDeviceService devices;
    private final int port;
    private final long intervalMs;
    private final boolean enabled;
    private final int teamPort;
    private final Map<String, Discovered> seen = new ConcurrentHashMap<>();
    private volatile DatagramSocket socket;
    private ScheduledExecutorService timer;
    private Thread listener;

    public LiteClusterDiscovery(LiteClusterPeerService peers, LiteClusterIdentity identity, LiteClusterServer server,
                                @Value("${callfans.lite.cluster.discovery-port:13203}") int port,
                                @Value("${callfans.lite.cluster.discovery-ms:3000}") long intervalMs,
                                @Value("${callfans.lite.cluster.discovery-enabled:true}") boolean enabled,
                                @Value("${callfans.lite.cluster.port:${callfans.lite.team.port:13202}}") int teamPort) {
        this.peers = peers;
        this.identity = identity;
        this.server = server;
        this.port = port;
        this.intervalMs = Math.max(500, intervalMs);
        this.enabled = enabled;
        this.teamPort = teamPort;
    }

    @PostConstruct
    public void start() {
        if (!enabled) return;
        try {
            socket = new DatagramSocket(null);
            socket.setReuseAddress(true);
            socket.setBroadcast(true);
            socket.bind(new InetSocketAddress(port));
            socket.setSoTimeout(1000);
            listener = new Thread(this::listen, "lite-cluster-discovery-listen");
            listener.setDaemon(true);
            listener.start();
            timer = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "lite-cluster-discovery-broadcast"); t.setDaemon(true); return t;
            });
            long initial = 1500 + new Random().nextInt(500);
            timer.scheduleWithFixedDelay(this::broadcast, initial, intervalMs, TimeUnit.MILLISECONDS);
            log.info("集群局域网发现已启动：UDP {}", port);
        } catch (Exception e) {
            log.warn("集群局域网发现启动失败（端口 {}）：{}；仍可手工粘贴邀请串加入", port, e.getMessage());
            closeQuietly();
        }
    }

    @PreDestroy
    public void stop() {
        if (timer != null) timer.shutdownNow();
        closeQuietly();
    }

    private void closeQuietly() {
        try { if (socket != null) socket.close(); } catch (Exception ignored) { }
        socket = null;
    }

    public List<Map<String, Object>> snapshot() {
        long now = System.currentTimeMillis();
        List<Map<String, Object>> out = new ArrayList<>();
        String self = identity.nodeId();
        for (Discovered d : seen.values()) {
            if (now - d.seenAt() > 10_000L || d.nodeId().equals(self)) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("nodeId", d.nodeId());
            m.put("name", d.name());
            m.put("host", d.host());
            m.put("port", d.port());
            m.put("fingerprint", d.fingerprint());
            m.put("deviceCount", d.deviceCount());
            m.put("seenAt", d.seenAt());
            out.add(m);
        }
        out.sort(Comparator.comparing(m -> String.valueOf(m.get("name"))));
        return out;
    }

    private void broadcast() {
        try {
            if (socket == null || !server.isEnabled() || server.fingerprint() == null) return;
            identity.ensure();
            var n = JSON.createObjectNode();
            n.put("v", 1);
            n.put("t", "lite-node");
            n.put("nodeId", identity.nodeId());
            n.put("name", identity.name());
            n.put("port", teamPort);
            n.put("fingerprint", server.fingerprint());
            n.put("deviceCount", devices == null ? 0 : devices.deviceCount());
            n.put("cluster", true);
            byte[] data = JSON.writeValueAsBytes(n);
            Set<String> addrs = new LinkedHashSet<>();
            addrs.add("255.255.255.255");
            try {
                for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                    if (!ni.isUp() || ni.isLoopback()) continue;
                    for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                        if (ia.getBroadcast() != null) addrs.add(ia.getBroadcast().getHostAddress());
                    }
                }
            } catch (Exception ignored) { }
            for (String a : addrs) {
                try {
                    socket.send(new DatagramPacket(data, data.length, InetAddress.getByName(a), port));
                } catch (Exception ignored) { }
            }
        } catch (Exception e) {
            log.debug("集群发现广播失败：{}", e.toString());
        }
    }

    private void listen() {
        byte[] buf = new byte[4096];
        while (socket != null && !socket.isClosed()) {
            try {
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                socket.receive(p);
                JsonNode n = JSON.readTree(new String(p.getData(), p.getOffset(), p.getLength(), StandardCharsets.UTF_8));
                if (!"lite-node".equals(n.path("t").asText(""))) continue;
                String id = n.path("nodeId").asText("").trim();
                String fp = n.path("fingerprint").asText("").trim().toLowerCase();
                int port = n.path("port").asInt(teamPort);
                if (id.isEmpty() || id.length() > 64 || !fp.matches("[0-9a-f]{64}")) continue;
                if (id.equals(identity.nodeId())) continue;
                seen.put(id, new Discovered(id, n.path("name").asText("Lite 节点"), p.getAddress().getHostAddress(), port, fp,
                        n.path("deviceCount").asInt(0), System.currentTimeMillis()));
                try {
                    String host = p.getAddress().getHostAddress();
                    if (host != null && host.contains(":") && !host.startsWith("[")) host = "[" + host + "]";
                    peers.addCandidateUrl(id, "https://" + host + ":" + port);
                } catch (Exception ignored) { }
            } catch (SocketTimeoutException ignored) {
            } catch (Exception e) {
                if (socket == null || socket.isClosed()) return;
                log.debug("集群发现收包异常：{}", e.toString());
            }
        }
    }
}

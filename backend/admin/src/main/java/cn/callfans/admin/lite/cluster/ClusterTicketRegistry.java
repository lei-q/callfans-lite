package cn.callfans.admin.lite.cluster;

import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 远端投屏票据映射：浏览器拿到的 ticket 是在归属节点（或主节点）签发的，本机 WS 握手时凭它找到远程目标并桥接。
 * 票据一次性、30 秒过期（与 LiteStreamService 票据一致）。
 */
@Component
public class ClusterTicketRegistry {
    public record RemoteTicket(long localDeviceId, String kind, String nodeId, String baseUrl, String fingerprint,
                               String token, String deviceKey, String ownerTicket, int size, int fps, long expiresAt) {
        public static RemoteTicket cluster(long localDeviceId, String nodeId, String baseUrl, String fingerprint,
                                           String token, String deviceKey, String ownerTicket, int size, int fps) {
            return new RemoteTicket(localDeviceId, "cluster", nodeId, baseUrl, fingerprint, token, deviceKey, ownerTicket, size, fps,
                    System.currentTimeMillis() + 30_000L);
        }

        public static RemoteTicket team(long localDeviceId, String hostUrl, String fingerprint, String memberToken,
                                        long hostDeviceId, String ownerTicket, int size, int fps) {
            return new RemoteTicket(localDeviceId, "team", hostUrl, hostUrl, fingerprint, memberToken, String.valueOf(hostDeviceId), ownerTicket, size, fps,
                    System.currentTimeMillis() + 30_000L);
        }
    }

    private final Map<String, RemoteTicket> tickets = new ConcurrentHashMap<>();

    public void putCluster(String ticket, long localDeviceId, LiteClusterPeerService.Peer peer, String deviceKey, int size, int fps) {
        cleanup();
        tickets.put(ticket, RemoteTicket.cluster(localDeviceId, peer.nodeId(), peer.baseUrl(), peer.fingerprint(),
                peer.tokenOut(), deviceKey, ticket, size, fps));
    }

    public void putTeam(String ticket, long localDeviceId, String hostUrl, String fingerprint, String memberToken,
                        long hostDeviceId, int size, int fps) {
        cleanup();
        tickets.put(ticket, RemoteTicket.team(localDeviceId, hostUrl, fingerprint, memberToken, hostDeviceId, ticket, size, fps));
    }

    /** 一次性消费；设备 id 不匹配/过期返回 null。 */
    public RemoteTicket take(String ticket, long localDeviceId) {
        if (ticket == null) return null;
        RemoteTicket rt = tickets.get(ticket);
        if (rt == null || rt.expiresAt() < System.currentTimeMillis() || rt.localDeviceId() != localDeviceId) return null;
        return tickets.remove(ticket, rt) ? rt : null;
    }

    private void cleanup() {
        long now = System.currentTimeMillis();
        tickets.values().removeIf(t -> t.expiresAt() < now);
    }
}

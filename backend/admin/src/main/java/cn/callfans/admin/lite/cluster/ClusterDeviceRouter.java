package cn.callfans.admin.lite.cluster;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * 判断一个设备 id（本机 mobile_device.id 或远端设备虚拟引用 lite_cluster_device_ref.id）是否在本机还是归属于远端节点。
 */
@Service
public class ClusterDeviceRouter {
    public record RemoteTarget(long localDeviceId, String deviceKey, String connectionType,
                               LiteClusterPeerService.Peer peer, LiteClusterRouteService.Resolution resolution,
                               boolean busy) {
        public boolean resolvable() { return peer != null; }
    }

    private final JdbcTemplate jdbc;
    private final LiteClusterDeviceService devices;
    private final LiteClusterRouteService routes;

    public ClusterDeviceRouter(JdbcTemplate jdbc, LiteClusterDeviceService devices, LiteClusterRouteService routes) {
        this.jdbc = jdbc;
        this.devices = devices;
        this.routes = routes;
    }

    /** 返回非 null 表示设备归属远端节点（或无法定位归属）；null 表示由本机现有逻辑处理。 */
    public RemoteTarget resolve(long deviceId) {
        try {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT device_code, asset_source, is_real_phone FROM mobile_device WHERE id = ? AND deleted = 0", deviceId);
            if (!rows.isEmpty()) {
                Map<String, Object> r = rows.get(0);
                String src = String.valueOf(r.get("asset_source"));
                if ("CLUSTER_SHARED".equalsIgnoreCase(src)) {
                    // 共享设备影子行（id = 引用 id）：路由仍按 lite_cluster_device_ref 代理到归属节点
                    LiteClusterDeviceService.RefDevice ref = devices.refById(deviceId);
                    if (ref == null || devices.ownsLocal(ref.deviceKey())) return null;
                    return remote(deviceId, ref.deviceKey(), ref.connectionType() == null ? "usb" : ref.connectionType());
                }
                if (!"1".equals(String.valueOf(r.get("is_real_phone"))) || (!"LOCAL_USB".equals(src) && !"LOCAL_LAN".equals(src))) {
                    return null;    // 云机 / 盒子 / ARM 服务器设备不走集群真机路由
                }
                // 本机 mobile_device 记录（含历史上从团队主机拉取、现已作为本机普通数据的设备）都由本机逻辑处理；
                // 远端节点设备走下面的虚拟引用 lite_cluster_device_ref。
                return null;
            }
            LiteClusterDeviceService.RefDevice ref = devices.refById(deviceId);
            if (ref == null) return null;
            if (devices.ownsLocal(ref.deviceKey())) return null;
            return remote(deviceId, ref.deviceKey(), ref.connectionType() == null ? "usb" : ref.connectionType());
        } catch (Exception e) {
            return null;
        }
    }

    private RemoteTarget remote(long deviceId, String key, String type) {
        LiteClusterRouteService.Resolution res = routes.resolveOwner(key);
        LiteClusterPeerService.Peer peer = res == null || res.local() ? null : res.peer();
        if (peer == null) return new RemoteTarget(deviceId, key, type, null, res, false);
        LiteClusterDeviceService.RemoteStatus st;
        try { st = routes.remoteStatus(peer, key, true); } catch (Exception e) { st = null; }
        if (st != null && !st.exists()) {
            // 归属节点已明确说不存在/未共享：不代理
            return new RemoteTarget(deviceId, key, type, null, res, false);
        }
        return new RemoteTarget(deviceId, key, type, peer, res, st != null && st.busy());
    }

    /** WiFi 直连只接管投屏/控制类接口；文件/安装等工具操作仍回归属节点。 */
    public static boolean allowsWifiDirect(String suffix) {
        if (suffix == null) return false;
        return "/screen".equals(suffix) || "/input".equals(suffix) || "/clipboard".equals(suffix) || "/stream-ticket".equals(suffix);
    }
}

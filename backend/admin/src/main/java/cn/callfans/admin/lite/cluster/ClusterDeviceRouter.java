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
                               boolean busy, boolean missing) {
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
                    // 共享设备影子行（id = 引用 id）：路由仍按 lite_cluster_device_ref 代理到归属节点。
                    // 注意不能用 ownsLocal 判断：WiFi 直连成功后本机 adb 也会持有该设备序列号，
                    // 若此时判成本机就会绕过归属节点的只读/权限校验。
                    LiteClusterDeviceService.RefDevice ref = devices.refById(deviceId);
                    if (ref == null || devices.isSelfNode(ref.nodeId())) return null;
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
            if (devices.isSelfNode(ref.nodeId())) return null;
            return remote(deviceId, ref.deviceKey(), ref.connectionType() == null ? "usb" : ref.connectionType());
        } catch (Exception e) {
            return null;
        }
    }

    private RemoteTarget remote(long deviceId, String key, String type) {
        LiteClusterRouteService.Resolution res = routes.resolveOwner(key);
        LiteClusterPeerService.Peer peer = res == null || res.local() ? null : res.peer();
        if (peer == null) return new RemoteTarget(deviceId, key, type, null, res, false, false);
        // 只有 WiFi 直连需要 busy 状态（决定能否本机直连）。USB/ARM 设备直接代理，
        // 不再每次打开画面都同步探测 /exists：探测超时、对端忙或 exists 判断异常都会让共享设备“不可用”。
        LiteClusterDeviceService.RemoteStatus st = null;
        if ("wifi".equalsIgnoreCase(type)) {
            try { st = routes.remoteStatus(peer, key, true); } catch (Exception e) { st = null; }
        }
        boolean missing = st != null && !st.exists();
        return new RemoteTarget(deviceId, key, type, peer, res, st != null && st.busy(), missing);
    }

    /**
     * WiFi 直连只接管「只看画面」类接口（投屏/截图/取流票据）。
     * 控制/剪贴板/文件/安装等写操作一律回归属节点，由归属节点统一校验只读共享、节点权限与设备范围，
     * 否则直连成功后本机 adb 会绕过归属节点 ACL。
     */
    public static boolean allowsWifiDirect(String suffix) {
        if (suffix == null) return false;
        return "/screen".equals(suffix) || "/stream-ticket".equals(suffix);
    }
}

package cn.callfans.admin.lite.cluster;

import cn.callfans.admin.lite.LiteAdbDeviceService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * WiFi（ip:port）设备的跨节点 adb 直连：先用 TCP 预检端口，再在默认 adb server 上 adb connect（与
 * LiteDeviceScreenService 的截图/投屏使用同一个 adb server）；成功缓存 20 秒，失败冷却 15 秒避免反复卡顿。
 * 直连失败由调用方自动回退到归属节点中继。
 */
@Component
public class ClusterAdbDirect {
    private static final Logger log = LoggerFactory.getLogger(ClusterAdbDirect.class);
    private final ObjectProvider<LiteAdbDeviceService> adbProvider;
    private final Map<String, Long> okAt = new ConcurrentHashMap<>();
    private final Map<String, Long> failAt = new ConcurrentHashMap<>();

    public ClusterAdbDirect(ObjectProvider<LiteAdbDeviceService> adbProvider) {
        this.adbProvider = adbProvider;
    }

    public boolean isConnected(String target) {
        Long t = okAt.get(target);
        return t != null && System.currentTimeMillis() - t < 20_000L;
    }

    /** 尝试直连目标 ip:port；已连接/近期成功过直接返回 true。 */
    public boolean ensure(String target) {
        if (target == null || !target.contains(":")) return false;
        long now = System.currentTimeMillis();
        Long ok = okAt.get(target);
        if (ok != null && now - ok < 20_000L) return true;
        Long bad = failAt.get(target);
        if (bad != null && now - bad < 15_000L) return false;
        LiteAdbDeviceService adb = adbProvider.getIfAvailable();
        if (adb == null) return false;
        synchronized (this) {
            ok = okAt.get(target);
            if (ok != null && System.currentTimeMillis() - ok < 20_000L) return true;
            bad = failAt.get(target);
            if (bad != null && System.currentTimeMillis() - bad < 15_000L) return false;
            String exe = adb.locateAdb();
            if (exe == null) return false;
            try {
                String host = target.substring(0, target.lastIndexOf(':'));
                String port = target.substring(target.lastIndexOf(':') + 1);
                if (!host.matches("\\d{1,3}(\\.\\d{1,3}){3}") || !port.matches("\\d{1,5}")) return false;
                int p = Integer.parseInt(port);
                if (p < 1 || p > 65535) return false;
                boolean open;
                try (java.net.Socket s = new java.net.Socket()) {
                    s.connect(new java.net.InetSocketAddress(host, p), 1500);
                    open = true;
                } catch (Exception e) {
                    open = false;
                }
                if (!open) {
                    failAt.put(target, System.currentTimeMillis());
                    return false;
                }
                String out = adb.run(5, false, exe, "connect", target);
                boolean success = out != null && (out.contains("connected to") || out.contains("already connected"))
                        && !out.contains("failed") && !out.contains("cannot") && !out.contains("unable");
                if (success) {
                    okAt.put(target, System.currentTimeMillis());
                    failAt.remove(target);
                    log.info("集群 WiFi 设备直连成功：{}", target);
                } else {
                    failAt.put(target, System.currentTimeMillis());
                    log.info("集群 WiFi 设备直连失败（将回退归属节点中继）：{} {}", target, out == null ? "timeout" : out.trim());
                }
                return success;
            } catch (Exception e) {
                failAt.put(target, System.currentTimeMillis());
                log.debug("集群 WiFi 直连异常 {}：{}", target, e.toString());
                return false;
            }
        }
    }
}

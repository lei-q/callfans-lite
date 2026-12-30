package cn.callfans.admin.lite.cluster;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * 启动时恢复上次开启的集群端口。
 * 之前集群端口只在「生成邀请串/加入节点」时临时打开，应用重启/升级后端口关闭，
 * 对端心跳全部超时并把本节点记为离线。这里按 lite_cluster_node.enabled 自动恢复。
 */
@Component
public class LiteClusterAutoStart implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(LiteClusterAutoStart.class);

    private final LiteClusterIdentity identity;
    private final LiteClusterServer server;

    public LiteClusterAutoStart(LiteClusterIdentity identity, LiteClusterServer server) {
        this.identity = identity;
        this.server = server;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            if (!identity.enabled() || server == null || server.isEnabled()) return;
            server.enable();
            log.info("已按上次状态自动恢复集群共享端口");
        } catch (Exception e) {
            log.warn("自动恢复集群共享端口失败：{}", e.toString());
        }
    }
}

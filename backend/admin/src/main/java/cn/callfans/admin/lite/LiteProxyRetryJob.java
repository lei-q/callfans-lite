package cn.callfans.admin.lite;

import cn.callfans.social.api.config.api.service.network.NetworkService;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 补发「待办代理」。原产品里代理下发失败（设备离线、adb 不通…）会写一条待办，等「设备上线」事件再补发；
 * Lite 没有设备上线事件，所以待办永远没人处理。这里每分钟对已绑定代理的设备尝试一次
 * （{@link NetworkService#tryProvisionPendingProxy} 自己先查 Redis 里有没有待办，没有就立即返回，开销很小）。
 */
@Component
@ConditionalOnProperty(name = "callfans.lite.proxy-retry.enabled", havingValue = "true", matchIfMissing = true)
public class LiteProxyRetryJob {
    private static final Log log = LogFactory.getLog(LiteProxyRetryJob.class);
    private final JdbcTemplate jdbc;
    private final ObjectProvider<NetworkService> network;
    /** 失败后的退避：同一台设备补发失败后 10 分钟内不再试，避免代理长期不可用时每分钟刷错误日志、每分钟占用 adb */
    private final Map<String, Long> nextTry = new ConcurrentHashMap<>();
    private static final long BACKOFF_MS = 10 * 60_000L;

    public LiteProxyRetryJob(JdbcTemplate jdbc, ObjectProvider<NetworkService> network) {
        this.jdbc = jdbc;
        this.network = network;
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 40_000)
    public void retry() {
        NetworkService svc = network.getIfAvailable();
        if (svc == null) return;
        try {
            List<String> phones = jdbc.queryForList(
                    "SELECT DISTINCT a.phone_id FROM social_mobile_network_association a JOIN social_mobile_network n ON n.id = a.network_id "
                            + "WHERE a.deleted = 0 AND n.deleted = 0 AND n.operation_status = 'true'", String.class);
            for (String phone : phones) {
                Long due = nextTry.get(phone);
                if (due != null && System.currentTimeMillis() < due) continue;
                try {
                    boolean ok = svc.tryProvisionPendingProxy(phone);
                    if (ok) nextTry.remove(phone);
                    else {
                        nextTry.put(phone, System.currentTimeMillis() + BACKOFF_MS);
                        log.info("补发代理：设备 " + phone + " 仍有未补发的待办（原因见上方日志），10 分钟后再试");
                    }
                } catch (Exception e) {
                    log.warn("补发代理失败 phone=" + phone + "：" + e.getMessage());
                }
            }
        } catch (Exception e) {
            log.warn("补发代理任务异常：" + e.getMessage());
        }
    }
}

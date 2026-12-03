package cn.callfans.ingest.server.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.web.embedded.tomcat.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 接收方 Web 层配置
 * - Tomcat connector maxPostSize 兜底（2MB）— 防止超大体量 body 绕过 filter。
 *   使用 WebServerFactoryCustomizer 避免与 admin 已有 Tomcat factory bean 冲突。
 * - 开启定时任务（RetentionJob / HeartbeatRollupJob 需要）
 * - 精细控制由 DeviceIdHeaderFilter / ContentLengthGuardFilter 在更早的 Filter 链实现。
 */
@Slf4j
@Configuration
@EnableScheduling
public class IngestWebConfig implements WebServerFactoryCustomizer<TomcatServletWebServerFactory> {

    /**
     * Tomcat connector 兜底 maxPostSize — 防止超大体量 body 绕过 filter。
     * 需与 GzipRequestFilter 的 max-content-length 保持一致（2MB），
     * 否则 base64 图片类请求会先被 Tomcat 截断。
     */
    @Override
    public void customize(TomcatServletWebServerFactory factory) {
        factory.addConnectorCustomizers(connector -> {
            int maxPostSize = 2 * 1024 * 1024; // 2 MB
            connector.setMaxPostSize(maxPostSize);
            log.info("[IngestWebConfig] Tomcat maxPostSize set to {} bytes", maxPostSize);
        });
    }
}

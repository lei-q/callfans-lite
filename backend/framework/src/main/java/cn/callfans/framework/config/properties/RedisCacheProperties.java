package cn.callfans.framework.config.properties;

import jakarta.validation.constraints.NotNull;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * @描述：Cache 配置项
 * @創建人： Harman/Kardon
 * @創建時間：2024年07月05日 15:02
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@Configuration
@ConfigurationProperties("mobile.cache")
public class RedisCacheProperties {

    /**
     * {@link #redisScanBatchSize} 默认值
     */
    private static final Integer REDIS_SCAN_BATCH_SIZE_DEFAULT = 30;

    /**
     * redis scan 一次返回数量
     */
    private Integer redisScanBatchSize = REDIS_SCAN_BATCH_SIZE_DEFAULT;

    @NotNull(message = "缓存环境前缀不能为空")
    private String envPrefix;

    public @NotNull(message = "缓存环境前缀不能为空") String getEnvPrefix() {
        return envPrefix.concat(":");
    }
}

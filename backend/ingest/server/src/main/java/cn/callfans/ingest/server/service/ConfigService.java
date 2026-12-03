package cn.callfans.ingest.server.service;

import cn.callfans.ingest.api.dto.resp.ConfigResponse;
import cn.callfans.ingest.server.dao.entity.RxConfigVersionDO;
import cn.callfans.ingest.server.dao.mapper.RxConfigVersionMapper;
import cn.callfans.ingest.server.infra.ConfigCache;
import com.baomidou.dynamic.datasource.annotation.DS;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 配置管理 Service — ETag / If-None-Match 协商
 *
 * <p>读路径完全走 ConfigCache（Caffeine 5s → Redis → DB 回源），
 * 生产路径（发布新配置）写 DB + Redis + 发 RTopic 广播，让集群所有实例秒级收敛。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ConfigService {

    private final RxConfigVersionMapper configMapper;
    private final ConfigCache configCache;

    /**
     * 返回当前配置版本号（缓存优先 — 5s Caffeine 挡绝大多数读）
     */
    public int getCurrentConfigVersion() {
        return configCache.getVersion();
    }

    /**
     * 拉取完整配置（缓存优先 + ETag 304 协商）
     *
     * @param ifNoneMatch 客户端传的 If-None-Match: "v{version}"
     * @return ConfigResponse；null 表示客户端版本已最新（调用方应返回 304）
     */
    public ConfigResponse fetchConfig(String ifNoneMatch) {
        ConfigResponse resp = configCache.getConfig();
        int version = resp.getConfigVersion() != null ? resp.getConfigVersion() : 0;
        String clientEtag = parseEtag(ifNoneMatch);
        String serverEtag = "v" + version;
        if (serverEtag.equals(clientEtag)) {
            return null; // 304
        }
        return resp;
    }

    /**
     * 发布新配置（运维侧调用） — 写 DB → Redis → 广播
     * version 必须递增（技术设计 §5.4：同一 version 内容不可变）
     */
    @DS("rx")
    public int publishNewConfig(ConfigResponse newResp) {
        RxConfigVersionDO latest = configMapper.findLatest();
        int newVersion = (latest == null ? 0 : latest.getConfigVersion()) + 1;

        RxConfigVersionDO row = new RxConfigVersionDO();
        row.setConfigKey("global");
        row.setConfigVersion(newVersion);
        row.setSchemaVersion(newResp.getSchemaVersion() != null ? newResp.getSchemaVersion() : 1);
        row.setUpgradeRequired(newResp.getUpgradeRequired() != null ? newResp.getUpgradeRequired() : false);
        row.setMinAppVersion(newResp.getMinAppVersion());
        row.setAesEnabled(newResp.getAesEnabled() != null ? newResp.getAesEnabled() : true);
        row.setSensitiveDictVersion(newResp.getSensitiveDictVersion() != null ? newResp.getSensitiveDictVersion() : 1);
        try {
            row.setConfigJson(newResp.getClientConfig() != null
                    ? newResp.getClientConfig().toString() : null);
        } catch (Exception e) {
            row.setConfigJson(null);
        }
        configMapper.insert(row);

        configCache.publish(row);
        log.info("[ConfigService] 新配置已发布: version={}", newVersion);
        return newVersion;
    }

    private String parseEtag(String header) {
        if (header == null) return null;
        String cleaned = header.trim();
        if (cleaned.length() >= 2 && cleaned.startsWith("\"") && cleaned.endsWith("\"")) {
            cleaned = cleaned.substring(1, cleaned.length() - 1);
        }
        return cleaned;
    }
}

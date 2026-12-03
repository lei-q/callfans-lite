package cn.callfans.ingest.api.dto.resp;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * GET /v1/config 拉取接收方配置响应（契约 §4.3）
 * 支持 ETag / If-None-Match 协商：客户端带上 If-None-Match: v{version} 时，
 * 若服务端 version 未变更则返回 304 Not Modified，否则返回完整 JSON + ETag 头。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ConfigResponse {

    /** schema 版本 */
    private Integer schemaVersion;

    /** 配置版本号（单调递增） */
    private Integer configVersion;

    /** 客户端是否必须升级后才能继续使用上送接口 */
    private Boolean upgradeRequired;

    /** 最低兼容 App 版本号（upgradeRequired=true 时生效） */
    private String minAppVersion;

    /** 上送端点地址（多实例部署时客户端可能需要切换） */
    private String ingestEndpoint;

    /** 是否开启 AES 加密（开关关闭时客户端可以提交明文） */
    private Boolean aesEnabled;

    /** 敏感词关键词版本号（客户端用来判断本地词典是否需要更新） */
    private Integer sensitiveDictVersion;

    /** 客户端可按需加载的自由配置 JSON（如上报间隔、缓存策略等） */
    private JsonNode clientConfig;
}

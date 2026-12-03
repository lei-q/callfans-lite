package cn.callfans.ingest.server.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Configuration;

/**
 * Jackson 全局安全加固（StreamReadConstraints + 严格模式）
 * 针对 JSON 炸弹 / 深层嵌套 / 超长字符串 / 未知字段 等安全风险。
 *
 * <p>注意：此配置修改 Spring 全局 {@link ObjectMapper}，影响所有端点的 JSON 反序列化。
 * /v1/** 端点的严格模式（FAIL_ON_UNKNOWN_PROPERTIES=true）是为了防止隐式字段注入；
 * 非 /v1/** 端点保持宽松（Spring Boot 默认行为），避免管理后台出现兼容性问题。
 * 因此 {@code strictObjectMapper()} 返回一个严格版本，仅供 /v1/** 端点内部使用。</p>
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class JacksonConfig {

    private final IngestProperties properties;
    private final ObjectMapper objectMapper; // Spring 全局

    @PostConstruct
    public void globalHardening() {
        com.fasterxml.jackson.core.StreamReadConstraints constraints =
                com.fasterxml.jackson.core.StreamReadConstraints.builder()
                        .maxNestingDepth(properties.getPayload().getJacksonMaxDepth())
                        .maxStringLength(properties.getPayload().getJacksonMaxStringLength())
                        .maxNumberLength(properties.getPayload().getJacksonMaxNumberLength())
                        .maxNameLength(properties.getPayload().getJacksonMaxNameLength())
                        .build();
        objectMapper.getFactory().setStreamReadConstraints(constraints);

        // 禁用 timestamp 格式，默认 ISO-8601
        objectMapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

        // 注册 JSR310 支持（Spring Boot 通常自动注册，这里幂等兜底）
        try {
            objectMapper.registerModule(new JavaTimeModule());
        } catch (Exception ignore) {
            log.debug("[JacksonConfig] JSR310 模块可能已注册，跳过");
        }

        log.info("[JacksonConfig] StreamReadConstraints 已应用: depth={}, strLen={}, numLen={}, nameLen={}",
                properties.getPayload().getJacksonMaxDepth(),
                properties.getPayload().getJacksonMaxStringLength(),
                properties.getPayload().getJacksonMaxNumberLength(),
                properties.getPayload().getJacksonMaxNameLength());
    }

    /**
     * 返回一个开启 FAIL_ON_UNKNOWN_PROPERTIES 的严格 ObjectMapper，
     * 仅供 /v1/** 端点内部手动解析原始请求体时使用。
     * Controller 使用 @RequestBody 时 Spring Boot 会走全局 ObjectMapper（FAIL_ON_UNKNOWN_PROPERTIES=false），
     * 如需严格模式，需手动 inject 本方法返回的实例或在 Filter 层自行解析。
     */
    public ObjectMapper strictObjectMapper() {
        ObjectMapper strict = objectMapper.copy();
        strict.configure(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, true);
        strict.configure(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES, true);
        return strict;
    }
}

package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 对象存储 STS 临时凭据（OpenAPI schema: FileUploadSts）。
 * <p>
 * 平台签发的直传凭据，forcePathStyle 固定为 true。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudFileUploadSts {

    /**
     * 对象存储服务端点
     */
    private String endpoint;

    /**
     * 对象存储区域
     */
    private String region;

    /**
     * 存储桶名称
     */
    private String bucket;

    /**
     * 对象键（对象存储物理路径）
     */
    private String objectKey;

    /**
     * 临时访问密钥 ID
     */
    private String accessKeyId;

    /**
     * 临时访问密钥
     */
    private String secretAccessKey;

    /**
     * 会话令牌
     */
    private String sessionToken;

    /**
     * 是否使用路径风格寻址，恒为 true
     */
    private Boolean forcePathStyle;

    /**
     * 凭据过期时间，RFC 3339 带 offset
     */
    private String expiration;
}

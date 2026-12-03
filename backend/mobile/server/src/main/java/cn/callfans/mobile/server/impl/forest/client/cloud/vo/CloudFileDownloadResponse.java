package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 文件下载响应（OpenAPI schema: FileDownloadResponse）。
 * <p>
 * 包含对象存储临时下载地址和可信文件元数据；下载地址有效期 300 秒。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudFileDownloadResponse {

    /**
     * 当前 AK 租户的 fileTid，十进制字符串，取值 1～9223372036854775807；不接受 JSON 数字、前导零、符号或空白
     */
    private String fileTid;

    /**
     * 租户文件名称
     */
    private String fileName;

    /**
     * 平台对象存储公网端点的临时签名 GET URL，有效期 300 秒
     */
    private String downloadUrl;

    /**
     * 下载授权到期时间，RFC 3339 带 offset
     */
    private String expiresAt;

    /**
     * 可信完整内容的 SHA-256 摘要，64 位小写十六进制字符串
     */
    private String sha256;

    /**
     * 可信实际字节数，最小为 1
     */
    private Integer sizeBytes;
}

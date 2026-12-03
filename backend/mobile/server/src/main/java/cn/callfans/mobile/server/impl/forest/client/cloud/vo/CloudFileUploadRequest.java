package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 文件上传登记请求（OpenAPI schema: FileUploadRequest）。
 * <p>
 * 登记一次待上传的租户文件，平台校验摘要后签发 STS 凭据；tenantPath 为租户网盘绝对路径，与对象存储物理路径独立。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudFileUploadRequest {

    /**
     * 租户网盘绝对路径，包含文件名，最长 2048 字符；与对象存储物理路径独立
     */
    private String tenantPath;

    /**
     * 完整文件原始字节的 SHA-256 摘要，64 位小写十六进制字符串
     */
    private String sha256;

    /**
     * 文件字节数，范围 1～34359738368
     */
    private Long sizeBytes;

    /**
     * 文件分类编码；内置值 APK（安卓安装包，APK/XAPK/APKS 均填 APK）、IMAGE、VIDEO、AUDIO、OTHER，实际可填范围以当前启用值为准
     */
    private String fileCategory;

    /**
     * 可选文件 MIME 类型，最长 255 字符
     */
    private String mimeType;

    /**
     * 可选上传有效期秒数，范围 900～3600，缺省 900
     */
    private Integer durationSeconds;

    /**
     * 可选是否自动创建不存在的父目录，缺省 false
     */
    private Boolean createDirectories;

    /**
     * 可选租户文件记录 ID（fs_tenant_file.id），十进制字符串
     */
    private String fileTid;
}

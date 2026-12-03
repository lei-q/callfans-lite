package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 备份记录条目（OpenAPI schema: PhoneBackupQueryItem）。
 * <p>
 * 不包含存储端点、临时凭据或加密快照内容；id 为还原请求所使用的备份 ID。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudPhoneBackupQueryItem {

    /**
     * 备份 ID；还原请求使用此值
     */
    private String id;

    /**
     * 12 位副本编号，E 表示 ectype，与云机共享交错日序列编码
     */
    private String code;

    /**
     * 备份时的原云机编号
     */
    private String sourcePhoneCode;

    /**
     * 源镜像 manifest 摘要，形如 sha256: 开头的 64 位十六进制
     */
    private String imageDigest;

    /**
     * 源 Android 主版本号
     */
    private Integer androidVersion;

    /**
     * 结构化逐文件备份格式版本，当前固定为 1
     */
    private Integer formatVersion;

    /**
     * 备份状态：0 创建中、1 完整、-1 失败
     */
    private Integer status;

    /**
     * 完整备份的可信清单摘要（64 位小写十六进制）；非完整备份时为 null
     */
    private String manifestSha256;

    /**
     * 普通文件对象数；非完整备份时为 null
     */
    private Integer fileCount;

    /**
     * 对象总字节数，以十进制字符串传输；非完整备份时为 null
     */
    private String totalBytes;

    /**
     * 备份受理时间，RFC 3339 格式
     */
    private String createdAt;

    /**
     * 完整备份完成时间，RFC 3339 格式；尚未完成时为 null
     */
    private String completedAt;

    /**
     * 创建备份时填写的备注，最多 510 字符；未填写或历史记录为 null
     */
    private String remark;
}

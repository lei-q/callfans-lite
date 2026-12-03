package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 文件上传授权（OpenAPI schema: FileUploadGrant）。
 * <p>
 * 平台签发的对象存储 STS 临时凭据；sts 为 null 表示命中秒传（status=1），无需再上传。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudFileUploadGrant {

    /**
     * 租户文件记录 ID（fs_tenant_file.id），十进制字符串
     */
    private String fileTid;

    /**
     * 上传处理状态：0 上传中、1 可用、-1 上传失败、-2 上传超时、2 待删除
     */
    private Integer status;

    /**
     * 对象存储 STS 临时凭据；为 null 表示命中秒传（status=1）
     */
    private CloudFileUploadSts sts;

    /**
     * 上传截止时间，RFC 3339 带 offset；可为 null
     */
    private String uploadDeadlineAt;

    /**
     * 内网校验等待预算秒数：15+ceil(sizeBytes/104857600)，APK 再加 30 秒；可配置，非吞吐保证
     */
    private Integer waitSeconds;
}

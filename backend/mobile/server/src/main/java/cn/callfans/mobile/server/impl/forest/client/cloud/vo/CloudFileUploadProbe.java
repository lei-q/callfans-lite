package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 文件上传状态探测结果（OpenAPI schema: FileUploadProbe）。
 * <p>
 * 描述租户文件当前的上传处理阶段与后续探测建议。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudFileUploadProbe {

    /**
     * 租户文件记录 ID（fs_tenant_file.id），十进制字符串
     */
    private String fileTid;

    /**
     * 上传处理状态：0 上传中、1 可用、-1 上传失败、-2 上传超时、2 待删除
     */
    private Integer status;

    /**
     * 当前处理阶段标识
     */
    private String stage;

    /**
     * 处理说明信息，最长 500 字符；可能为 null
     */
    private String message;

    /**
     * 建议的下次探测间隔秒数，最小为 0
     */
    private Integer nextProbeAfterSeconds;

    /**
     * 校验截止时间，RFC 3339 带 offset；可为 null
     */
    private String verifyDeadlineAt;

    /**
     * 内网校验等待预算秒数：15+ceil(sizeBytes/104857600)，APK 再加 30 秒；可配置，非吞吐保证
     */
    private Integer waitSeconds;
}

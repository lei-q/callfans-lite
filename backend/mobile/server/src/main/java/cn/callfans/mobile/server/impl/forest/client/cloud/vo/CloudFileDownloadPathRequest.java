package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 文件下载（按网盘路径）请求（OpenAPI schema: FileDownloadPathRequest）。
 * <p>
 * 按租户网盘路径申请临时下载地址，仅读取已有目录。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudFileDownloadPathRequest {

    /**
     * 当前 AK 租户网盘完整文件路径，最长 2048 字符；NFC 规范化、区分大小写，禁止点段、空段和反斜杠
     */
    private String tenantPath;
}

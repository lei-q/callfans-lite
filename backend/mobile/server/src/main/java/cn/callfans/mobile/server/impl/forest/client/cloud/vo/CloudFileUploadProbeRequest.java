package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 文件上传状态探测请求（OpenAPI schema: FileUploadProbeRequest）。
 * <p>
 * 查询指定租户文件的上传处理状态。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudFileUploadProbeRequest {

    /**
     * 租户文件记录 ID（fs_tenant_file.id），十进制字符串
     */
    private String fileTid;

    /**
     * 可选是否将终态仍未完成的上传明确置为失败；已成功不改失败，迟到结果不恢复失败或超时，缺省 false
     */
    private Boolean forceFailIfIncomplete;
}

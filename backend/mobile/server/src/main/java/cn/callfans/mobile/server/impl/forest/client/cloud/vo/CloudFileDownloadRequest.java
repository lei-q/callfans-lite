package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 文件下载请求（OpenAPI schema: FileDownloadRequest）。
 * <p>
 * 按租户文件 ID 申请临时下载地址。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudFileDownloadRequest {

    /**
     * 当前 AK 租户的 fileTid，十进制字符串，取值 1～9223372036854775807；不接受 JSON 数字、前导零、符号或空白
     */
    private String fileTid;
}

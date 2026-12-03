package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * ADB 会话 ID 请求（OpenAPI schema: AdbSessionIdRequest）。
 * <p>
 * 只操作当前 AK 租户的 ADB 会话；id 必填。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudAdbSessionIdRequest {

    /**
     * ADB 会话 ID，必填；1～9223372036854775807 的正整数十进制字符串，
     * 不接受 JSON 数字、前导零、符号或空白
     */
    private String id;
}

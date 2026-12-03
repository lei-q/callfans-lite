package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 云机连接凭证签发请求（OpenAPI schema: PhoneConnectionTicketRequest）。
 * <p>
 * 为当前 AK 租户的单台在线运行云机签发一次性 WebRTC 连接凭证，断线重连须重新申请。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudPhoneConnectionTicketRequest {

    /**
     * 云机业务编号，忽略首尾空白
     */
    private String phoneCode;

    /**
     * 连接票据有效时长，单位毫秒，范围 5000～300000，缺省 25000
     */
    private Integer durationMs;
}

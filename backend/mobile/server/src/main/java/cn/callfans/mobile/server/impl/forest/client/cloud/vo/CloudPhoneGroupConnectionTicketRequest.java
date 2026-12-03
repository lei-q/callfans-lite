package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * 群控连接凭证签发请求（OpenAPI schema: PhoneGroupConnectionTicketRequest）。
 * <p>
 * 主控与 1～99 台从控合计最多 100 台，仅当前 AK 租户的在线运行云机；已消费票据不能复用。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudPhoneGroupConnectionTicketRequest {

    /**
     * 主控云机编号；不得同时出现在从控列表中
     */
    private String mainPhoneCode;

    /**
     * 从控云机编号列表；忽略首尾空白后整批不得重复
     */
    private List<String> followerPhoneCodes;

    /**
     * 连接票据有效时长，单位毫秒，范围 5000～300000，缺省 25000
     */
    private Integer durationMs;
}

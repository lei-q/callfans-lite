package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 云机停止请求（OpenAPI schema: PhoneStopRequest）。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudPhoneStopRequest {

    /**
     * 云机编号列表；各编号去除首尾空白后不得重复
     */
    private List<String> phoneCodes;
}

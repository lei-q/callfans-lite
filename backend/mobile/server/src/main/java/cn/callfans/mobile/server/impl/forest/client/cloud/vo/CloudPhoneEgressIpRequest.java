package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 云机出口 IP 查询任务创建请求（OpenAPI schema: PhoneEgressIpRequest）。
 * <p>
 * 按当前生效代理或直连查询出口 IP，不重启云机，也不修改代理与设备环境。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudPhoneEgressIpRequest {

    /**
     * 云机编号列表；各编号去除首尾空白后不得重复
     */
    private List<String> phoneCodes;
}

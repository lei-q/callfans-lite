package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 云机出口 IP 查询结果（OpenAPI schema: PhoneEgressIpResult）。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudPhoneEgressIpResult {

    /**
     * 实际查询获得的有效公网出口 IP
     */
    private String egressIp;

    /**
     * 该出口 IP 对应的国家或地区中文名称
     */
    private String egressIpRegion;
}

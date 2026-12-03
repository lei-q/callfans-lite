package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 修改单块板卡的云机规格请求（OpenAPI schema: BoardChangePhoneSpecRequest）。
 * <p>
 * 租户身份由 AK 确定，不接受 tenantId。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudBoardChangePhoneSpecRequest {

    /**
     * 当前 AK 租户拥有的板卡编号
     */
    private String boardCode;

    /**
     * 启用且属于目标板卡型号的云机规格编码
     */
    private String phoneSpecCode;
}

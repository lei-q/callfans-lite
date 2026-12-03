package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * 修改板卡云机类型请求（OpenAPI schema: BoardChangePhoneTypeRequest）。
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
public class CloudBoardChangePhoneTypeRequest {

    /**
     * 待修改的板卡编号列表；各编号去除首尾空白后不得重复，最多 100 个
     */
    private List<String> boardCodes;

    /**
     * 云机类型：1 标准云机，2 高端真机；必须属于板卡支持的云机类型
     */
    private Integer phoneType;
}

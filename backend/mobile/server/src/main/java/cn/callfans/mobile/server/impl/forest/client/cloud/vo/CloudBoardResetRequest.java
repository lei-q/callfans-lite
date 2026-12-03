package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * 板卡重置请求（OpenAPI schema: BoardResetRequest）。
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
public class CloudBoardResetRequest {

    /**
     * 待重置的板卡编号列表；各编号去除首尾空白后不得重复，最多 100 个
     */
    private List<String> boardCodes;
}

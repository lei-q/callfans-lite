package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * 板卡服务重启请求（OpenAPI schema: BoardRestartRequest）。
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
public class CloudBoardRestartRequest {

    /**
     * 待重启的板卡编号列表；各编号去除首尾空白后不得重复，最多 100 个
     */
    private List<String> boardCodes;
}

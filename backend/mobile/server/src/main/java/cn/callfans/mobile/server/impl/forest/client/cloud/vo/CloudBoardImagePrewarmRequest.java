package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * 板卡镜像预热请求（OpenAPI schema: BoardImagePrewarmRequest）。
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
public class CloudBoardImagePrewarmRequest {

    /**
     * 待预热镜像的板卡编号列表；各编号去除首尾空白后不得重复，最多 100 个
     */
    private List<String> boardCodes;

    /**
     * 需要预热的镜像引用（镜像名称 + 标签）
     */
    private CloudImageRef image;
}

package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * 板卡镜像移除请求（OpenAPI schema: BoardImageRemoveRequest）。
 * <p>
 * 租户身份由 AK 确定，不接受 tenantId；不传的筛选项按 null 语义处理。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudBoardImageRemoveRequest {

    /**
     * 待清理镜像的板卡编号列表；各编号去除首尾空白后不得重复，最多 100 个
     */
    private List<String> boardCodes;

    /**
     * 不删除的镜像列表；不传则移除全部未使用镜像，最多 100 项且不可重复
     */
    private List<CloudImageRef> excludeImages;
}

package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * 云机备份滚动查询请求（OpenAPI schema: PhoneBackupQueryRequest）。
 * <p>
 * 按备份 ID 降序滚动查询，下一批需原样回传上次响应的 nextCursor 并保持筛选条件不变。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudPhoneBackupQueryRequest {

    /**
     * 滚动查询窗口，首次查询游标传 null
     */
    private CloudScroller scroller;

    /**
     * 可选源云机编号；为 null 表示不按源云机过滤
     */
    private String sourcePhoneCode;

    /**
     * 可选备份状态：0 创建中、1 完整、-1 失败；还原选择时使用 1
     */
    private Integer status;

    /**
     * 可选目标云机编号集合；按所选目标的租户及目标板卡最小存储容量在分页前筛选备份
     */
    private List<String> targetPhoneCodes;
}

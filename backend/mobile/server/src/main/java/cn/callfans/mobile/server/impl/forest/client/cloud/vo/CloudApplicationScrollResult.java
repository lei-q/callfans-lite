package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * 应用滚动查询结果（OpenAPI schema: ApplicationScrollResult）。
 * <p>
 * 按租户文件 ID 降序返回，nextCursor 为排他游标，hasMore 为 false 时游标为 null。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudApplicationScrollResult implements CloudScrollPage<CloudApplicationQueryItem> {

    /**
     * 按租户文件 ID 降序排列的结果项
     */
    private List<CloudApplicationQueryItem> items;

    /**
     * 下一批的排他游标；hasMore 为 false 时为 null
     */
    private Map<String, Object> nextCursor;

    /**
     * 本次请求使用的滚动窗口大小，范围 1～2000
     */
    private Integer size;

    /**
     * 是否仍可能存在下一批数据
     */
    private Boolean hasMore;
}

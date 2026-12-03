package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 应用滚动查询请求（OpenAPI schema: ApplicationQueryRequest）。
 * <p>
 * 查询当前 AK 租户可用且启用的应用；可选筛选组合取交集，后续滚动需保持条件不变。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudApplicationQueryRequest {

    /**
     * 滚动查询窗口，首次查询游标传 null
     */
    private CloudScroller scroller;

    /**
     * 可选应用名称包含匹配，最长 255 字符
     */
    private String appName;

    /**
     * 可选包名精确匹配，最长 255 字符
     */
    private String packageName;

    /**
     * 可选应用分类字典 value 精确匹配，最长 64 字符
     */
    private String categoryId;
}

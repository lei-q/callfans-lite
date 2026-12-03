package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 查询已启用镜像请求（OpenAPI schema: ImageQueryRequest）。
 * <p>
 * 租户身份由 AK 确定，不接受 tenantId；镜像名称和标签分别精确匹配，可选条件组合取交集，省略或 null 表示不筛选。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudImageQueryRequest {

    /**
     * 本次查询的滚动窗口
     */
    private CloudScroller scroller;

    /**
     * 镜像名称，精确匹配；省略或 null 不筛选
     */
    private String name;

    /**
     * 镜像标签，精确匹配；省略或 null 不筛选
     */
    private String tag;

    /**
     * Android 版本，精确匹配；省略或 null 不筛选
     */
    private String androidVersion;

    /**
     * 发布类型：0 测试版，1 正式版；null 表示不筛选
     */
    private Integer releaseType;
}

package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 文件滚动查询请求（OpenAPI schema: FileQueryRequest）。
 * <p>
 * 查询当前 AK 租户的文件，包含处理中、可用、失败、超时及停用文件，排除待删除文件；
 * 筛选取交集，按 fileTid 降序滚动，不包含子租户。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudFileQueryRequest {

    /**
     * 滚动查询窗口，首次查询游标传 null
     */
    private CloudScroller scroller;

    /**
     * 可选文件名包含匹配，最长 255 字符；去除首尾空白，空白不筛选，%、_、! 按普通字符匹配
     */
    private String fileName;

    /**
     * 可选文件分类字典编码精确匹配（例如 APK），最长 64 字符；去除首尾空白，空白不筛选
     */
    private String fileCategory;

    /**
     * 可选处理状态：-2 超时、-1 失败、0 处理中、1 可用；省略或 null 不筛选
     */
    private Integer status;
}

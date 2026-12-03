package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 品牌机型滚动查询请求（OpenAPI schema: PhoneModelScrollRequest）。
 * <p>
 * 查询全平台启用的品牌机型；编号和名称为包含匹配，brand 与 androidVersion 为精确匹配，
 * 多个条件取交集。不接受 keyword、status 或租户字段。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudPhoneModelScrollRequest {

    /**
     * 本次查询的滚动窗口，必填；按品牌机型 ID 降序读取，首次查询游标为 null
     */
    private CloudScroller scroller;

    /**
     * 品牌机型编号，包含匹配；去除首尾空白，省略、null 或空白不筛选，最长 64 字符。
     * 多个条件取交集，百分号和下划线按普通字符处理
     */
    private String phoneModelCode;

    /**
     * 品牌机型名称，包含匹配；去除首尾空白，省略、null 或空白不筛选，最长 128 字符。
     * 多个条件取交集，百分号和下划线按普通字符处理
     */
    private String name;

    /**
     * 品牌字典值，精确匹配；去除首尾空白，省略、null 或空白不筛选，最长 64 字符。
     * 多个条件取交集，百分号和下划线按普通字符处理
     */
    private String brand;

    /**
     * Android 版本字典值，精确匹配；去除首尾空白，省略、null 或空白不筛选，最长 64 字符。
     * 多个条件取交集，百分号和下划线按普通字符处理
     */
    private String androidVersion;
}

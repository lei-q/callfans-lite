package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * ADB 会话滚动查询请求（OpenAPI schema: AdbScrollRequest）。
 * <p>
 * 查询当前 AK 租户的 ADB 会话，不会查询子租户；按会话 ID 降序滚动。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudAdbScrollRequest {

    /**
     * 本次查询的滚动窗口，必填；按会话 ID 降序读取，首次查询游标为 null
     */
    private CloudScroller scroller;

    /**
     * 可选云机业务编号，精确匹配，最长 64 字符；省略或 null 不筛选
     */
    private String phoneCode;

    /**
     * 会话状态：0 待连接、1 连接中（含重连等待）、2 中断、3 取消；省略或 null 不筛选
     */
    private Integer status;
}

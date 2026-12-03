package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 查询已启用的公共云机规格请求（OpenAPI schema: PhoneSpecQueryRequest）。
 * <p>
 * 租户身份由 AK 确定，不接受 tenantId；两个业务编码均可省略或为 null，同时传入时取交集，编号采用精确匹配。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudPhoneSpecQueryRequest {

    /**
     * 本次查询的滚动窗口
     */
    private CloudScroller scroller;

    /**
     * 云机规格编号，对应主数据 code；省略或 null 时不筛选
     */
    private String phoneSpecCode;

    /**
     * 板卡型号编号，对应主数据 code；省略或 null 时不筛选
     */
    private String boardModelCode;
}

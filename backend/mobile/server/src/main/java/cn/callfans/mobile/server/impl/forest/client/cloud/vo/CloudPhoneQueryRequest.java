package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 查询当前 AK 所属租户云机的滚动请求（OpenAPI schema: PhoneQueryRequest）。
 * <p>
 * 按云机 ID 降序滚动查询，不计算总数、不使用 OFFSET；后续批次保持筛选条件不变。租户身份由 AK 确定，不接受 tenantId。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudPhoneQueryRequest {

    /**
     * 本次查询的滚动窗口
     */
    private CloudScroller scroller;

    /**
     * 云机运行状态筛选；null 表示不筛选。0=未知，1=启动中，2=运行中，3=已关机，4=异常
     */
    private Integer status;

    /**
     * 云机类型：1 标准云机，2 高端真机
     */
    private Integer phoneType;

    /**
     * 云机在线状态筛选；true=在线，false=离线，null 表示不筛选
     */
    private Boolean online;

    /**
     * 所属板卡的全局唯一编码筛选；null 表示不筛选
     */
    private String boardCode;
}

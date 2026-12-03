package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 查询板卡请求（OpenAPI schema: BoardQueryRequest）。
 * <p>
 * 租户身份由 AK 确定，不接受 tenantId；不传的筛选项按 null 语义处理（不筛选）。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudBoardQueryRequest {

    /**
     * 本次查询的滚动窗口
     */
    private CloudScroller scroller;

    /**
     * 板卡生命周期状态筛选；null 表示不筛选。1=AVAILABLE（待分配），2=ALLOCATED（已分配），3=FAULT（故障），4=MAINTENANCE（维护中）
     */
    private Integer status;

    /**
     * 板卡在线状态筛选；true=在线，false=离线，null=不筛选
     */
    private Boolean online;
}

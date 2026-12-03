package cn.callfans.mobile.server.impl.device.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 云机代理启停结果。
 * <p>
 * 平台的代理任务是异步的：接口同步返回的是「受理结果」，
 * 任务编号对应 {@code 32015=启动代理}、{@code 32016=关闭代理}。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudProxyResultVO {

    /**
     * 我们平台的设备编号
     */
    private String deviceId;

    /**
     * 云机编号
     */
    private String phoneCode;

    /**
     * 平台任务编号
     */
    private String taskId;

    /**
     * 任务状态：0 排队中，1 待执行，2 执行中，6 执行成功，-1 执行失败，-2 执行前取消，-3 执行超时
     */
    private Integer status;

    /**
     * 平台是否受理
     */
    private Boolean accepted;

    /**
     * 拒绝原因业务码（未受理时才有）
     */
    private Integer reasonCode;

    /**
     * 平台返回的消息
     */
    private String message;

    /**
     * 是否下发成功（受理即成功，任务失败平台会自行清除云机上的代理）
     */
    private Boolean success;

    /**
     * 说明
     */
    private String remark;
}

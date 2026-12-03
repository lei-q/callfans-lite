package cn.callfans.mobile.server.impl.device.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 云机脚本执行结果。
 * <p>
 * 就是平台 {@code POST /open-api/task/info} 返回的那条任务信息，
 * 只是把任务所属的云机换成了我们自己的设备编号：
 * 平台只认云机编号（{@code phoneCode}），业务侧只认设备编号
 * （{@code mobile_device.id}），两边对上是这里做的事。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudScriptResultVO {

    /**
     * 我们平台的设备编号（{@code mobile_device.id}）
     */
    private String deviceId;

    /**
     * 平台云机编号（{@code phoneCode}），云平台那边只认这个
     */
    private String phoneCode;

    /**
     * 平台任务编号；平台未受理时为空
     */
    private String taskId;

    /**
     * 任务状态：0 排队中、1 待执行、2 执行中、6 执行成功、
     * -1 执行失败、-2 执行前取消、-3 执行超时；查不到时为空
     */
    private Integer status;

    /**
     * 任务状态名称
     */
    private String statusLabel;

    /**
     * 平台的任务执行消息；无消息时为空
     */
    private String message;

    /**
     * 脚本退出码：0 成功、126 不可执行、127 命令不存在、128+ 信号编号、
     * 137 表示脚本被强制终止（超时）；平台没给结果时为空
     */
    private Integer exitCode;

    /**
     * 脚本输出（标准输出与标准错误合并），最多 65536 字节，
     * 超出时平台会截断并加 {@code [output truncated]} 标记
     */
    private String output;

    /**
     * 任务创建时间（RFC 3339）
     */
    private String createdAt;

    /**
     * 任务开始执行时间（RFC 3339）
     */
    private String startedAt;

    /**
     * 任务执行结束时间（RFC 3339）
     */
    private String finishedAt;

    /**
     * 是否执行成功：只有任务成功且退出码为 0 才算成功
     */
    private Boolean success;

    /**
     * 失败原因或补充说明（比如退出码 137 是被平台超时强杀）
     */
    private String remark;
}

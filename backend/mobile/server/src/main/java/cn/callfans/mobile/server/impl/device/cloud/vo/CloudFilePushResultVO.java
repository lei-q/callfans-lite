package cn.callfans.mobile.server.impl.device.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 云机文件推送结果。
 * <p>
 * 一台云机一条，对应平台 {@code POST /open-api/task/info} 里那个推送任务的
 * 状态；平台只认云机编号（{@code phoneCode}），这里把云机换成我们自己的
 * 设备编号（{@code mobile_device.id}）。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudFilePushResultVO {

    /**
     * 我们平台的设备编号（{@code mobile_device.id}）
     */
    private String deviceId;

    /**
     * 平台云机编号（{@code phoneCode}），云平台那边只认这个
     */
    private String phoneCode;

    /**
     * 平台租户文件编号（{@code fileTid}），文件在平台对象存储里的标识
     */
    private String fileTid;

    /**
     * 文件在平台租户网盘里的路径
     */
    private String tenantPath;

    /**
     * 文件落到云机里的完整路径（形如 {@code /sdcard/Download/demo.bin}）
     */
    private String destination;

    /**
     * 文件名
     */
    private String fileName;

    /**
     * 文件字节数；只推送已有文件时取不到，为空
     */
    private Long fileSize;

    /**
     * 文件 SHA-256 摘要（小写十六进制）；只推送已有文件时取不到，为空
     */
    private String sha256;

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
     * 是否推送成功
     */
    private Boolean success;

    /**
     * 失败原因或补充说明
     */
    private String remark;
}

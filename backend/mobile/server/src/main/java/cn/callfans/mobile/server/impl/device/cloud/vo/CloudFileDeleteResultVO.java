package cn.callfans.mobile.server.impl.device.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 云机内文件删除结果。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudFileDeleteResultVO {

    /**
     * 我们平台的设备编号
     */
    private String deviceId;

    /**
     * 平台云机编号
     */
    private String phoneCode;

    /**
     * 删除的文件路径
     */
    private List<String> destinations;

    /**
     * 平台任务编号
     */
    private String taskId;

    /**
     * 任务状态，6 表示执行成功
     */
    private Integer status;

    /**
     * 任务状态名称
     */
    private String statusLabel;

    /**
     * 平台给出的信息
     */
    private String message;

    /**
     * 是否删除成功
     */
    private Boolean success;

    /**
     * 结果说明
     */
    private String remark;
}

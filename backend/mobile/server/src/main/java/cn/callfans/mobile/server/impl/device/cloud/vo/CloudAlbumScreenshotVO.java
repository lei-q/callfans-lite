package cn.callfans.mobile.server.impl.device.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 云机截图入相册的结果。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudAlbumScreenshotVO {

    /**
     * 我们平台的设备编号（{@code mobile_device.id}）
     */
    private String deviceId;

    /**
     * 平台云机编号（{@code phoneCode}）
     */
    private String phoneCode;

    /**
     * 平台任务编号；平台未受理时为空
     */
    private String taskId;

    /**
     * 截图在云机里的完整路径，例如 /sdcard/DCIM/Camera/screenshot_20261112_101530.png
     */
    private String filePath;

    /**
     * 截图文件名
     */
    private String fileName;

    /**
     * 截图字节数；没取到时为空
     */
    private Long fileSize;

    /**
     * 脚本退出码：0 成功
     */
    private Integer exitCode;

    /**
     * 是否成功：脚本退出码为 0 且确实取到了截图路径
     */
    private Boolean success;

    /**
     * 结果说明
     */
    private String remark;
}

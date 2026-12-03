package cn.callfans.mobile.server.impl.device.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 单台云机的截图预览信息。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudPreviewItemVO {

    /**
     * 设备主键 ID
     */
    private String deviceId;

    /**
     * 平台云机编号（phoneCode）
     */
    private String phoneCode;

    /**
     * 可直接 GET 的完整图片预览地址（已包含 token，前端不要落库、不要打印日志）
     */
    private String previewUrl;
}

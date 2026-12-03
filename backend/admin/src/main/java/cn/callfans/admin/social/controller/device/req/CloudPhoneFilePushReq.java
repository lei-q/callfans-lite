package cn.callfans.admin.social.controller.device.req;

import cn.callfans.commons.core.domain.BaseEntity;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;

/**
 * 云机推送已有文件-入参。
 * <p>
 * 文件来源三选一：租户文件编号（{@code fileTid}）、租户网盘路径
 * （{@code tenantPath}）、公网可下载地址（{@code url}）。
 * <p>
 * 云平台只认云机编号，这里对外统一用我们自己的设备编号
 * （{@code mobile_device.id}），后端再换算成云机编号提交给平台。
 *
 * @author everyBody
 */
@EqualsAndHashCode(callSuper = true)
@Data
public class CloudPhoneFilePushReq extends BaseEntity {

    /**
     * 设备编号集合（mobile_device.id），只能是云机，单次最多 100 台
     */
    @NotEmpty(message = "设备编号集合不可为空")
    private List<String> deviceIds;

    /**
     * 平台租户文件编号（fileTid）；与 tenantPath、url 三选一
     */
    private String fileTid;

    /**
     * 文件在平台租户网盘里的路径；与 fileTid、url 三选一
     */
    private String tenantPath;

    /**
     * 公网可下载的文件地址（http/https）；与 fileTid、tenantPath 三选一
     */
    private String url;

    /**
     * 云机里的目标文件路径，必须以 /sdcard/ 开头，形如 /sdcard/Download/demo.bin
     */
    private String destination;
}

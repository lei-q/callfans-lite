package cn.callfans.admin.social.controller.device.req;

import cn.callfans.commons.core.domain.BaseEntity;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;

/**
 * 云机截图入相册-入参。
 * <p>
 * 云平台只认云机编号，这里对外统一用我们自己的设备编号
 * （{@code mobile_device.id}），后端再换算成云机编号提交给平台。
 *
 * @author everyBody
 */
@EqualsAndHashCode(callSuper = true)
@Data
public class CloudPhoneAlbumScreenshotReq extends BaseEntity {

    /**
     * 设备编号集合（mobile_device.id），只能是云机，单次最多 100 台
     */
    @NotEmpty(message = "设备编号集合不可为空")
    private List<String> deviceIds;

    /**
     * 云机里的相册目录，缺省 {@code /sdcard/DCIM/Camera}；必须位于 /sdcard/ 下
     */
    private String directory;

    /**
     * 脚本执行时长上限（毫秒），1～600000，缺省 60000
     */
    private Integer timeoutMs;
}

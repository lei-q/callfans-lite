package cn.callfans.admin.social.controller.device.req;

import cn.callfans.commons.core.domain.BaseEntity;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;

/**
 * 云机删除文件-入参。
 * <p>
 * 只能删云机里的普通文件（完整文件路径，不能是目录），
 * 文件不存在视为已删除。
 *
 * @author everyBody
 */
@EqualsAndHashCode(callSuper = true)
@Data
public class CloudPhoneFileDeleteReq extends BaseEntity {

    /**
     * 设备编号集合（mobile_device.id），只能是云机，单次最多 100 台
     */
    @NotEmpty(message = "设备编号集合不可为空")
    private List<String> deviceIds;

    /**
     * 要删除的文件路径集合，必须是 /sdcard/ 下的完整文件路径，单次最多 100 个
     */
    @NotEmpty(message = "要删除的文件路径集合不可为空")
    private List<String> destinations;
}

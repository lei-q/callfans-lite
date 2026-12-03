package cn.callfans.admin.social.controller.device.req;

import cn.callfans.commons.core.domain.BaseEntity;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;

/**
 * 云机执行脚本-入参。
 * <p>
 * 云平台只认云机编号，这里对外统一用我们自己的设备编号
 * （{@code mobile_device.id}），后端再换算成云机编号提交给平台。
 *
 * @author everyBody
 */
@EqualsAndHashCode(callSuper = true)
@Data
public class CloudPhoneScriptReq extends BaseEntity {

    /**
     * 设备编号集合（mobile_device.id），只能是云机，单次最多 100 台
     */
    @NotEmpty(message = "设备编号集合不可为空")
    private List<String> deviceIds;

    /**
     * 脚本内容，非空 UTF-8 文本，最大 65536 字节，不能包含 NUL 字符
     */
    @NotBlank(message = "脚本内容不可为空")
    private String script;

    /**
     * 脚本执行时长上限（毫秒），1～600000，缺省 60000；
     * 平台从脚本启动时计时，到时限强制终止脚本进程组（退出码 137）
     */
    private Integer timeoutMs;
}

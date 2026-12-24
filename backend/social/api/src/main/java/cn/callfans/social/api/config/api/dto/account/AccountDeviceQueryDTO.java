package cn.callfans.social.api.config.api.dto.account;

import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 按设备查询绑定账号的请求（登录任务回填）。

 * <p>
 * 前端投屏矩阵「执行任务」弹窗需要按所选设备回填账号/密码/2FA 密钥，入参是设备 ID 列表 + 应用 ID。
 * {@code deviceIds} 与 {@code appId} 兼容 number / string 两种 JSON 形态（Jackson 会把数字转成字符串）。
 *
 * @author lay
 */
@Data
public class AccountDeviceQueryDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 设备 ID 列表（对应 {@code social_account.device_id}），至少 1 个，最多 200 个（由接口校验）
     */
    private List<String> deviceIds;

    /**
     * 应用 ID（对应 {@code social_account.app_id}）
     */
    private String appId;
}

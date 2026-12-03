package cn.callfans.social.api.config.api.dto.feishu;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 飞书授权会话状态。
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class FeishuAuthStatusVO {

    /**
     * 状态：PENDING 待授权 / AUTHORIZED 已授权 / EXPIRED 已过期 / FAILED 失败
     */
    private String status;

    /**
     * 飞书用户名（授权成功后回填）
     */
    private String userName;

    /**
     * 失败原因（status=FAILED 时返回）
     */
    private String message;
}

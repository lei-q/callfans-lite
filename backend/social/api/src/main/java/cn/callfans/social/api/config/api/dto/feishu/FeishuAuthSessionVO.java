package cn.callfans.social.api.config.api.dto.feishu;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 飞书授权会话信息。
 * <p>
 * 前端拿到 {@link #authUrl} 后生成二维码，用户使用飞书 App 扫码完成授权；
 * {@link #state} 同时作为后续导出接口的 sessionId。
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class FeishuAuthSessionVO {

    /**
     * 授权会话标识（随机串），绑定当前登录用户
     */
    private String state;

    /**
     * 飞书授权页地址，前端据此生成二维码
     */
    private String authUrl;

    /**
     * 授权会话过期时间（毫秒时间戳），前端用于倒计时
     */
    private Long expireAt;

    /**
     * 是否已授权：true 时无需扫码，可直接导出（短时间内授权过会复用令牌）
     */
    private Boolean authorized;

    /**
     * 已授权时的飞书用户名
     */
    private String userName;
}

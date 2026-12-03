package cn.callfans.social.api.config.api.service.feishu;

import cn.callfans.social.api.config.api.dto.feishu.FeishuAuthSessionVO;
import cn.callfans.social.api.config.api.dto.feishu.FeishuAuthStatusVO;

/**
 * 飞书用户授权服务。
 */
public interface FeishuAuthService {

    /**
     * 创建授权会话，返回二维码内容地址
     *
     * @param userId      当前登录用户 id
     * @param redirectUri OAuth 回调地址
     * @param clientId    浏览器维度标识，用于隔离同一账号在不同终端的免扫码缓存
     * @return 授权会话信息
     */
    FeishuAuthSessionVO createSession(Long userId, String redirectUri, String clientId);

    /**
     * 解除用户维度的飞书授权缓存，下次导出需重新扫码（切换飞书账号）
     *
     * @param userId   当前登录用户 id
     * @param clientId 浏览器维度标识
     */
    void clearUserToken(Long userId, String clientId);

    /**
     * 获取当前授权飞书用户的 open_id。
     * <p>
     * 用于按飞书账号复用同一个多维表格；缓存缺失时实时查询并回写。
     *
     * @param sessionId 授权会话标识
     * @param userId    当前登录用户 id
     * @return 飞书 open_id，获取失败时返回 null
     */
    String getAuthorizedOpenId(String sessionId, Long userId);

    /**
     * 查询授权会话状态，供前端轮询
     *
     * @param state  授权会话标识
     * @param userId 当前登录用户 id（必须与会话绑定用户一致）
     * @return 授权状态
     */
    FeishuAuthStatusVO getSessionStatus(String state, Long userId);

    /**
     * 处理飞书授权回调：用授权码换取 user_access_token 并落缓存
     *
     * @param state 授权会话标识
     * @param code  飞书返回的授权码
     * @param error 飞书返回的错误标识（用户拒绝授权等）
     */
    void handleCallback(String state, String code, String error);

    /**
     * 获取有效的 user_access_token，临近过期时自动刷新
     *
     * @param sessionId 授权会话标识
     * @param userId    当前登录用户 id（必须与会话绑定用户一致）
     * @return user_access_token
     */
    String getAccessToken(String sessionId, Long userId);

    /**
     * 强制刷新 user_access_token（接口返回 token 失效时调用）
     *
     * @param sessionId 授权会话标识
     * @param userId    当前登录用户 id
     * @return 新的 user_access_token
     */
    String refreshAccessToken(String sessionId, Long userId);
}

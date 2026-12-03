package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * ADB 认证信息（OpenAPI schema: AdbCredentials）。
 * <p>
 * 不重置已有 A/B；password 仅在本次成功创建或重签时返回，幂等重试为 null。
 * 平台只保存密码摘要，不写入命令、日志或浏览器持久化存储。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudAdbCredentials {

    /**
     * ADB 会话 ID，必填；1～9223372036854775807 的正整数十进制字符串，
     * 不接受 JSON 数字、前导零、符号或空白
     */
    private String id;

    /**
     * 会话状态：0 待连接、1 连接中（含重连等待）、2 中断、3 取消
     */
    private Integer status;

    /**
     * SSH 会话用户名；用户名本身不能完成认证
     */
    private String username;

    /**
     * 256 bit 会话随机密码，仅本次成功创建或重签返回，幂等重试为 null；
     * 通过原生 SSH 提示输入
     */
    private String password;

    /**
     * 首次连接截止，RFC 3339 格式；成功首连后的重连不受此期限限制，无值时为 null
     */
    private String connectExpiresAt;

    /**
     * 当前 B 截止，RFC 3339 格式；无值时为 null
     */
    private String channelExpiresAt;

    /**
     * 绝对截止，RFC 3339 格式；无值时为 null
     */
    private String hardExpiresAt;

    /**
     * 本次是否新签发认证凭据
     */
    private Boolean created;

    /**
     * 当前 Region 的 SSH 网关及服务器公钥
     */
    private CloudAdbGateway gateway;
}

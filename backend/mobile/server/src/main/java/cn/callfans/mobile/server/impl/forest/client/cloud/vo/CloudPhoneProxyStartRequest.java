package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 云机启动代理请求（OpenAPI schema: PhoneProxyStartRequest）。
 * <p>
 * 设置代理后会重启云机并验证代理恢复，无论 followProxyIp 取值如何都会重启云机。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudPhoneProxyStartRequest {

    /**
     * 云机编号列表；各编号去除首尾空白后不得重复
     */
    private List<String> phoneCodes;

    /**
     * 代理配置：协议必选，用户名与密码必须同时提供或同时为空
     */
    private CloudProxyConfiguration proxy;

    /**
     * 是否根据代理出口 IP 设置设备的定位、时区、语言和 SIM 信息。
     * <p>
     * 平台的启动代理接口要求为 {@code true}（按代理出口 IP 重设地域信息是代理生效的前提），
     * 所以这里固定默认 true，并用 {@code @Builder.Default} 保证走 builder 时默认值不会被丢掉
     * （{@code @Builder} 不会沿用字段初始值，不加这个注解时该字段会是 null）。
     */
    @Builder.Default
    private Boolean followProxyIp = true;

    /**
     * 代理路由策略；省略或传空数组表示清除此前名单并使用全量代理
     */
    private CloudProxyRoutingPolicy routingPolicy;
}

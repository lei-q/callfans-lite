package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import cn.hutool.core.util.StrUtil;
import lombok.Data;
import lombok.ToString;

import java.util.Map;

/**
 * 云机 ADB 会话的连接信息。
 * <p>
 * 对应平台 {@code task/info} 里 34001 任务的 {@code result.connection}：
 * SSH 网关地址、会话用户名与一次性密码，外加控制台那套现成的连接命令
 * （{@code adbConnect} / {@code adbDisconnect} / {@code closeTunnel}）。
 * <p>
 * 平台在线文档没有逐字段列死这里的键名，所以取值时按候选名依次找，
 * 认不出来时把原始结构打进日志（密码先抹掉），方便按实际返回修正。
 *
 * @author everyBody
 */
@Data
public class CloudAdbConnection {

    /**
     * SSH 网关主机
     */
    private String host;

    /**
     * SSH 网关端口
     */
    private Integer port;

    /**
     * SSH 用户名
     */
    private String username;

    /**
     * 会话密码
     * <p>
     * 一次性密码，不参与 toString —— 免得谁打印这个对象就把密码带进日志了。
     */
    @ToString.Exclude
    private String password;

    /**
     * 网关服务器公钥（写入 known_hosts 用，不是认证密码）
     */
    private String hostKey;

    /**
     * 平台给的完整 SSH 目标，形如 {@code user@host}
     */
    private String sshTarget;

    /**
     * 平台给的连接命令
     */
    private String adbConnect;

    /**
     * 平台给的断开命令
     */
    private String adbDisconnect;

    /**
     * 平台给的关闭隧道命令
     */
    private String closeTunnel;

    /**
     * 从平台返回的连接信息里解析连接参数。
     *
     * @param connection 平台返回的 connection 结构
     * @return 解析结果；结构为空时返回 null
     */
    public static CloudAdbConnection from(Map<String, Object> connection) {
        if (connection == null || connection.isEmpty()) {
            return null;
        }
        // 文档里的会话信息把网关放在嵌套对象 gateway:{host,port,hostKey} 里（task/info 的 result.connection 结构同它），
        // 这里先摊平成顶层键再解析；顶层已有同名键时以顶层为准
        Object gw = connection.get("gateway");
        if (gw instanceof Map<?, ?> gwMap) {
            Map<String, Object> flat = new java.util.HashMap<>(connection);
            for (String k : new String[]{"host", "port", "hostKey"}) {
                if (flat.get(k) == null && gwMap.get(k) != null) {
                    flat.put(k, gwMap.get(k));
                }
            }
            connection = flat;
        }
        CloudAdbConnection result = new CloudAdbConnection();
        result.setHost(text(connection, "host", "sshHost", "gatewayHost", "server", "serverHost"));
        result.setPort(integer(connection, "port", "sshPort", "gatewayPort"));
        result.setUsername(text(connection, "username", "user", "sshUser", "sshUsername"));
        result.setPassword(text(connection, "password", "sshPassword", "sessionPassword"));
        result.setHostKey(text(connection, "hostKey", "publicKey", "serverPublicKey", "sshHostKey"));
        result.setSshTarget(text(connection, "sshTarget", "target", "sshCommand", "sshAddress"));
        result.setAdbConnect(text(connection, "adbConnect"));
        result.setAdbDisconnect(text(connection, "adbDisconnect"));
        result.setCloseTunnel(text(connection, "closeTunnel"));
        // 平台有时把「用户名@主机:端口」拼成一个字段给出，这时拆出来补齐
        if (StrUtil.isNotBlank(result.getSshTarget())) {
            String target = result.getSshTarget();
            int at = target.indexOf('@');
            if (at > 0 && StrUtil.isBlank(result.getUsername())) {
                result.setUsername(target.substring(0, at));
            }
            String hostAndPort = at > 0 ? target.substring(at + 1) : target;
            int colon = hostAndPort.lastIndexOf(':');
            if (colon > 0) {
                if (StrUtil.isBlank(result.getHost())) {
                    result.setHost(hostAndPort.substring(0, colon));
                }
                if (result.getPort() == null) {
                    result.setPort(integer(hostAndPort.substring(colon + 1), "port"));
                }
            } else if (StrUtil.isBlank(result.getHost())) {
                result.setHost(hostAndPort);
            }
        }
        return result;
    }

    /**
     * 连接信息是否够用来建 SSH 隧道
     */
    public boolean usable() {
        return StrUtil.isNotBlank(host) && port != null
                && StrUtil.isNotBlank(username) && StrUtil.isNotBlank(password);
    }

    /**
     * 按候选名依次取文本值
     */
    private static String text(Map<String, Object> map, String... keys) {
        for (String key : keys) {
            Object value = map.get(key);
            if (value != null && StrUtil.isNotBlank(String.valueOf(value))) {
                return String.valueOf(value);
            }
        }
        return null;
    }

    /**
     * 按候选名依次取整数值
     */
    private static Integer integer(Map<String, Object> map, String... keys) {
        for (String key : keys) {
            Object value = map.get(key);
            if (value == null) {
                continue;
            }
            if (value instanceof Number number) {
                return number.intValue();
            }
            try {
                return Integer.valueOf(String.valueOf(value).trim());
            } catch (NumberFormatException ignored) {
                // 不是数字就换下一个候选名
            }
        }
        return null;
    }

    /**
     * 把字符串转成整数，失败返回 null
     */
    private static Integer integer(String value, String key) {
        try {
            return Integer.valueOf(value.trim());
        } catch (Exception e) {
            return null;
        }
    }
}

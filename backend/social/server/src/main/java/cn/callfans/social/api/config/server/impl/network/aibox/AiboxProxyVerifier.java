package cn.callfans.social.api.config.server.impl.network.aibox;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * AIBOX_L02 代理生效校验器。
 * <p>
 * 背景：AIBOX_L02 走 {@code adb shell dg config -r proxy ...} 下发代理。{@code dg} 的命令行有一个坑：
 * 参数不认识、模块没命中时同样打印 {@code Success} 且退出码为 0（实测 {@code dg config -h}
 * 返回 {@code Success / no module updated}）。因此「退出码 0」不能作为下发成功的依据。
 * <p>
 * 本校验器只读、无副作用，判定分三层：
 * <ol>
 *   <li><b>配置层</b>：{@code dg dump proxy} 回读的 host / port / protocol / auth 与下发值一致；</li>
 *   <li><b>运行层</b>：{@code status == 1}（RUNNING），且引擎重启过（{@code startTime} 变化）；</li>
 *   <li><b>出口层</b>：设备侧 curl 取真实出口 IP，与「下发前出口」「平台经代理测得的预期出口」比对。</li>
 * </ol>
 * 配置层和运行层证明"配置进去了、引擎在跑"，出口层才能证明"流量真的从代理出去了"。
 * <p>
 * 判定规则按优先级逐条短路，详见 {@link #judge}。
 *
 * @author callfans
 */
@Slf4j
@Component
public class AiboxProxyVerifier {

    /** dg dump proxy 单次执行超时（毫秒） */
    @Value("${proxy.aibox.verify.dump-timeout-ms:6000}")
    private long dumpTimeoutMs;

    /** 设备侧 curl 取出口 IP 的进程预算（毫秒）。curl 自身 --max-time 会比它小，避免两者竞速把输出吃掉 */
    @Value("${proxy.aibox.verify.curl-timeout-ms:8000}")
    private long curlTimeoutMs;

    /**
     * 出口 IP 取不到时是否判失败。
     * <p>
     * 默认 false：取不到只判 PASS_WARN（配置和引擎都对，只是出口未验证），避免检测手段本身
     * 不可靠时把正常下发全部拦死。配上可靠的出口探测通道后应置为 true，让它成为硬判据。
     */
    @Value("${proxy.aibox.verify.egress-required:false}")
    private boolean egressRequired;

    /** 是否启用出口层校验。关闭后只做配置层 + 运行层 */
    @Value("${proxy.aibox.verify.egress-enabled:true}")
    private boolean egressEnabled;

    /**
     * 出口 IP 回显地址。
     * <p>
     * 默认 ipinfo.io/json：返回 {@code {"ip":"x.x.x.x",...}}，与平台侧 {@code PROXY_TEST_URL} 同口径，
     * 便于把「平台经代理测得的出口」和「设备实际出口」直接对比。
     */
    @Value("${proxy.aibox.verify.exit-ip-url:http://ipinfo.io/json}")
    private String exitIpUrl;

    /** 校验结论 */
    public enum Status {
        /** 全部通过，且出口与预期一致 */
        PASS,
        /** 通过，但出口与预期不符（出口池轮换等），需留证据 */
        PASS_WARN,
        /** 明确失败 */
        FAIL,
        /**
         * 未确认：缺少判定所需的基线，无法给出结论。
         * <p>
         * 是否放行由调用方按 {@code egress-required} 决定，默认按 PASS_WARN 放行并显式标注未验证，
         * 绝不静默伪装成已验证通过。
         */
        UNKNOWN
    }

    /**
     * 一次 {@code dg dump proxy} 的快照。
     * <p>
     * 注意：{@code pass} 是 dg 存的哈希（32 位 hex），不是明文密码，因此只能做「非空」断言，
     * 不能与下发的明文做等值比对。日志中禁止输出该字段。
     */
    @Data
    public static class Snapshot {
        private String protocol;
        private String host;
        private Integer port;
        private String auth;
        private String pass;
        private Integer status;
        private String statusPretty;
        private Long startTime;
        private Integer errorTimes;
    }

    /**
     * 下发前基线：配置快照 + 当时的出口 IP。
     * <p>
     * 两个都是必需的：快照里的 {@code startTime} 用于判断引擎有没有重新加载，
     * 出口 IP 用于判断出口有没有真的切换。缺任一项都无法判定"假成功"。
     */
    @Data
    public static class Baseline {
        private Snapshot snapshot;
        private String exitIp;
    }

    /** 校验结果 */
    @Data
    public static class Result {
        private Status status;
        /** 判定说明，失败时直接透出给前端/日志 */
        private String reason;
        private Snapshot before;
        private Snapshot after;
        /** 下发前采样的设备出口 IP */
        private String beforeExitIp;
        /** 下发后采样的设备出口 IP */
        private String exitIp;

        public boolean isPass() {
            return status == Status.PASS || status == Status.PASS_WARN;
        }
    }

    /**
     * 采样设备当前状态（dump + 出口 IP），供下发前调用。
     * <p>
     * 下发前必须先采一次：{@code startTime} 的「是否变化」是判断引擎有没有重新加载的唯一依据，
     * 「下发前出口 IP」是判断出口有没有真的切换的唯一依据。两者都依赖下发前的基线。
     *
     * @param deviceIp 设备 IP
     * @return 基线；dump 失败时 snapshot 为 null，出口取不到时 exitIp 为 null
     */
    public Baseline sampleBefore(String deviceIp) {
        Baseline baseline = new Baseline();
        baseline.setSnapshot(dump(deviceIp));
        baseline.setExitIp(egressEnabled ? probeExitIp(deviceIp, 1) : null);
        return baseline;
    }

    /**
     * 下发后校验代理是否真正生效。
     *
     * @param deviceIp          设备 IP
     * @param expectProtocol    下发协议（如 socks5）
     * @param expectHost        下发代理地址
     * @param expectPort        下发代理端口
     * @param expectUser        下发鉴权用户名（可为空）
     * @param expectPass        下发鉴权密码（可为空）
     * @param before            下发前快照（可为 null）
     * @param beforeExitIp      下发前出口 IP（可为 null）
     * @param expectProxyExitIp 平台经该代理测得的出口 IP（可为 null）
     * @return 校验结果
     */
    public Result verify(String deviceIp, String expectProtocol, String expectHost, int expectPort,
                         String expectUser, String expectPass,
                         Snapshot before, String beforeExitIp, String expectProxyExitIp) {
        Result result = new Result();
        result.setBefore(before);
        result.setBeforeExitIp(beforeExitIp);

        Snapshot after = dump(deviceIp);
        result.setAfter(after);
        if (after == null) {
            result.setStatus(Status.FAIL);
            result.setReason("dg dump proxy 无有效输出，无法确认代理配置是否写入");
            return result;
        }

        // 配置层：字段必须与下发值一致。dg 对不认识的参数静默忽略，这里是最直接的兜底。
        String mismatch = matchConfig(after, expectProtocol, expectHost, expectPort, expectUser, expectPass);
        if (mismatch != null) {
            result.setStatus(Status.FAIL);
            result.setReason("代理配置未生效：" + mismatch);
            return result;
        }

        // 运行层：status=1 才代表引擎在跑
        if (after.getStatus() == null || after.getStatus() != 1) {
            result.setStatus(Status.FAIL);
            result.setReason("代理引擎未运行：status=" + after.getStatus()
                    + (after.getStatusPretty() == null ? "" : "(" + after.getStatusPretty() + ")"));
            return result;
        }

        // 出口层
        if (!egressEnabled) {
            result.setStatus(Status.PASS_WARN);
            result.setReason("配置与引擎状态校验通过，出口校验已关闭");
            return result;
        }

        String exitIp = probeExitIp(deviceIp);
        result.setExitIp(exitIp);
        if (exitIp == null) {
            // 平台侧经同一代理也测不通 → 代理本身是死的。
            // 这是最危险的一种"假成功"：设备配置全对、引擎 RUNNING，但代理根本没出口。
            if (expectProxyExitIp == null) {
                result.setStatus(Status.FAIL);
                result.setReason("代理不可用：平台与设备两侧都无法经该代理访问外网"
                        + "（设备配置已写入且引擎 RUNNING，但代理没有出口流量）。请在代理池测试该代理后再启用");
                return result;
            }
            if (egressRequired) {
                result.setStatus(Status.FAIL);
                result.setReason("设备侧取不到出口 IP，无法确认流量是否真的走代理（egress-required=true）");
            } else {
                // 代理在平台侧是通的，只是设备侧拿不到证据（典型原因：shell 未纳入透明代理）。
                // 按"未验证"放行并显式标注，不能伪装成"已验证通过"。
                result.setStatus(Status.PASS_WARN);
                result.setReason("代理可用（平台侧出口 " + expectProxyExitIp + "），但设备侧取不到出口 IP，"
                        + "出口未验证（详见 AIBOX 出口 IP 获取失败 日志）");
            }
            return result;
        }

        return applyEgressPolicy(judge(result, before, after, beforeExitIp, exitIp, expectProxyExitIp));
    }

    /**
     * 校验代理是否已经停用。
     * <p>
     * 停用生效的判据是「不再指向被解绑的那个代理」：dg 的停用姿势是把 proxy 指到一个黑洞地址，
     * {@code status} 仍然是 1，所以不能拿 status 判断。只要 host:port 已经不是原来那组，
     * 就说明这次停用确实写进去了。
     *
     * @param deviceIp   设备 IP
     * @param staleHost  期望消失的代理地址
     * @param stalePort  期望消失的代理端口
     * @return 校验结果
     */
    public Result verifyDisabled(String deviceIp, String staleHost, Integer stalePort) {
        Result result = new Result();
        Snapshot after = dump(deviceIp);
        result.setAfter(after);
        if (after == null) {
            result.setStatus(Status.UNKNOWN);
            result.setReason("dg dump proxy 无有效输出，无法确认代理是否已停用");
            return result;
        }
        boolean stillOn = staleHost != null && staleHost.equals(after.getHost())
                && (stalePort == null || stalePort.equals(after.getPort()));
        if (stillOn) {
            result.setStatus(Status.FAIL);
            result.setReason("代理仍指向 " + after.getHost() + ":" + after.getPort()
                    + "（status=" + after.getStatus() + "），停用未生效");
            return result;
        }
        result.setStatus(Status.PASS);
        result.setReason("代理已不再指向 " + staleHost + ":" + stalePort
                + "（当前 host=" + after.getHost() + ", port=" + after.getPort()
                + ", status=" + after.getStatus() + "）");
        return result;
    }

    /**
     * 按 {@code egress-required} 收敛 UNKNOWN 的处置方式。
     * <p>
     * 默认放行为 PASS_WARN 并在原因前加「未验证」，让它在前端和日志里一眼可辨；
     * 打开 egress-required 后 UNKNOWN 保持不放行，作为硬判据使用。
     *
     * @param result 判定结果
     * @return 收敛后的结果
     */
    private Result applyEgressPolicy(Result result) {
        if (result.getStatus() == Status.UNKNOWN && !egressRequired) {
            result.setStatus(Status.PASS_WARN);
            result.setReason("未验证：" + result.getReason());
        }
        return result;
    }

    /**
     * 出口层判定。
     * <p>
     * 顺序很重要：先看是否命中预期出口（最有力），再看出口是否「变了」，最后才判「没变 = 失败」。
     * 只看「是否等于预期」会把出口池轮换误判成失败；只看「是否变了」会把「换成了另一个错误的代理」漏过去。
     *
     * @param result            结果对象
     * @param before            下发前快照
     * @param after             下发后快照
     * @param beforeExitIp      下发前出口 IP
     * @param exitIp            下发后出口 IP
     * @param expectProxyExitIp 预期出口 IP
     * @return 结果对象
     */
    private Result judge(Result result, Snapshot before, Snapshot after,
                         String beforeExitIp, String exitIp, String expectProxyExitIp) {
        if (expectProxyExitIp != null && expectProxyExitIp.equals(exitIp)) {
            result.setStatus(Status.PASS);
            result.setReason("代理已生效，出口 IP=" + exitIp + " 与预期一致");
            return result;
        }

        boolean changed = beforeExitIp != null && !beforeExitIp.equals(exitIp);
        if (changed) {
            result.setStatus(Status.PASS_WARN);
            result.setReason("代理已生效，出口 IP 由 " + beforeExitIp + " 变为 " + exitIp
                    + (expectProxyExitIp == null ? "（未取到预期出口，无法比对）"
                    : "，与预期 " + expectProxyExitIp + " 不一致（可能是出口池轮换）"));
            return result;
        }

        if (beforeExitIp != null) {
            // 出口没变。要区分两种完全不同的情况：
            //  a) 下发前跑的就是同一个代理 → 出口理所当然不变，这是重复启用的正常结果
            //  b) 下发前没代理或跑的是别的代理 → 出口不变说明新配置根本没生效
            boolean sameProxyAlreadyRunning = isSameProxy(before, after);
            boolean engineRestarted = before != null
                    && !Objects.equals(before.getStartTime(), after.getStartTime());
            if (sameProxyAlreadyRunning && engineRestarted) {
                result.setStatus(Status.PASS_WARN);
                result.setReason("重复下发同一代理，引擎已重载，出口 IP 保持 " + exitIp + " 属预期");
                return result;
            }
            String reloadHint = engineRestarted ? ""
                    : "；代理引擎启动时间未变化（startTime=" + after.getStartTime()
                    + "），判断 dg 只写入了配置而没有重新加载引擎";
            result.setStatus(Status.FAIL);
            result.setReason("代理未生效：出口 IP 仍为 " + exitIp + "，与下发前一致" + reloadHint);
            return result;
        }

        // 没有下发前基线，无法判断出口是否切换，只能按未确认处理
        result.setStatus(Status.UNKNOWN);
        result.setReason("缺少下发前出口 IP 基线，无法判断出口是否已切换（当前出口 " + exitIp + "）");
        return result;
    }

    /**
     * 判断下发前后跑的是不是同一个代理。
     * <p>
     * 用于区分「重复启用同一代理，出口不变属正常」和「新代理没生效，出口不变是失败」。
     *
     * @param before 下发前快照
     * @param after  下发后快照
     * @return 同一代理且下发前就在运行返回 true
     */
    private boolean isSameProxy(Snapshot before, Snapshot after) {
        if (before == null || after == null) {
            return false;
        }
        if (before.getStatus() == null || before.getStatus() != 1) {
            return false;
        }
        return Objects.equals(before.getHost(), after.getHost())
                && Objects.equals(before.getPort(), after.getPort())
                && before.getProtocol() != null
                && before.getProtocol().equalsIgnoreCase(after.getProtocol());
    }

    /**
     * 比对 dump 出的配置与本次下发值。
     *
     * @return 不一致说明；一致返回 null
     */
    private String matchConfig(Snapshot snapshot, String expectProtocol, String expectHost,
                               int expectPort, String expectUser, String expectPass) {
        if (expectProtocol != null && !expectProtocol.equalsIgnoreCase(snapshot.getProtocol())) {
            return "protocol 为 " + snapshot.getProtocol() + "，期望 " + expectProtocol;
        }
        if (expectHost != null && !expectHost.equals(snapshot.getHost())) {
            return "host 为 " + snapshot.getHost() + "，期望 " + expectHost;
        }
        if (snapshot.getPort() == null || snapshot.getPort() != expectPort) {
            return "port 为 " + snapshot.getPort() + "，期望 " + expectPort;
        }
        // dg 的鉴权用户名字段叫 auth，不是 user。若下发时用了 proxy.user，这里会为空。
        if (expectUser != null && !expectUser.isEmpty()) {
            if (snapshot.getAuth() == null || snapshot.getAuth().isEmpty()) {
                return "auth 为空，期望 " + expectUser + "（检查 dg 参数名是否为 proxy.auth 而非 proxy.user）";
            }
            if (!expectUser.equals(snapshot.getAuth())) {
                return "auth 为 " + snapshot.getAuth() + "，期望 " + expectUser;
            }
        }
        // pass 在 dg 里存的是哈希，无法与明文等值比对，只做非空断言
        if (expectPass != null && !expectPass.isEmpty()
                && (snapshot.getPass() == null || snapshot.getPass().isEmpty())) {
            return "pass 为空，期望非空（配置里没有写入鉴权密码）";
        }
        return null;
    }

    /**
     * 读取设备当前代理运行时状态。
     *
     * @param deviceIp 设备 IP
     * @return 快照；命令失败或输出不可解析时返回 null
     */
    public Snapshot dump(String deviceIp) {
        Exec exec = runAdb(deviceIp, "dg dump proxy", dumpTimeoutMs);
        if (!exec.isSuccess() || exec.getStdout() == null || exec.getStdout().isBlank()) {
            // adb 长连接可能已失效：重连一次再读，避免把"连接掉了"误判成"配置没写进去"
            reconnect(deviceIp);
            exec = runAdb(deviceIp, "dg dump proxy", dumpTimeoutMs);
        }
        if (!exec.isSuccess() || exec.getStdout() == null || exec.getStdout().isBlank()) {
            log.warn("AIBOX 代理校验 dump 失败, deviceIp={}, exit={}, stderr={}",
                    deviceIp, exec.getExitCode(), abbreviate(exec.getStderr()));
            return null;
        }
        return parseDump(deviceIp, exec.getStdout());
    }

    /**
     * 解析 {@code dg dump proxy} 的 JSON 输出。
     *
     * @param deviceIp 设备 IP（仅用于日志）
     * @param stdout   原始输出
     * @return 快照；解析失败返回 null
     */
    private Snapshot parseDump(String deviceIp, String stdout) {
        int begin = stdout.indexOf('{');
        int end = stdout.lastIndexOf('}');
        if (begin < 0 || end <= begin) {
            log.warn("AIBOX 代理校验 dump 输出非 JSON, deviceIp={}, stdout={}", deviceIp, abbreviate(stdout));
            return null;
        }
        try {
            JsonObject root = JsonParser.parseString(stdout.substring(begin, end + 1)).getAsJsonObject();
            JsonObject proxy = root.has("proxy") && root.get("proxy").isJsonObject()
                    ? root.getAsJsonObject("proxy") : root;
            Snapshot snapshot = new Snapshot();
            snapshot.setProtocol(optString(proxy, "protocol"));
            snapshot.setHost(optString(proxy, "host"));
            snapshot.setPort(optInt(proxy, "port"));
            snapshot.setAuth(optString(proxy, "auth"));
            snapshot.setPass(optString(proxy, "pass"));
            snapshot.setStatus(optInt(proxy, "status"));
            snapshot.setStartTime(optLong(proxy, "startTime"));
            snapshot.setErrorTimes(optInt(proxy, "errorTimes"));
            snapshot.setStatusPretty(optString(proxy, "statusPretty"));
            // 只输出非敏感字段，pass 一律不落日志
            log.info("AIBOX 代理状态, deviceIp={}, protocol={}, host={}, port={}, auth={}, status={}, startTime={}, errorTimes={}",
                    deviceIp, snapshot.getProtocol(), snapshot.getHost(), snapshot.getPort(),
                    snapshot.getAuth(), snapshot.getStatus(), snapshot.getStartTime(), snapshot.getErrorTimes());
            return snapshot;
        } catch (Exception e) {
            log.warn("AIBOX 代理校验 dump 解析失败, deviceIp={}, error={}", deviceIp, e.getMessage());
            return null;
        }
    }

    /**
     * 从设备侧取真实出口 IP。
     * <p>
     * 只在容器网络栈里发起请求，取到的就是 App 实际看到的出口，这是唯一能证明"流量真的走代理"的证据。
     *
     * @param deviceIp 设备 IP
     * @return 出口 IP；取不到返回 null
     */
    public String probeExitIp(String deviceIp) {
        return probeExitIp(deviceIp, 2);
    }

    /**
     * 从设备侧取真实出口 IP，可指定尝试次数。
     * <p>
     * 下发前采样用 1 次即可：基线取不到只是降级为"未验证"，没必要为它多等一轮退避。
     *
     * @param deviceIp 设备 IP
     * @param attempts 尝试次数
     * @return 出口 IP；取不到返回 null
     */
    private String probeExitIp(String deviceIp, int attempts) {
        // curl 自身的 --max-time 必须明显小于进程预算，否则两者同时到期，
        // 进程被 destroyForcibly 时 stdout 里的 curl 报错就丢了，只剩一句"取不到"。
        int maxSec = (int) Math.max(2, curlTimeoutMs / 1000 - 3);
        String curlCmd = "curl -sS --max-time " + maxSec + " " + exitIpUrl;
        String wgetCmd = "wget -q -T " + maxSec + " -O - " + exitIpUrl;

        String lastExit = "";
        String lastOut = "";
        String lastErr = "";
        for (int attempt = 1; attempt <= Math.max(1, attempts); attempt++) {
            Exec exec = runAdb(deviceIp, curlCmd, curlTimeoutMs);
            String ip = parseExitIp(exec.getStdout());
            if (ip != null) {
                return ip;
            }
            lastExit = "curl exit=" + exec.getExitCode();
            lastOut = exec.getStdout();
            lastErr = exec.getStderr();

            // 127 = 命令不存在才换 wget；其它失败换成 wget 也大概率一样，白等一轮
            if (exec.getExitCode() == 127) {
                Exec fallback = runAdb(deviceIp, wgetCmd, curlTimeoutMs);
                ip = parseExitIp(fallback.getStdout());
                if (ip != null) {
                    return ip;
                }
                lastExit += "，wget exit=" + fallback.getExitCode();
                lastErr = lastErr + " | " + fallback.getStderr();
            }

            if (attempt < attempts) {
                // 代理引擎刚重启时链路可能还没通，给一次退避重试
                try {
                    TimeUnit.MILLISECONDS.sleep(1500);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        log.warn("AIBOX 出口 IP 获取失败, deviceIp={}, {}, stdout={}, stderr={}",
                deviceIp, lastExit, abbreviate(lastOut), abbreviate(lastErr));
        return null;
    }

    /**
     * 从出口 IP 接口的返回体里取 ip 字段。
     *
     * @param stdout 返回体
     * @return IP；解析失败返回 null
     */
    private String parseExitIp(String stdout) {
        if (stdout == null || stdout.isBlank()) {
            return null;
        }
        int begin = stdout.indexOf('{');
        int end = stdout.lastIndexOf('}');
        if (begin >= 0 && end > begin) {
            try {
                JsonObject root = JsonParser.parseString(stdout.substring(begin, end + 1)).getAsJsonObject();
                String ip = optString(root, "ip");
                if (ip != null && !ip.isBlank()) {
                    return ip.trim();
                }
            } catch (Exception ignored) {
                // 落到下面的纯文本兜底
            }
        }
        // 纯文本接口（自建回显）兜底：取最后一行非空内容
        for (String line : stdout.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.matches("\\d{1,3}(\\.\\d{1,3}){3}")) {
                return trimmed;
            }
        }
        return null;
    }

    // ==================== adb 执行 ====================

    /**
     * 重连 adb。adb 的 -s 指定的是已连接设备，连接断掉时所有 shell 命令都会失败，
     * 这会与"配置没写进去"混淆，因此读失败时先重连一次。
     *
     * @param deviceIp 设备 IP
     */
    private void reconnect(String deviceIp) {
        Process process = null;
        try {
            process = new ProcessBuilder("adb", "connect", deviceIp + ":5555")
                    .redirectErrorStream(true).start();
            process.waitFor(8000, TimeUnit.MILLISECONDS);
        } catch (IOException e) {
            log.warn("AIBOX 代理校验 adb 重连异常, deviceIp={}, error={}", deviceIp, e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }

    /**
     * 执行一条 adb shell 命令，分别捕获 stdout / stderr 与退出码。
     * <p>
     * 旧实现只读 stderr 且只看退出码，dg 的真实输出（含 {@code no module updated}）
     * 全在 stdout 里被丢掉了，这正是"假成功"能长期存在的原因。
     *
     * @param deviceIp   设备 IP
     * @param remoteCmd  远端 shell 命令
     * @param timeoutMs  超时毫秒
     * @return 执行结果
     */
    private Exec runAdb(String deviceIp, String remoteCmd, long timeoutMs) {
        String[] command = {"adb", "-s", deviceIp + ":5555", "shell", remoteCmd};
        Process process = null;
        try {
            process = new ProcessBuilder(command).redirectErrorStream(false).start();
            Process finalProcess = process;
            CompletableFuture<String> outFuture = CompletableFuture.supplyAsync(
                    () -> readAll(finalProcess.getInputStream()));
            CompletableFuture<String> errFuture = CompletableFuture.supplyAsync(
                    () -> readAll(finalProcess.getErrorStream()));

            boolean finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS);
            if (!finished) {
                process.destroyForcibly();
                return Exec.of(-1, awaitQuietly(outFuture), "命令超时(" + timeoutMs + "ms): " + remoteCmd);
            }
            return Exec.of(process.exitValue(), awaitQuietly(outFuture), awaitQuietly(errFuture));
        } catch (IOException e) {
            return Exec.of(-1, "", "adb 执行异常: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Exec.of(-1, "", "adb 执行被中断");
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }

    private String readAll(InputStream in) {
        try {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    /**
     * 等读取线程收尾。
     * <p>
     * 进程退出后管道已 EOF，正常情况下一两毫秒内完成；这里给 2s 兜底，
     * 避免用 {@code getNow} 在竞态窗口里把输出读成空串，从而把"配置正常"误判成"读不到配置"。
     *
     * @param future 输出读取任务
     * @return 输出内容
     */
    private String awaitQuietly(CompletableFuture<String> future) {
        try {
            return future.get(2000, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return future.getNow("");
        } catch (Exception e) {
            return future.getNow("");
        }
    }

    private String optString(JsonObject json, String key) {
        if (json == null || !json.has(key) || json.get(key).isJsonNull()) {
            return null;
        }
        try {
            return json.get(key).getAsString();
        } catch (Exception e) {
            return null;
        }
    }

    private Integer optInt(JsonObject json, String key) {
        if (json == null || !json.has(key) || json.get(key).isJsonNull()) {
            return null;
        }
        try {
            return json.get(key).getAsInt();
        } catch (Exception e) {
            return null;
        }
    }

    private Long optLong(JsonObject json, String key) {
        if (json == null || !json.has(key) || json.get(key).isJsonNull()) {
            return null;
        }
        try {
            return json.get(key).getAsLong();
        } catch (Exception e) {
            return null;
        }
    }

    private String abbreviate(String text) {
        if (text == null) {
            return "";
        }
        String single = text.replaceAll("\\R", " ").trim();
        return single.length() <= 300 ? single : single.substring(0, 300) + "...";
    }

    /** adb 执行结果 */
    @Data
    private static class Exec {
        private int exitCode;
        private String stdout;
        private String stderr;

        static Exec of(int exitCode, String stdout, String stderr) {
            Exec exec = new Exec();
            exec.exitCode = exitCode;
            exec.stdout = stdout;
            exec.stderr = stderr;
            return exec;
        }

        boolean isSuccess() {
            return exitCode == 0;
        }
    }
}

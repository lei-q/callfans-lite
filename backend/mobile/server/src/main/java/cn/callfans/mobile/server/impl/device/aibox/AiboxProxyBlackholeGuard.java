package cn.callfans.mobile.server.impl.device.aibox;

import com.gy.android.cmdexec.ExecResult;
import com.gy.android.cmdexec.local.ExecLocal;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.function.Predicate;

/**
 * AIBOX 代理黑洞守卫：设备处于「裸奔」状态时补发黑洞代理。
 * <p>
 * 背景：重置（{@code DATA_AND_IMAGE}）会按镜像重建容器，一键新机链内的
 * {@code STAGE_DG_PROXY} 会执行 {@code dg config -a proxy.enabled=false}。
 * 两种情况都会让设备失去代理配置，流量裸奔。这里负责把设备补回
 * {@code 10.0.0.1:34567} 黑洞，与停用代理的写法保持一致
 * （见 {@code NetworkServiceImpl#disableProxyWithAdb}）。
 * <p>
 * <b>判定依据是 {@code /data/misc/dg/proxy.prop}，不是 {@code dg dump proxy}。</b>
 * 实测（Android 15 / AIBOX_L02）：{@code dg dump proxy} 在代理未运行时只返回
 * {@code {status, statusPretty, impl, compatVpn}}，没有 host/port，无法判定。
 * <p>
 * <b>裸奔 = 文件不存在 或 {@code enabled != true} 或 {@code host} 为空。</b>
 * {@code enabled=false} 时 dg 会保留旧 host/port，只判 host 会把「已关闭」误判成「有代理」。
 * <p>
 * 已是黑洞或正式代理时一律不动：把正式代理覆盖成黑洞会让账号流量裸奔，是封号风险。
 *
 * @author callfans
 */
@Slf4j
@Component
public class AiboxProxyBlackholeGuard {

    /** 黑洞地址，与 NetworkServiceImpl#disableProxyWithAdb 保持一致 */
    public static final String BLACKHOLE_HOST = "10.0.0.1";

    /** 黑洞端口，同上 */
    public static final String BLACKHOLE_PORT = "34567";

    /** dg 代理配置文件路径（真实配置，dg dump 不返回 host/port） */
    private static final String PROXY_PROP_PATH = "/data/misc/dg/proxy.prop";

    /** 下发黑洞代理的命令，与 NetworkServiceImpl#disableProxyWithAdb 完全一致 */
    private static final String APPLY_BLACKHOLE_CMD =
            "dg config -r proxy -a proxy.enabled=true -a proxy.protocol=socks5"
                    + " -a proxy.host=" + BLACKHOLE_HOST
                    + " -a proxy.port=" + BLACKHOLE_PORT;

    /**
     * 停用代理的命令。只翻 {@code enabled}，保留 host/port：
     * 改品牌/型号时 {@code dg mock update} 要联网，黑洞会把网络掐掉。
     */
    private static final String DISABLE_PROXY_CMD = "dg config -a proxy.enabled=false";

    /** adb 命令超时（毫秒）。dg 单次改配置实测 1s 内返回，5s 足够。 */
    private static final long CMD_TIMEOUT_MS = 5_000L;

    private static final ExecLocal EXEC_LOCAL = new ExecLocal();

    /** adb 操作抽象，便于单测注入 */
    public interface Adb {
        /**
         * 读取设备上的代理配置文件。
         *
         * @param deviceIp 设备 IP
         * @return 文件内容；文件不存在或读取失败返回 null
         */
        String readProxyProp(String deviceIp);

        /**
         * 下发黑洞代理。
         *
         * @param deviceIp 设备 IP
         * @return 命令是否执行成功
         */
        boolean applyBlackhole(String deviceIp);

        /**
         * 停用黑洞代理（只把 {@code proxy.enabled} 置 false，保留 host/port）。
         *
         * @param deviceIp 设备 IP
         * @return 命令是否执行成功
         */
        boolean disableBlackhole(String deviceIp);
    }

    private final Adb adb;

    /** adb 可连接探测（重置后等待窗口内使用） */
    private final Predicate<String> adbReachable;

    /** 首次探测前的等待（毫秒） */
    private final long initialDelayMs;

    /** 两次探测之间的间隔（毫秒） */
    private final long retryIntervalMs;

    /** 最大探测次数 */
    private final int maxAttempts;

    /**
     * 生产构造：真实 adb 执行器 + 默认等待参数。
     */
    public AiboxProxyBlackholeGuard() {
        this(new RealAdb());
    }

    /**
     * 单测构造：只注入 adb 抽象，等待参数取默认值。
     *
     * @param adb adb 操作
     */
    AiboxProxyBlackholeGuard(Adb adb) {
        this(adb, AiboxProxyBlackholeGuard::isAdbReachable, 30_000L, 30_000L, 6);
    }

    /**
     * 单测构造：全部参数可注入。
     *
     * @param adb            adb 操作
     * @param adbReachable   adb 可连接探测
     * @param initialDelayMs 首次探测前等待（毫秒）
     * @param retryIntervalMs 探测间隔（毫秒）
     * @param maxAttempts    最大探测次数
     */
    AiboxProxyBlackholeGuard(Adb adb, Predicate<String> adbReachable,
                             long initialDelayMs, long retryIntervalMs, int maxAttempts) {
        this.adb = adb;
        this.adbReachable = adbReachable;
        this.initialDelayMs = initialDelayMs;
        this.retryIntervalMs = retryIntervalMs;
        this.maxAttempts = maxAttempts;
    }

    /**
     * 一键新机链成功后是否应该补发黑洞。
     * <p>
     * 链失败时设备状态不可信（改机可能中途失败），不做任何代理改动。
     *
     * @param chainSuccess 一键新机链是否成功
     * @return 应该补发返回 true
     */
    public static boolean shouldApplyAfterNewDevice(boolean chainSuccess) {
        return chainSuccess;
    }

    /**
     * 设备是否处于裸奔状态（没有可用代理）。
     *
     * @param deviceIp 设备 IP
     * @return 裸奔返回 true
     */
    public boolean isNaked(String deviceIp) {
        String prop = adb.readProxyProp(deviceIp);
        if (prop == null || prop.isBlank()) {
            return true;
        }
        String host = readValue(prop, "host");
        String enabled = readValue(prop, "enabled");
        // enabled 必须显式为 true：一键新机会写 enabled=false 但保留旧 host
        if (!"true".equalsIgnoreCase(enabled)) {
            return true;
        }
        return host == null || host.isBlank();
    }

    /**
     * 设备当前是否已指向黑洞代理。
     *
     * @param deviceIp 设备 IP
     * @return 已是黑洞返回 true
     */
    public boolean isBlackhole(String deviceIp) {
        String prop = adb.readProxyProp(deviceIp);
        if (prop == null || prop.isBlank()) {
            return false;
        }
        if (!"true".equalsIgnoreCase(readValue(prop, "enabled"))) {
            return false;
        }
        return BLACKHOLE_HOST.equals(readValue(prop, "host"))
                && BLACKHOLE_PORT.equals(readValue(prop, "port"));
    }

    /**
     * 临时摘掉黑洞代理，供需要联网的 {@code dg} 操作（如改品牌/型号）使用。
     * <p>
     * <b>只摘黑洞，正式代理一律不碰</b>：把正式代理停用等于让账号流量裸奔，是封号风险。
     * 因此本方法对非黑洞设备零副作用，且返回 false 表示「没有摘」而不是「失败」。
     * <p>
     * 停用后回读确认 {@code enabled=false}：{@code dg} 对不认识的参数同样打印 {@code Success}
     * 且退出码 0，只看退出码会把「什么都没做」判成已摘除，后续改机仍会因网络不通静默失败。
     *
     * @param deviceIp 设备 IP
     * @return 确实摘掉了黑洞返回 true；设备本来不是黑洞返回 false
     */
    public boolean disableBlackhole(String deviceIp) {
        if (!isBlackhole(deviceIp)) {
            return false;
        }
        log.info("[AIBOX黑洞] 临时摘除黑洞代理, deviceIp={}", deviceIp);
        boolean applied = adb.disableBlackhole(deviceIp);
        if (!applied) {
            log.warn("[AIBOX黑洞] 停用黑洞代理命令失败, deviceIp={}", deviceIp);
            return false;
        }
        // 回读：enabled 必须已经翻成 false，host/port 保留无所谓
        String prop = adb.readProxyProp(deviceIp);
        String enabled = readValue(prop, "enabled");
        if ("true".equalsIgnoreCase(enabled)) {
            log.warn("[AIBOX黑洞] 停用后回读仍 enabled=true，判定未摘除, deviceIp={}, proxyProp={}",
                    deviceIp, prop);
            return false;
        }
        return true;
    }

    /**
     * 裸奔时补发黑洞代理，已是黑洞或正式代理时不动。
     * <p>
     * 下发后会回读校验：{@code dg} 对不认识的参数同样打印 Success 且退出码 0，
     * 只看退出码会把「什么都没做」判成成功。
     *
     * @param deviceIp 设备 IP
     * @return 最终设备处于「非裸奔」状态返回 true
     */
    public boolean ensureBlackhole(String deviceIp) {
        if (!isNaked(deviceIp)) {
            log.info("[AIBOX黑洞] 设备已有代理配置（黑洞或正式代理），跳过补发, deviceIp={}", deviceIp);
            return true;
        }
        log.info("[AIBOX黑洞] 设备代理裸奔，补发黑洞代理, deviceIp={}", deviceIp);
        boolean applied = adb.applyBlackhole(deviceIp);
        if (!applied) {
            log.warn("[AIBOX黑洞] 黑洞代理下发命令失败, deviceIp={}", deviceIp);
            return false;
        }
        boolean ok = isBlackhole(deviceIp);
        if (!ok) {
            log.warn("[AIBOX黑洞] 下发后回读不是黑洞，判定失败, deviceIp={}, proxyProp={}",
                    deviceIp, adb.readProxyProp(deviceIp));
        }
        return ok;
    }

    /**
     * 重置后补发黑洞：等设备重启到 adb 可连接再补发。
     * <p>
     * 重置（{@code DATA_AND_IMAGE}）会重建容器并重启，重启时长不可预期，
     * 因此不能固定 sleep，必须轮询探测 adb 端口。
     * <p>
     * 探测始终失败时返回 false 但不抛异常：重置本身已经成功，代理补发是后置动作。
     *
     * @param deviceIp 设备 IP
     * @return 补发成功返回 true
     */
    public boolean ensureBlackholeAfterReset(String deviceIp) {
        log.info("[AIBOX黑洞] 重置后等待 adb 就绪, deviceIp={}, initialDelay={}ms, interval={}ms, maxAttempts={}",
                deviceIp, initialDelayMs, retryIntervalMs, maxAttempts);
        if (initialDelayMs > 0) {
            try {
                Thread.sleep(initialDelayMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                log.warn("[AIBOX黑洞] 等待 adb 就绪被中断, deviceIp={}", deviceIp);
                return false;
            }
        }
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            if (adbReachable.test(deviceIp)) {
                log.info("[AIBOX黑洞] adb 已就绪, deviceIp={}, attempt={}/{}", deviceIp, attempt, maxAttempts);
                return ensureBlackhole(deviceIp);
            }
            log.info("[AIBOX黑洞] adb 尚未就绪, deviceIp={}, attempt={}/{}", deviceIp, attempt, maxAttempts);
            if (attempt < maxAttempts) {
                try {
                    Thread.sleep(retryIntervalMs);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    log.warn("[AIBOX黑洞] 等待 adb 就绪被中断, deviceIp={}", deviceIp);
                    return false;
                }
            }
        }
        log.warn("[AIBOX黑洞] 等待 adb 就绪超时，跳过补发, deviceIp={}, attempts={}", deviceIp, maxAttempts);
        return false;
    }

    /**
     * 从 key=value 文本里取值。
     *
     * @param text 文件内容
     * @param key  键名
     * @return 值；不存在返回 null
     */
    private static String readValue(String text, String key) {
        if (text == null) {
            return null;
        }
        for (String line : text.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            int idx = trimmed.indexOf('=');
            if (idx <= 0) {
                continue;
            }
            if (trimmed.substring(0, idx).trim().equals(key)) {
                return trimmed.substring(idx + 1).trim();
            }
        }
        return null;
    }

    /**
     * 探测设备 adb 端口是否可连。
     *
     * @param deviceIp 设备 IP
     * @return 可连返回 true
     */
    private static boolean isAdbReachable(String deviceIp) {
        try (java.net.Socket socket = new java.net.Socket()) {
            socket.connect(new java.net.InetSocketAddress(deviceIp, 5555), 3_000);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 生产 adb 实现：先 connect 再读文件/下发命令。
     * <p>
     * 重置后容器重建，adb 连接必然失效，每次操作前都要重连（已连接时 connect 幂等）。
     */
    private static class RealAdb implements Adb {

        @Override
        public String readProxyProp(String deviceIp) {
            try {
                connect(deviceIp);
                ExecResult result = EXEC_LOCAL.execCommand(
                        "adb -s " + deviceIp + ":5555 shell cat " + PROXY_PROP_PATH);
                if (result == null || !Boolean.TRUE.equals(result.getStates())) {
                    return null;
                }
                String out = result.getResult();
                // 文件不存在时 adb 仍返回退出码 0，输出形如 "cat: ...: No such file or directory"
                if (out == null || out.isBlank() || out.contains("No such file")) {
                    return null;
                }
                return out;
            } catch (Exception e) {
                log.warn("[AIBOX黑洞] 读取代理配置异常, deviceIp={}: {}", deviceIp, e.getMessage());
                return null;
            }
        }

        @Override
        public boolean applyBlackhole(String deviceIp) {
            return runProxyCmd(deviceIp, APPLY_BLACKHOLE_CMD);
        }

        @Override
        public boolean disableBlackhole(String deviceIp) {
            return runProxyCmd(deviceIp, DISABLE_PROXY_CMD);
        }

        /**
         * 执行一条 {@code dg config} 代理命令并识别假成功。
         *
         * @param deviceIp 设备 IP
         * @param command  完整命令
         * @return 命令执行成功且 dg 确实更新了模块返回 true
         */
        private boolean runProxyCmd(String deviceIp, String command) {
            try {
                connect(deviceIp);
                ExecResult result = EXEC_LOCAL.execCommand(
                        "adb -s " + deviceIp + ":5555 shell " + command);
                if (result == null || !Boolean.TRUE.equals(result.getStates())) {
                    return false;
                }
                String out = result.getResult();
                // dg 的假成功信号：参数不认识时打印 Success 但不改任何模块
                if (out != null && out.contains("no module updated")) {
                    log.warn("[AIBOX黑洞] dg 未更新任何模块, deviceIp={}, out={}", deviceIp, out);
                    return false;
                }
                return true;
            } catch (Exception e) {
                log.warn("[AIBOX黑洞] 执行代理命令异常, deviceIp={}: {}", deviceIp, e.getMessage());
                return false;
            }
        }

        /**
         * 连接设备，忽略失败（后续命令会暴露真实错误）。
         *
         * @param deviceIp 设备 IP
         */
        private void connect(String deviceIp) {
            try {
                EXEC_LOCAL.execCommand("adb connect " + deviceIp + ":5555");
            } catch (Exception e) {
                log.debug("[AIBOX黑洞] adb connect 异常, deviceIp={}: {}", deviceIp, e.getMessage());
            }
        }
    }
}

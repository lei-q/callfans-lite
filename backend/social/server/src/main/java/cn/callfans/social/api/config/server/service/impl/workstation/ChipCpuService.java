package cn.callfans.social.api.config.server.service.impl.workstation;

import cn.callfans.mobile.server.impl.forest.cmdexec.ExecResult;
import cn.callfans.mobile.server.impl.forest.cmdexec.remote.ExecRemote;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 芯片(节点 host)级 CPU 占用率采集服务。
 * <p>数据源:SSH 到 {@code mobile_arm_node.node_address},跑 {@code top -bn1 | grep -m1 'Cpu(s):'},
 * 解析 {@code %Cpu(s): ... NN.N id, ...} 摘要行,CPU 占用率 = {@code 100 - idle}。
 * <p><b>被动触发,无定时器</b>:只在 {@code /page} 装配 chip 时同步调用 {@link #getCpuUsage},
 * 内部 cache 命中即返、未命中则阻塞跑一次 SSH。同一 chipId 30s 内只 SSH 一次。
 * <p>调用方(装配环节)负责并行化 —— 一次性把一页 20 个 chip 的 fetch 撒到 {@link #getExecutor()},
 * 加 2s 总超时,任一 chip SSH 失败就让该字段为 null(前端显示「--」)。
 * <p>用 {@code grep -m1} 而不是固定行号({@code sed -n '3p'}),避免不同 procps 版本
 * top 输出行数差异(老版本第 3 行是 blank / Tasks,导致取不到 CPU 行 → 一直 null)。
 *
 * @author lja
 * @since 2026-09-24
 */
@Slf4j
@Service
public class ChipCpuService {

    /**
     * 远端命令:不固定行号,用 grep 直接抓首条 Cpu(s) 摘要行。
     * 不同 procps 版本 top -bn1 的行数不一样(有些第 3 行是 blank / Tasks),固定 sed -n '3p'
     * 在某些 ARM 盒子上取不到 CPU 行导致 null。
     */
    private static final String TOP_CPU_SUMMARY = "top -bn1 | grep -m1 'Cpu(s):'";

    /**
     * 解析 top 摘要行的 idle 百分比。
     * 兼容两种格式:
     * <ul>
     *   <li>新(现代 procps):{@code %Cpu(s):  5.6 us, 92.3 id, 0.0 wa,...}</li>
     *   <li>旧(老 procps / busybox):{@code Cpu(s):  5.6%us, 92.3%id, 0.0%wa,...}</li>
     * </ul>
     * 用 {@code %?} 兼容数字与 id 之间可选的 {@code %}。
     */
    private static final Pattern IDLE_PATTERN = Pattern.compile("^%?Cpu\\(s\\):.*?([\\d.]+)\\s*%?\\s*id");

    /** 缓存 chipId → CPU 占用率(整数 0-100)。失败不写缓存 */
    private Cache<Long, Integer> cpuCache;

    /**
     * 供 {@code MatrixQueryServiceImpl.assembleChips} 并行拉取用的线程池。
     * <p>package-private —— 同包调用方按页并行触发(fetch-per-chip),本类内部不再异步化。
     */
    ExecutorService executor;

    @PostConstruct
    void init() {
        cpuCache = Caffeine.newBuilder()
                .expireAfterWrite(30, TimeUnit.SECONDS)
                .maximumSize(2000)
                .build();
        // 16 线程:一页矩阵通常 20 chip,够并行;后续翻页同一 chipId 命中 cache
        executor = Executors.newFixedThreadPool(16, r -> {
            Thread t = new Thread(r, "chip-cpu-fetcher");
            t.setDaemon(true);
            return t;
        });
    }

    /**
     * 同步读:命中 → 返值;未命中 → 阻塞跑 SSH 后写 cache 并返值。
     * <p>失败(SSH 异常 / 解析失败 / 凭证缺失)→ 返 {@code null},前端按 null 显示「--」。
     *
     * @param chipId      节点主键(mobile_arm_node.id),缓存 key
     * @param nodeAddress 节点 host IPV4(mobile_arm_node.node_address),SSH 目标(端口固定 22)
     * @param user        SSH 用户(mobile_arm_server.node_user)
     * @param password    SSH 密码(mobile_arm_server.node_passwd)
     */
    public Integer getCpuUsage(Long chipId, String nodeAddress, String user, String password) {
        if (chipId == null || nodeAddress == null || nodeAddress.isBlank()
                || user == null || user.isBlank() || password == null || password.isBlank()) {
            return null;
        }
        Integer cached = cpuCache.getIfPresent(chipId);
        if (cached != null) return cached;
        Integer v = fetchFromHost(nodeAddress, user, password);
        if (v != null) {
            cpuCache.put(chipId, v);
        }
        return v;
    }

    /**
     * 手动失效某 chipId 的缓存(供「数据卡刷新」按钮用,下次 getCpuUsage 会重拉)。
     */
    public void refresh(Long chipId) {
        if (chipId == null || cpuCache == null) return;
        cpuCache.invalidate(chipId);
    }

    /**
     * 同步抓一次 host 的 CPU 占用率。返回 0–100 整数;失败返 {@code null}。
     * <p>独立于 Caffeine —— 可在测试 / 一次性脚本里直接调。
     * <p><b>端口固定 22</b> —— ARM 节点的 SSH 端口都是 22(参考
     * {@link cn.callfans.mobile.server.config.api.ArmBean_3588} 第 134 行的
     * {@code new ExecRemote(nodeIp, user, pass, false)} 写法)。
     * 注意 {@code mobile_arm_server.arm_port} 是 <b>BMC HTTP 管理端口</b>(默认 80),
     * <b>不是</b> SSH 端口,这里不能拿来用。
     */
    Integer fetchFromHost(String nodeAddress, String user, String password) {
        ExecRemote execRemote = null;
        try {
            execRemote = new ExecRemote(nodeAddress, user, password, true);
            ExecResult result = execRemote.exec(TOP_CPU_SUMMARY);
            if (!result.getStates()) {
                log.warn("chip-cpu top 执行失败 host={} result={}", nodeAddress, result.getResult());
                return null;
            }
            return parseIdleLine(nodeAddress, result.getResult());
        } catch (Exception e) {
            log.warn("chip-cpu SSH 异常 host={} err={}", nodeAddress, e.toString());
            return null;
        } finally {
            if (execRemote != null) {
                try {
                    execRemote.allCloseChannel();
                } catch (Exception ignore) {
                    // closeChannel 失败不影响结果
                }
            }
        }
    }

    /**
     * 从 top 输出抽首行 idle(%),转 CPU 占用率(整数 0-100)。
     * <p>输入样例(现代 procps):
     * <pre>
     * %Cpu(s):  5.6 us,  2.1 sy,  0.0 ni, 92.3 id,  0.0 wa,  0.0 hi,  0.0 si,  0.0 st
     * </pre>
     * 老 procps / busybox:
     * <pre>
     * Cpu(s):  5.6%us,  2.1%sy,  0.0%ni, 92.3%id,  0.0%wa,...
     * </pre>
     * 都返回 100 - idle(整数)。
     */
    private static Integer parseIdleLine(String nodeAddress, String line) {
        if (line == null) {
            log.warn("chip-cpu host={} top 输出为空(null)", nodeAddress);
            return null;
        }
        // 取首非空行(grep -m1 已经过滤,但 top 可能前置 ANSI/警告)
        String first = null;
        for (String s : line.split("\\r?\\n")) {
            String t = s.trim();
            if (!t.isEmpty()) {
                first = t;
                break;
            }
        }
        if (first == null) {
            log.warn("chip-cpu host={} top 输出无任何非空行, raw=[{}]", nodeAddress, line);
            return null;
        }
        Matcher m = IDLE_PATTERN.matcher(first);
        if (!m.find()) {
            log.warn("chip-cpu host={} top 行格式不匹配, raw=[{}]", nodeAddress, first);
            return null;
        }
        try {
            double idle = Double.parseDouble(m.group(1));
            double usage = 100.0 - idle;
            if (usage < 0) usage = 0;
            if (usage > 100) usage = 100;
            return (int) Math.round(usage);
        } catch (NumberFormatException nfe) {
            log.warn("chip-cpu host={} idle 解析失败 raw=[{}]", nodeAddress, first);
            return null;
        }
    }

    /** 测试用:清缓存 */
    public void clearForTest() {
        if (cpuCache != null) cpuCache.invalidateAll();
    }
}
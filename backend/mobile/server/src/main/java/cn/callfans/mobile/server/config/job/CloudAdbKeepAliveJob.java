package cn.callfans.mobile.server.config.job;

import cn.callfans.mobile.server.impl.device.cloud.CloudAdbTunnelManager;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudPhoneDeviceService;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudBoardQueryItem;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneQueryItem;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 云机 ADB 隧道保活任务。
 * <p>
 * 平台侧的 ADB 会话有「首次连接截止 / 通道截止 / 绝对截止」三个时间点：
 * 通道进入最后 10% 窗口时如果没有业务活动就会到期，到期后隧道断开、云机 ADB 立刻不可用。
 * 这个任务周期扫描已建立的隧道，临近截止时产生业务活动或重签凭据重建连接，
 * 保证云机的 ADB 通道一直是通的。
 * <p>
 * 同时把平台上正在运行的云机拉一遍，给还没建隧道的补上隧道，
 * 并在日志里留下一条「ADB 可用性校验通过」的记录，用来确认这台云机确实能通过 ADB 使用。
 *
 * @author everyBody
 */
@Slf4j
@Component
public class CloudAdbKeepAliveJob {

    /**
     * 云机运行状态：2 = 运行中
     */
    private static final int PHONE_STATUS_RUNNING = 2;

    @Resource
    private CloudAdbTunnelManager tunnelManager;

    @Resource
    private CloudPhoneDeviceService cloudPhoneDeviceService;

    /**
     * 是否启用云机 ADB 隧道
     */
    @Value("${callfans.cloud.adb.enabled:true}")
    private boolean enabled;

    /**
     * 是否执行云机 ADB 通道保活任务。
     * <p>
     * 这个任务做两件事：给平台上正在运行的云机建立 ADB 通道，以及给已有通道续期保活。
     * <p>
     * **默认关闭**：只有配置文件里显式打开（{@code callfans.cloud.adb.keep-alive-job-enabled=true}）
     * 才执行。多实例部署时，同一批云机的 ADB 通道只能由一个实例维护 ——
     * 两个实例同时保活会互相作废对方的会话，通道每隔一分钟就被对方打断一次。
     * 所以只让「管云机」的那个实例打开这个开关，其它实例一律关掉。
     * <p>
     * 关掉之后本实例完全不碰云机 ADB：不建通道、不续期、不发可用性校验，
     * 平台上的 ADB 并发额度也不会被本实例占用。
     */
    @Value("${callfans.cloud.adb.keep-alive-job-enabled:false}")
    private boolean keepAliveJobEnabled;

    /**
     * 是否自动给运行中的云机建隧道
     */
    @Value("${callfans.cloud.adb.auto-ensure:true}")
    private boolean autoEnsure;

    /**
     * 板卡额度刷新的间隔（毫秒）。
     * <p>
     * 平台的 ADB 并发额度按板卡给，这块板卡上能同时容纳几台云机（开数）就是几份额度。
     * 板卡清单变化不快，缓存一会儿再刷，避免每轮保活都去拉一次板卡列表。
     */
    @Value("${callfans.cloud.adb.board-quota-refresh-interval-ms:600000}")
    private long boardQuotaRefreshIntervalMs;

    /**
     * 上次刷新板卡额度的时间
     */
    private volatile long lastBoardQuotaAt;

    /**
     * 同一台云机同样的建立失败原因，在这个窗口内只打一条 WARN（毫秒）。
     * <p>
     * 保活每 60 秒一轮，通道一直建不起来时（额度满、归属在别的实例、平台拒绝）
     * 每轮都会进一次异常分支；不去重的话这台云机就是每分钟一条一模一样的告警。
     */
    private static final long FAILURE_LOG_INTERVAL_MS = 600_000L;

    /**
     * 每台云机最近一次失败日志的内容与时间，用于去重
     */
    private final Map<String, FailureLogState> lastFailureLog = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * 应用是否已经完全启动。
     * <p>
     * 部署完就建隧道是不行的：这时候 Redis、MySQL、adb 服务都还没就绪，
     * 建出来的会话连不通 ADB，还白占平台的并发额度。
     * 等到 {@code ApplicationReadyEvent} 之后再动手。
     */
    private volatile boolean applicationReady;

    /**
     * 应用完全启动的时间
     */
    private volatile Instant readyAt;

    /**
     * 本实例的错峰偏移（毫秒）。
     * <p>
     * 多实例部署时，几个实例往往是同时起来的，同一秒一起去建会话，
     * 就又变成「一台云机两条会话」。给每个实例一个随机偏移，首轮保活错开一点。
     */
    private volatile long phaseOffsetMs;

    /**
     * 错峰偏移的上限（毫秒）
     */
    @Value("${callfans.cloud.adb.keep-alive-stagger-ms:15000}")
    private long staggerMs = 15000L;

    /**
     * 配置注入完成后再算错峰偏移。
     */
    @PostConstruct
    public void initPhaseOffset() {
        phaseOffsetMs = Math.abs(UUID.randomUUID().getLeastSignificantBits() % Math.max(1L, staggerMs));
    }

    /**
     * 应用完全启动后才开始建隧道。
     */
    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        applicationReady = true;
        readyAt = Instant.now();
        if (!keepAliveJobEnabled) {
            log.info("应用已完全启动，云机 ADB 通道保活任务未开启"
                    + "（callfans.cloud.adb.keep-alive-job-enabled=false），本实例不建立也不维护云机 ADB 通道");
            return;
        }
        log.info("应用已完全启动，开始维护云机 ADB 隧道（首轮错峰 {} 毫秒）", phaseOffsetMs);
    }

    /**
     * 周期刷新云机 ADB 隧道。
     */
    @Scheduled(fixedDelayString = "${callfans.cloud.adb.keep-alive-interval-ms:60000}",
            initialDelayString = "${callfans.cloud.adb.keep-alive-initial-delay-ms:30000}")
    public void keepAlive() {
        // 任务总开关：配置里没打开就整轮不执行（不建通道、不续期、不校验）
        if (!keepAliveJobEnabled) {
            log.debug("云机 ADB 通道保活任务未开启（callfans.cloud.adb.keep-alive-job-enabled=false），本轮不执行");
            return;
        }
        if (!applicationReady) {
            log.debug("应用还没完全启动，本轮不建云机 ADB 隧道");
            return;
        }
        // 首轮错峰：多实例同时启动时不要在同一秒建会话
        if (readyAt != null && System.currentTimeMillis() - readyAt.toEpochMilli() < phaseOffsetMs) {
            return;
        }
        syncCloudPhoneTunnels();
        try {
            tunnelManager.refreshTunnels();
        } catch (Exception e) {
            log.warn("云机 ADB 隧道保活任务异常：{}", e.getMessage());
        }
    }

    /**
     * 给平台上正在运行的云机建立或复用 ADB 隧道。
     * <p>
     * 已经建好且可用的隧道直接复用；建不出来的（额度用满、网关不通等）只记一条告警，
     * 不打断其它云机。
     */
    private void syncCloudPhoneTunnels() {
        if (!enabled || !autoEnsure) {
            return;
        }
        List<CloudPhoneQueryItem> phones;
        try {
            phones = cloudPhoneDeviceService.listAllPhones();
        } catch (Exception e) {
            log.warn("查询云平台云机列表失败，本轮不建立 ADB 隧道：{}", e.getMessage());
            return;
        }
        if (phones == null || phones.isEmpty()) {
            return;
        }
        refreshBoardQuotas();
        // 先把所有运行中云机的平台 IP 挂到本机回环网卡上（macOS 只需要弹一次管理员授权框），
        // 这样隧道可以直接监听平台 IP，本机 adb 里的设备名就是「平台IP:5555」。
        // 对外发布方案（默认）不需要这一步，方法内部会自己跳过。
        List<String> deviceIps = phones.stream()
                .filter(phone -> Integer.valueOf(PHONE_STATUS_RUNNING).equals(phone.getStatus()))
                .map(CloudPhoneQueryItem::getIpAddress)
                .filter(ip -> ip != null && !ip.isBlank())
                .distinct()
                .toList();
        try {
            tunnelManager.ensureLocalAddresses(deviceIps);
        } catch (Exception e) {
            log.warn("把云机平台地址挂到本机回环网卡失败：{}", e.getMessage());
        }
        for (CloudPhoneQueryItem phone : phones) {
            // 只处理运行中的云机
            if (!Integer.valueOf(PHONE_STATUS_RUNNING).equals(phone.getStatus())) {
                continue;
            }
            try {
                // 板卡编码带上：平台的 ADB 并发额度是按板卡给的，要按板卡分组统计
                String address = tunnelManager.ensureTunnel(phone.getPhoneCode(), phone.getIpAddress(),
                        phone.getBoardCode());
                // 把可连接的地址写回设备行，前端和矩阵里直接能看见该用哪个地址连
                tunnelManager.syncConnAddress(phone.getPhoneCode(), address);
                // 每轮都会走到这里，通道没变化就不必刷日志：真正建通道时隧道管理器会打
                // 「建立 ADB 隧道」，这里只留 DEBUG 供排查
                log.debug("云机[{}]（容器 IP {}，板卡 {}） ADB 隧道就绪，本地地址[{}]",
                        phone.getPhoneCode(), phone.getIpAddress(), phone.getBoardCode(), address);
                lastFailureLog.remove(phone.getPhoneCode());
            } catch (Exception e) {
                String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                if (shouldLogFailure(phone.getPhoneCode(), message)) {
                    log.warn("云机[{}]（容器 IP {}，板卡 {}） ADB 隧道建立失败：{}",
                            phone.getPhoneCode(), phone.getIpAddress(), phone.getBoardCode(), message);
                } else {
                    log.debug("云机[{}] ADB 隧道仍建立失败：{}", phone.getPhoneCode(), message);
                }
            }
        }
    }

    /**
     * 刷新各张板卡的 ADB 并发额度。
     * <p>
     * 平台的并发额度按板卡给，这张板卡的开数（能同时容纳几台云机）就是这块板卡的额度，
     * 板卡多的时候额度是每块板卡各算各的，不会互相影响。
     */
    private void refreshBoardQuotas() {
        long now = System.currentTimeMillis();
        if (now - lastBoardQuotaAt < boardQuotaRefreshIntervalMs) {
            return;
        }
        lastBoardQuotaAt = now;
        try {
            List<CloudBoardQueryItem> boards = cloudPhoneDeviceService.listAllBoards();
            if (boards == null || boards.isEmpty()) {
                return;
            }
            Map<String, Integer> quotas = new HashMap<>();
            for (CloudBoardQueryItem board : boards) {
                if (board.getBoardCode() == null || board.getPhoneSpec() == null) {
                    continue;
                }
                Integer phoneCount = board.getPhoneSpec().getPhoneCount();
                if (phoneCount != null && phoneCount > 0) {
                    quotas.put(board.getBoardCode(), phoneCount);
                }
            }
            tunnelManager.updateBoardQuotas(quotas);
            log.info("云机 ADB 并发额度已按板卡刷新，共 [{}] 张板卡", quotas.size());
        } catch (Exception e) {
            log.warn("刷新板卡 ADB 并发额度失败：{}", e.getMessage());
        }
    }

    /**
     * 判断这次失败要不要打 WARN。
     * <p>
     * 同一台云机、同一条失败原因在 {@link #FAILURE_LOG_INTERVAL_MS} 内只打一次，
     * 期间的重试降到 DEBUG；原因变了立即打，恢复后由成功分支清掉记录。
     *
     * @param phoneCode 云机编号
     * @param message   失败原因
     * @return true 表示这次应该打 WARN
     */
    private boolean shouldLogFailure(String phoneCode, String message) {
        long now = System.currentTimeMillis();
        FailureLogState state = lastFailureLog.get(phoneCode);
        if (state != null && message.equals(state.message)
                && now - state.at < FAILURE_LOG_INTERVAL_MS) {
            return false;
        }
        lastFailureLog.put(phoneCode, new FailureLogState(message, now));
        return true;
    }

    /**
     * 失败日志去重状态
     */
    private static final class FailureLogState {

        /**
         * 失败原因
         */
        private final String message;

        /**
         * 上次打日志的时间（毫秒时间戳）
         */
        private final long at;

        private FailureLogState(String message, long at) {
            this.message = message;
            this.at = at;
        }
    }
}

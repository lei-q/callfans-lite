package cn.callfans.mobile.server.impl.device.cloud;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 云机 ADB 隧道的「归属租约」。
 * <p>
 * 同一台云机的 ADB 通道只能由一个实例维护：平台的 ADB 会话是按云机编号算的，
 * 两个实例同时保活同一台云机时，谁先建会话谁就会把对方「正在使用中」的会话作废掉
 * （平台侧一个云机同时只允许一条通道生效），于是双方的隧道每隔一分钟就互相打断一次，
 * ADB 永远连不上，还把板卡的并发额度占满。
 * <p>
 * 这里用 Redis 上一把带过期时间的锁做归属：
 * <ul>
 *     <li>每轮保活都尝试拿锁，拿到的实例负责这台云机的隧道；</li>
 *     <li>锁每轮续期，实例挂掉之后锁自动过期，另一个实例接管；</li>
 *     <li>Redis 不可用时直接放行 —— 协调机制不能反过来把 ADB 弄挂。</li>
 * </ul>
 * 两个实例必须共用同一个 Redis 才能自动选主；不共用的话就只能部署一个实例。
 *
 * @author everyBody
 */
@Slf4j
@Component
public class CloudAdbTunnelOwnership {

    /**
     * 归属锁的键前缀
     */
    private static final String KEY_PREFIX = "callfans:cloud:adb:owner:";

    /**
     * Redis 客户端，可能没有配（此时不做跨实例协调）
     */
    @Autowired(required = false)
    private StringRedisTemplate stringRedisTemplate;

    /**
     * 归属租约的有效期（毫秒）。
     * <p>
     * 要大于保活周期（默认 60 秒），否则实例某轮任务慢一点就会把锁丢掉、两个实例来回抢。
     * 实例正常关闭时租约会被主动归还，这时长只影响「进程被强杀」的情况。
     */
    @Value("${callfans.cloud.adb.owner-lease-ms:120000}")
    private long ownerLeaseMs;

    /**
     * 本实例当前持有租约的云机编号
     */
    private final Set<String> ownedPhones = ConcurrentHashMap.newKeySet();

    /**
     * 「跨实例协调不可用」的告警是不是已经打过。
     * <p>
     * 只打一次，避免保活每轮都刷屏。
     */
    private volatile boolean coordinationWarned;

    /**
     * 本实例的身份，写进锁的值里。
     */
    private final String instanceId = resolveInstanceId();

    /**
     * 尝试成为这台云机的归属实例。
     * <p>
     * 已经是自己的就续期，不是自己的就返回 false（这一轮不碰这台云机的隧道）。
     *
     * @param phoneCode 云机业务编号
     * @return true 表示本实例负责这台云机
     */
    public boolean tryOwn(String phoneCode) {
        if (stringRedisTemplate == null) {
            // 没有 Redis，做不了跨实例协调，放行
            warnCoordinationUnavailable("当前进程没有可用的 Redis 客户端");
            return true;
        }
        String key = KEY_PREFIX + phoneCode;
        try {
            Boolean acquired = stringRedisTemplate.opsForValue()
                    .setIfAbsent(key, instanceId, Duration.ofMillis(Math.max(1000L, ownerLeaseMs)));
            if (Boolean.TRUE.equals(acquired)) {
                ownedPhones.add(phoneCode);
                return true;
            }
            String current = stringRedisTemplate.opsForValue().get(key);
            if (!instanceId.equals(current)) {
                ownedPhones.remove(phoneCode);
                return false;
            }
            // 是自己的，续期；续期失败说明锁刚好被别人拿走，这一轮先让给对方
            boolean renewed = Boolean.TRUE.equals(
                    stringRedisTemplate.expire(key, Duration.ofMillis(Math.max(1000L, ownerLeaseMs))));
            if (renewed) {
                ownedPhones.add(phoneCode);
            } else {
                ownedPhones.remove(phoneCode);
            }
            return renewed;
        } catch (Exception e) {
            // Redis 出问题不能影响 ADB 可用性，放行
            warnCoordinationUnavailable("访问 Redis 失败：" + e.getMessage());
            return true;
        }
    }

    /**
     * 提示跨实例协调没生效（只打一次）。
     * <p>
     * 协调不了的时候，每个实例都会给自己维护的云机建一条 ADB 会话，
     * 一台云机就挂了两条：平台只让一条通道生效，另一条握手永远完不成、
     * 连接过去直接 Connection refused，还白占一条并发额度。
     * 这个告警就是让人第一时间看到「多实例没有共用同一个 Redis」。
     *
     * @param reason 原因
     */
    private void warnCoordinationUnavailable(String reason) {
        if (coordinationWarned) {
            return;
        }
        coordinationWarned = true;
        log.warn("云机 ADB 隧道的跨实例协调不可用（{}），本实例会为每台云机自己建 ADB 会话。"
                        + "同一台云机同时只允许一条通道生效，多实例部署时它们必须共用同一个 Redis，"
                        + "否则一台云机会挂两条会话、并发额度也会被占满",
                reason);
    }

    /**
     * 读出当前持有这台云机归属的实例标识（只用于日志）。
     *
     * @param phoneCode 云机业务编号
     * @return 实例标识，拿不到返回 null
     */
    public String currentOwner(String phoneCode) {
        if (stringRedisTemplate == null) {
            return null;
        }
        try {
            return stringRedisTemplate.opsForValue().get(KEY_PREFIX + phoneCode);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 归还本实例持有的全部归属租约。
     * <p>
     * 应用正常关闭（重启、升级）时调用：租约还回去，另一个实例可以马上接管，
     * 不用干等租约过期 —— 否则重启之后会有一段时间没有可用的 ADB 通道。
     */
    public void releaseAll() {
        if (stringRedisTemplate == null) {
            return;
        }
        for (String phoneCode : ownedPhones) {
            String key = KEY_PREFIX + phoneCode;
            try {
                String owner = stringRedisTemplate.opsForValue().get(key);
                if (instanceId.equals(owner)) {
                    stringRedisTemplate.delete(key);
                    log.info("归还云机[{}]的 ADB 隧道归属租约", phoneCode);
                }
            } catch (Exception e) {
                log.debug("归还云机[{}]的 ADB 隧道归属租约失败：{}", phoneCode, e.getMessage());
            }
        }
        ownedPhones.clear();
    }

    /**
     * 本实例标识
     *
     * @return 实例标识
     */
    public String getInstanceId() {
        return instanceId;
    }

    /**
     * 生成本实例标识：主机名 + 进程号 + 随机串。
     *
     * @return 实例标识
     */
    private static String resolveInstanceId() {
        String host = "unknown-host";
        try {
            host = InetAddress.getLocalHost().getHostName();
        } catch (Exception ignored) {
            // 拿不到主机名就用默认值
        }
        return host + "/" + ProcessHandle.current().pid() + "/" + UUID.randomUUID().toString().substring(0, 8);
    }
}

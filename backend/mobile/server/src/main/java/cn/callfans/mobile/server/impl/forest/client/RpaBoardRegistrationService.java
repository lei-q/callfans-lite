package cn.callfans.mobile.server.impl.forest.client;

import cn.callfans.mobile.api.entities.ArmNodes;
import cn.callfans.mobile.api.service.arm.IArmNodesService;
import cn.callfans.social.api.config.api.dto.forest.body.CloudBoardBody;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 板卡注册（RPA {@code /robots/board/}）的按需推送服务。
 * <p>
 * RPA 侧按板卡维护 {@code phones} 映射，未注册的设备调用 {@code /jobs/run} 会直接返回
 * HTTP 400「设备未绑定板卡」。平台原本只在节点批量保存 / 手动刷新节点时推送注册，
 * AIBOX 开机换 IP、新录入设备等场景不会补推，于是任务必然失败。
 * <p>
 * 本服务提供两种触发方式：
 * <ul>
 *   <li>{@link #syncNodeIfChanged(Long)}：开机校准后按「内容指纹」与上次推送快照比对，
 *       只有板卡注册内容真的变了才推，IP 未变化时零网络开销；</li>
 *   <li>{@link #forceSyncNode(Long)}：RPA 明确报「未绑定板卡」时兜底强推，忽略快照。</li>
 * </ul>
 * Redis 结构：
 * <ul>
 *   <li>{@code rpa:board:snapshot:{nodeId}}：上次推送成功的注册内容指纹（TTL 7 天）</li>
 *   <li>{@code rpa:board:lock:{nodeId}}：推送串行锁，避免同板多设备并发开机重复整板推送</li>
 * </ul>
 *
 * @author everyBody
 */
@Slf4j
@Service
public class RpaBoardRegistrationService {

    /** 板卡注册内容快照：nodeId -> 内容指纹，仅推送成功后写入 */
    public static final String BOARD_SNAPSHOT_KEY_PREFIX = "rpa:board:snapshot:";
    /** 板卡注册串行锁：nodeId -> 1 */
    public static final String BOARD_SYNC_LOCK_KEY_PREFIX = "rpa:board:lock:";

    /** 快照保留时长（天）：过期后重新推一次，兜住 RPA 侧重启 / 映射丢失 */
    private static final long SNAPSHOT_TTL_DAYS = 7;
    /** 同板推送串行锁 TTL（秒），覆盖一次 updateBoard 的最长耗时 */
    private static final long LOCK_TTL_SECONDS = 30;

    @Resource(name = "mobileRpaClient")
    private MobileRpaClient rpaClient;
    @Resource
    private MobileRpaService mobileRpaService;
    @Resource
    private IArmNodesService armNodesService;
    @Resource
    private RedisTemplate<String, Object> redisTemplate;

    /**
     * 按快照差异推送板卡注册：注册内容未变化时跳过。
     *
     * @param nodeId 板卡节点 ID
     * @return true=本次已推送并成功；false=无需推送 / 未获取到锁 / 推送失败
     */
    public boolean syncNodeIfChanged(Long nodeId) {
        if (nodeId == null) {
            return false;
        }
        ArmNodes node = armNodesService.getById(nodeId);
        if (node == null) {
            log.warn("[rpa-board] 节点不存在, 跳注册, nodeId={}", nodeId);
            return false;
        }
        CloudBoardBody body = mobileRpaService.buildBoardBody(node);
        String fingerprint = fingerprint(body);
        Object cached = redisTemplate.opsForValue().get(BOARD_SNAPSHOT_KEY_PREFIX + nodeId);
        if (cached != null && fingerprint.equals(cached.toString())) {
            log.debug("[rpa-board] 注册内容未变化, 跳过, nodeId={}", nodeId);
            return false;
        }
        return pushWithLock(nodeId, body, fingerprint);
    }

    /**
     * 强制重新推送板卡注册（忽略本地快照）。
     * <p>
     * 用于 RPA 明确返回「设备未绑定板卡」后的兜底：本地快照只能证明"我们推过"，
     * 不能证明 RPA 侧现在还有映射（RPA 重启 / board 被删 / 上次推送失败），
     * 因此必须无条件重推一次。
     *
     * @param nodeId 板卡节点 ID
     * @return true=重推成功；false=节点不存在或推送失败
     */
    public boolean forceSyncNode(Long nodeId) {
        if (nodeId == null) {
            return false;
        }
        ArmNodes node = armNodesService.getById(nodeId);
        if (node == null) {
            log.warn("[rpa-board] 节点不存在, 无法补注册, nodeId={}", nodeId);
            return false;
        }
        CloudBoardBody body = mobileRpaService.buildBoardBody(node);
        // 快照已不可信，先清掉；推送成功后会写入新指纹
        redisTemplate.delete(BOARD_SNAPSHOT_KEY_PREFIX + nodeId);
        // 兜底路径必须保证本次映射已重推：拿不到锁也照推（updateBoard 为幂等写入）
        return push(nodeId, body, fingerprint(body));
    }

    /**
     * 加板卡级串行锁后推送：同板其它线程正在推时直接跳过（对方推的内容就是当前期望内容）。
     */
    private boolean pushWithLock(Long nodeId, CloudBoardBody body, String fingerprint) {
        String lockKey = BOARD_SYNC_LOCK_KEY_PREFIX + nodeId;
        Boolean locked = redisTemplate.opsForValue()
                .setIfAbsent(lockKey, "1", LOCK_TTL_SECONDS, TimeUnit.SECONDS);
        if (!Boolean.TRUE.equals(locked)) {
            log.info("[rpa-board] 同板注册正在进行, 跳过本轮, nodeId={}", nodeId);
            return false;
        }
        try {
            return push(nodeId, body, fingerprint);
        } finally {
            redisTemplate.delete(lockKey);
        }
    }

    /**
     * 推送整板注册，成功后写入内容快照。
     */
    private boolean push(Long nodeId, CloudBoardBody body, String fingerprint) {
        try {
            rpaClient.updateBoard(body);
            redisTemplate.opsForValue().set(BOARD_SNAPSHOT_KEY_PREFIX + nodeId, fingerprint,
                    SNAPSHOT_TTL_DAYS, TimeUnit.DAYS);
            log.info("[rpa-board] 板卡注册成功, nodeId={}, name={}, phones={}",
                    nodeId, body.getName(), body.getPhones());
            return true;
        } catch (Exception e) {
            log.error("[rpa-board] 板卡注册失败, nodeId={}, name={}, phones={}, err={}",
                    nodeId, body.getName(), body.getPhones(), e.getMessage(), e);
            return false;
        }
    }

    /**
     * 注册内容指纹：phones 按字典序归一（DB 查询顺序不稳定），其余字段原样参与。
     */
    private static String fingerprint(CloudBoardBody body) {
        List<String> phones = body.getPhones() == null
                ? Collections.emptyList() : new ArrayList<>(body.getPhones());
        Collections.sort(phones);
        return String.join("|",
                String.valueOf(body.getName()),
                String.valueOf(body.getHostIp()),
                String.valueOf(body.getAdbPort()),
                String.valueOf(body.getAppiumPort()),
                String.valueOf(body.getMaxPhones()),
                String.valueOf(body.getIsActive()),
                String.valueOf(body.getChipCode()),
                String.join(",", phones));
    }
}

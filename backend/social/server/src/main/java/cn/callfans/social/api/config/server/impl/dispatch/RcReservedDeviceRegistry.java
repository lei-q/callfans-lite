package cn.callfans.social.api.config.server.impl.dispatch;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * 直播间人数监控（RC 入场）设备保留标记（R19）。
 * <p>
 * RC 入场成功后设备会被释放回 IDLE，之后可能被事件选设备或水位离场选走，人数脚本随之被打断。
 * 这里用 Redis Set {@code dispatch:rc:reserved:{projectId}} 记录这些设备：
 * <ul>
 *     <li>RC 入场任务 SUCCESS → {@link #reserve}（刷新 TTL）；</li>
 *     <li>RC 任务 FAIL/CANCEL/TIMEOUT、设备被 LC 离场、项目终止 → {@link #release} / {@link #releaseAll}；</li>
 *     <li>事件选设备（设备池分支）与水位离场候选读取 {@link #reservedIds} 排除；</li>
 *     <li>{@link DispatchConstants#RC_RESERVED_TTL_HOURS} 小时 TTL 兜底，防泄漏。</li>
 * </ul>
 * Redis 异常一律吞掉并按「无保留」处理，不影响主流程。
 */
@Slf4j
@Component
public class RcReservedDeviceRegistry {

    @Resource
    private RedisTemplate<String, Object> redisTemplate;

    static String key(Long projectId) {
        return DispatchConstants.RC_RESERVED_KEY_PREFIX + projectId;
    }

    /** 保留一台设备（RC 入场成功后调用）。 */
    public void reserve(Long projectId, String deviceId) {
        if (projectId == null || StrUtil.isBlank(deviceId)) return;
        try {
            redisTemplate.opsForSet().add(key(projectId), deviceId);
            redisTemplate.expire(key(projectId), DispatchConstants.RC_RESERVED_TTL_HOURS, TimeUnit.HOURS);
            log.info("RC入场设备已保留, projectId={}, deviceId={}", projectId, deviceId);
        } catch (Exception e) {
            log.warn("RC入场设备保留写入 Redis 失败, projectId={}, deviceId={}", projectId, deviceId, e);
        }
    }

    /** 取消保留若干设备。 */
    public void release(Long projectId, Collection<String> deviceIds) {
        if (projectId == null || CollUtil.isEmpty(deviceIds)) return;
        try {
            redisTemplate.opsForSet().remove(key(projectId), deviceIds.toArray());
            log.info("RC入场设备保留已取消, projectId={}, devices={}", projectId, deviceIds);
        } catch (Exception e) {
            log.warn("RC入场设备保留取消失败, projectId={}, devices={}", projectId, deviceIds, e);
        }
    }

    public void release(Long projectId, String deviceId) {
        if (StrUtil.isBlank(deviceId)) return;
        release(projectId, List.of(deviceId));
    }

    /** 项目终止等场景：清空该项目全部保留。 */
    public void releaseAll(Long projectId) {
        if (projectId == null) return;
        try {
            redisTemplate.delete(key(projectId));
        } catch (Exception e) {
            log.warn("RC入场设备保留清空失败, projectId={}", projectId, e);
        }
    }

    /** 当前保留的设备 ID；Redis 异常 / 无数据返回空集合。 */
    public Set<String> reservedIds(Long projectId) {
        if (projectId == null) return new HashSet<>();
        try {
            Set<Object> raw = redisTemplate.opsForSet().members(key(projectId));
            if (CollUtil.isEmpty(raw)) return new HashSet<>();
            return raw.stream().filter(java.util.Objects::nonNull).map(String::valueOf).collect(Collectors.toSet());
        } catch (Exception e) {
            log.warn("读取RC入场保留设备失败, 按无保留处理, projectId={}", projectId, e);
            return new HashSet<>();
        }
    }
}

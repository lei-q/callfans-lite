package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.social.api.config.api.utils.RedisKeyUtils;
import cn.hutool.core.collection.CollUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.Set;

/**
 * 设备人工调度禁用 Redis 缓存服务。
 * <p>
 * 用 Redis Set 按项目维度存储被人工禁用的 deviceId，与 DB 的
 * {@code account_status=DISABLED} 配合，区分"人工禁用"和"风控禁用/物理锁定"。
 * <p>
 * Key: {@code dispatch:device:disable:manual:{projectId}}（Set 类型，不设 TTL）
 * <p>
 * 阿里巴巴规范：单一职责（只管 Redis Set 读写）；catch 必须有日志；方法 ≤ 30 行。
 *
 * @author lay
 * @since 2026-09-09
 */
@Slf4j
@Service
public class DeviceDisableCacheService {

    @Resource
    private RedisTemplate<String, Object> redisTemplate;

    /**
     * 人工禁用设备：SADD 到 Redis Set。
     *
     * @param projectId 项目 ID
     * @param deviceId  设备 ID
     */
    public void markManualDisabled(Long projectId, String deviceId) {
        if (projectId == null || deviceId == null) {
            log.warn("markManualDisabled 参数非法, projectId={}, deviceId={}", projectId, deviceId);
            return;
        }
        try {
            redisTemplate.opsForSet().add(buildKey(projectId), deviceId);
            log.info("人工禁用设备标记写入Redis, projectId={}, deviceId={}", projectId, deviceId);
        } catch (Exception e) {
            log.error("人工禁用设备标记Redis写入失败, projectId={}, deviceId={}", projectId, deviceId, e);
        }
    }

    /**
     * 批量人工禁用设备：SADD 到 Redis Set。
     *
     * @param projectId 项目 ID
     * @param deviceIds 设备 ID 列表
     */
    public void markManualDisabledBatch(Long projectId, Set<String> deviceIds) {
        if (projectId == null || CollUtil.isEmpty(deviceIds)) {
            return;
        }
        try {
            redisTemplate.opsForSet().add(buildKey(projectId), deviceIds.toArray());
            log.info("人工禁用设备批量标记写入Redis, projectId={}, count={}", projectId, deviceIds.size());
        } catch (Exception e) {
            log.error("人工禁用设备批量标记Redis写入失败, projectId={}", projectId, e);
        }
    }

    /**
     * 取消人工禁用：SREM 从 Redis Set 移除。
     *
     * @param projectId 项目 ID
     * @param deviceId  设备 ID
     */
    public void unmarkManualDisabled(Long projectId, String deviceId) {
        if (projectId == null || deviceId == null) {
            return;
        }
        try {
            redisTemplate.opsForSet().remove(buildKey(projectId), deviceId);
            log.info("人工禁用设备标记移除Redis, projectId={}, deviceId={}", projectId, deviceId);
        } catch (Exception e) {
            log.error("人工禁用设备标记Redis移除失败, projectId={}, deviceId={}", projectId, deviceId, e);
        }
    }

    /**
     * 批量取消人工禁用。
     */
    public void unmarkManualDisabledBatch(Long projectId, Set<String> deviceIds) {
        if (projectId == null || CollUtil.isEmpty(deviceIds)) {
            return;
        }
        try {
            redisTemplate.opsForSet().remove(buildKey(projectId), deviceIds.toArray());
            log.info("人工禁用设备批量标记移除Redis, projectId={}, count={}", projectId, deviceIds.size());
        } catch (Exception e) {
            log.error("人工禁用设备批量标记Redis移除失败, projectId={}", projectId, e);
        }
    }

    /**
     * 判断设备是否被人工禁用：SISMEMBER。
     *
     * @param projectId 项目 ID
     * @param deviceId  设备 ID
     * @return true=人工禁用中
     */
    public boolean isManualDisabled(Long projectId, String deviceId) {
        if (projectId == null || deviceId == null) {
            return false;
        }
        try {
            Boolean member = redisTemplate.opsForSet().isMember(buildKey(projectId), deviceId);
            return Boolean.TRUE.equals(member);
        } catch (Exception e) {
            log.error("判断人工禁用设备失败, projectId={}, deviceId={}", projectId, deviceId, e);
            return false;
        }
    }

    /**
     * 获取项目下所有人工禁用的设备 ID：SMEMBERS。
     *
     * @param projectId 项目 ID
     * @return 设备 ID 集合（空集合表示无人工禁用设备）
     */
    public Set<String> getManualDisabledDeviceIds(Long projectId) {
        if (projectId == null) {
            return Collections.emptySet();
        }
        try {
            Set<Object> members = redisTemplate.opsForSet().members(buildKey(projectId));
            if (CollUtil.isEmpty(members)) {
                return Collections.emptySet();
            }
            Set<String> result = new java.util.HashSet<>();
            for (Object m : members) {
                if (m != null) {
                    result.add(String.valueOf(m));
                }
            }
            return result;
        } catch (Exception e) {
            log.error("获取人工禁用设备列表失败, projectId={}", projectId, e);
            return Collections.emptySet();
        }
    }

    /**
     * 项目删除时清理人工禁用 Redis key。
     * <p>
     * 注意：只清项目级 key，<b>不</b>清 {@link RedisKeyUtils#DEVICE_DISABLE_MANUAL_GLOBAL}，
     * 全局禁用跨项目生命周期。
     *
     * @param projectId 项目 ID
     */
    public void clearByProject(Long projectId) {
        if (projectId == null) {
            return;
        }
        try {
            redisTemplate.delete(buildKey(projectId));
            log.info("项目删除清理人工禁用Redis key, projectId={}", projectId);
        } catch (Exception e) {
            log.error("清理人工禁用Redis key失败, projectId={}", projectId, e);
        }
    }

    // ==================== 全局禁用（不区分项目） ====================

    /**
     * 批量加入全局人工禁用 Set。
     */
    public void markGlobalDisabledBatch(Set<String> deviceIds) {
        if (CollUtil.isEmpty(deviceIds)) {
            return;
        }
        try {
            redisTemplate.opsForSet().add(RedisKeyUtils.DEVICE_DISABLE_MANUAL_GLOBAL, deviceIds.toArray());
            log.info("全局人工禁用标记写入Redis, count={}", deviceIds.size());
        } catch (Exception e) {
            log.error("全局人工禁用标记Redis写入失败, count={}", deviceIds.size(), e);
        }
    }

    /**
     * 批量从全局人工禁用 Set 移除。
     */
    public void unmarkGlobalDisabledBatch(Set<String> deviceIds) {
        if (CollUtil.isEmpty(deviceIds)) {
            return;
        }
        try {
            redisTemplate.opsForSet().remove(RedisKeyUtils.DEVICE_DISABLE_MANUAL_GLOBAL, deviceIds.toArray());
            log.info("全局人工禁用标记移除Redis, count={}", deviceIds.size());
        } catch (Exception e) {
            log.error("全局人工禁用标记Redis移除失败, count={}", deviceIds.size(), e);
        }
    }

    /**
     * 判断设备是否被全局人工禁用：SISMEMBER 全局 Set。
     */
    public boolean isGlobalDisabled(String deviceId) {
        if (deviceId == null) {
            return false;
        }
        try {
            Boolean member = redisTemplate.opsForSet()
                    .isMember(RedisKeyUtils.DEVICE_DISABLE_MANUAL_GLOBAL, deviceId);
            return Boolean.TRUE.equals(member);
        } catch (Exception e) {
            log.error("判断全局人工禁用设备失败, deviceId={}", deviceId, e);
            return false;
        }
    }

    /**
     * 获取全局人工禁用的全部设备 ID：SMEMBERS 全局 Set。
     */
    public Set<String> getGlobalDisabledDeviceIds() {
        try {
            Set<Object> members = redisTemplate.opsForSet()
                    .members(RedisKeyUtils.DEVICE_DISABLE_MANUAL_GLOBAL);
            if (CollUtil.isEmpty(members)) {
                return Collections.emptySet();
            }
            Set<String> result = new java.util.HashSet<>();
            for (Object m : members) {
                if (m != null) {
                    result.add(String.valueOf(m));
                }
            }
            return result;
        } catch (Exception e) {
            log.error("获取全局人工禁用设备列表失败", e);
            return Collections.emptySet();
        }
    }

    /**
     * 组合判断：设备在指定项目下是否处于人工调度禁用（全局命中 || 项目命中）。
     * <p>
     * 调度释放、SyncJob 解除禁用、失败状态回写等场景统一调用本方法，
     * 保证全局禁用的设备在任意项目都不会被自动恢复为 IDLE/ACTIVE。
     *
     * @param projectId 项目 ID（可为 null，此时仅判断全局）
     * @param deviceId  设备 ID
     * @return true=处于人工禁用（全局或该项目级）
     */
    public boolean isManuallyDisabled(Long projectId, String deviceId) {
        if (deviceId == null) {
            return false;
        }
        return isGlobalDisabled(deviceId) || (projectId != null && isManualDisabled(projectId, deviceId));
    }

    private String buildKey(Long projectId) {
        return RedisKeyUtils.DEVICE_DISABLE_MANUAL + projectId;
    }
}

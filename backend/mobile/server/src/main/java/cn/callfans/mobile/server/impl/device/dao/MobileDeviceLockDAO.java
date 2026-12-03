package cn.callfans.mobile.server.impl.device.dao;

import cn.callfans.framework.cache.RedisUtil;
import jakarta.annotation.Resource;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.concurrent.TimeUnit;

import static cn.callfans.mobile.api.service.device.util.DeviceMaxNumLockUtil.LOCK_NUM_PREFIX;

/**
 * @描述：设备锁
 * @創建人： Harman/Kardon
 * @創建時間：2024年09月09日 22:00
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Repository
public class MobileDeviceLockDAO {

    @Resource
    private RedissonClient redissonClient;
    @Resource
    private RedisUtil redisUtil;

    public void lock(Long id, Long timeoutMillis, Runnable runnable) {
//        String lockKey = formatKey(id);
        RLock lock = redissonClient.getLock(LOCK_NUM_PREFIX);
        try {
            lock.lock(timeoutMillis, TimeUnit.MILLISECONDS);
            // 执行逻辑
            runnable.run();
        } finally {
            lock.unlock();
        }
    }

    /**
     * 获取当前最大设备序号
     *
     * @param deviceIdx
     * @return
     */
    public int getDeviceIdx(String deviceIdx) {
        return (int) redisUtil.incr(deviceIdx, 1);
    }

    /**
     * 获取生成deviceIdx
     * @param conIdx
     * @param deviceNo
     * @param armIdx
     * @return
     */
    public String getDeviceIdx(Integer conIdx, String deviceNo, String armIdx) {
        return conIdx.toString().concat("-").concat(deviceNo).concat("-").concat(armIdx);
    }

    public Optional<RLock> tryLockWithKey(String lockKey, long waitTime, long leaseTime, TimeUnit unit) {
        RLock lock = redissonClient.getLock(lockKey);
        try {
            boolean locked = lock.tryLock(waitTime, leaseTime, unit);
            if (locked) {
                return Optional.of(lock);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return Optional.empty();
    }

}

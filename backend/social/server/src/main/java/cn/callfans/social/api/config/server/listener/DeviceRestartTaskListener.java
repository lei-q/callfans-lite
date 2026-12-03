package cn.callfans.social.api.config.server.listener;

import cn.callfans.commons.utils.DateUtils;
import cn.callfans.framework.cache.RedisUtil;
import cn.callfans.social.api.config.server.event.DeviceAccountBoundEvent;
import cn.callfans.social.api.config.server.event.DeviceAccountUnboundEvent;
import cn.callfans.social.api.config.server.handler.DeviceRestartTaskService;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;


/**
 *
 */
@Slf4j
@Component
public class DeviceRestartTaskListener {

    @Resource
    private DeviceRestartTaskService deviceRestartTaskService;

    @Resource
    private RedisUtil redisUtil;

    private static final String LOCK_PREFIX = "lock:device:restart:";
    private static final int LOCK_TIMEOUT_SECONDS = 30;

    /**
     */
    @EventListener
    public void handleDeviceBound(DeviceAccountBoundEvent event) {
        String deviceId = event.getDeviceId();
        if (StrUtil.isBlank(deviceId) || "-".equals(deviceId)) {
            return;
        }
        String lockKey = LOCK_PREFIX + deviceId;
        try {
            if (redisUtil.hasKey(lockKey)) {
                return;
            }
            deviceRestartTaskService.createRestartTask(deviceId, event.getAccountId(), event.getDeviceIp());
            redisUtil.set(lockKey, DateUtils.getNowDate());
        } catch (Exception e) {
            throw new RuntimeException(e.getMessage());
        }

    }

    /**
     */
    @EventListener
    public void handleDeviceUnbound(DeviceAccountUnboundEvent event) {
        String deviceId = event.getDeviceId();
        if (StrUtil.isBlank(deviceId) || "-".equals(deviceId)) {
            return;
        }
        String lockKey = LOCK_PREFIX + deviceId;
        try {
            long bindingCount = deviceRestartTaskService.getDeviceBindingCount(deviceId);
            if (bindingCount == 0) {
                deviceRestartTaskService.deleteRestartTask(deviceId);
                if (redisUtil.hasKey(lockKey)) {
                    redisUtil.del(lockKey);
                }
            }

        } catch (Exception e) {
            throw new RuntimeException(e.getMessage());
        }
    }
}

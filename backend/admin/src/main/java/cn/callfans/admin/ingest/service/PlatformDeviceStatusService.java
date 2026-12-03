package cn.callfans.admin.ingest.service;

import cn.callfans.commons.config.DB;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.enums.DeviceStateEnum;
import cn.callfans.mobile.server.impl.device.mapper.MobileDeviceMapper;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 平台设备状态写库（独立 Bean）。
 *
 * <p>为什么要单独一个 Bean：{@code @TransactionalEventListener} 的监听方法由 Spring 反射调用，
 * 不经过 AOP 代理，监听类上的 {@code @DS} 不生效；而事件是在 ingest 侧 {@code @DS("rx")}
 * 的注册事务里发布的，AFTER_COMMIT 同线程同步执行，此时数据源上下文仍是 {@code rx}，
 * 直接写会落到 {@code callfans_rx} 并报 {@code Table 'callfans_rx.mobile_device' doesn't exist}。</p>
 *
 * <p>跨 Bean 调用后 {@code @DS} 由代理拦截，才会切到 {@code callfans-standard}。</p>
 */
@DS(DB.CS)
@Service
@RequiredArgsConstructor
public class PlatformDeviceStatusService {

    private final MobileDeviceMapper mobileDeviceMapper;

    /**
     * 仅当仍为 OFFLINE 时置为 ONLINE。
     *
     * @return 影响行数，0 表示设备不存在或已不是 OFFLINE
     */
    public int markOnlineIfOffline(Long platformDeviceId) {
        return mobileDeviceMapper.update(new LambdaUpdateWrapper<MobileDevice>()
                .eq(MobileDevice::getId, platformDeviceId)
                .eq(MobileDevice::getDeviceStatus, DeviceStateEnum.OFFLINE.name())
                .set(MobileDevice::getDeviceStatus, DeviceStateEnum.ONLINE.name()));
    }
}

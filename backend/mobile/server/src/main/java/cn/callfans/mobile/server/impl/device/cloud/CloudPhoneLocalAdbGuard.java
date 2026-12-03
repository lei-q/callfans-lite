package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.api.entities.MobileDevice;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 云机本地 ADB 调用守卫。
 * <p>
 * 云机的 {@code adbd} 只接一条 TCP 传输：应用这边连一次，RPA 那边就连不上了
 * （adb 设备变 {@code offline}、Appium 报「找不到设备」）。
 * 所以「只建通道」模式下，应用不能自己连云机的 ADB，
 * 需要操作云机时一律走云平台开放平台接口（见 {@link CloudPhoneShellService}）。
 * <p>
 * 这个类把这条约定变成代码里能查的一条，
 * 免得以后新增调用点时又踩同一个坑。
 *
 * @author everyBody
 */
@Slf4j
@Service
public class CloudPhoneLocalAdbGuard {

    /**
     * 云机地址解析
     */
    @Resource
    private CloudDeviceRpaAddressResolver cloudDeviceRpaAddressResolver;

    /**
     * ADB 隧道管理器
     */
    @Resource
    private CloudAdbTunnelManager cloudAdbTunnelManager;

    /**
     * 这台设备是不是不允许应用自己跑本地 adb。
     * <p>
     * 条件是两个同时成立：设备是云机（挂在云机板卡上），且当前是「只建通道」模式。
     *
     * @param device 设备实体
     * @return true 表示不允许应用自己连这台设备的 ADB
     */
    public boolean localAdbForbidden(MobileDevice device) {
        if (device == null || device.getArmId() == null) {
            return false;
        }
        // 真机走的是物理设备的 ADB，不存在「云机 adbd 只接一条传输」的问题
        if (Boolean.TRUE.toString().equals(device.getIsRealPhone())) {
            return false;
        }
        if (!cloudDeviceRpaAddressResolver.isCloudArm(device.getArmId())) {
            return false;
        }
        return cloudAdbTunnelManager.isChannelOnly();
    }

    /**
     * 自检：这次操作能不能走本地 adb。
     * <p>
     * 新增调用本地 adb 的地方时先过一下这一关，违规直接抛业务异常，
     * 免得又跟 RPA 抢云机仅有的那条 ADB 传输。
     *
     * @param device    设备实体
     * @param operation 操作说明（写清楚是哪个动作），会拼进异常信息
     */
    public void checkLocalAdbAllowed(MobileDevice device, String operation) {
        if (!localAdbForbidden(device)) {
            return;
        }
        String message = "只建通道模式下应用不能自己连云机的 ADB（" + operation + "），"
                + "请走云平台开放平台接口（/open-api/phone/script）操作云机";
        log.warn("设备[{}]{}", device.getId(), message);
        throw new BusinessException(message);
    }
}

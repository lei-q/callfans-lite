package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.enums.DeviceStateEnum;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneQueryItem;
import cn.hutool.core.util.StrUtil;
import org.springframework.stereotype.Component;

/**
 * 云机运行画像到设备实体的字段映射。
 * <p>
 * 平台侧没有「设备」概念，云机在平台上的运行画像（机型、镜像、IP、分辨率、运行状态）
 * 要映射到我们自己的 {@code mobile_device} 上。这个映射被两处复用：
 * <ul>
 *     <li>节点刷新：{@link CloudPhoneDeviceService} 落库时用；</li>
 *     <li>一键新机：新机后平台会重新生成实例与身份，这里把新画像刷回设备行。</li>
 * </ul>
 * 所以单独抽成一个组件，避免两处各写一份、口径对不上。
 *
 * @author everyBody
 * @since 2026-11-04
 */
@Component
public class CloudPhoneDeviceProfile {

    /**
     * 云机 ADB 端口
     */
    private static final String DEVICE_ADB_PORT = "5555";

    /**
     * 用云机运行画像刷新设备实体上的易变字段。
     *
     * @param device 设备实体
     * @param phone  平台云机信息
     */
    public void apply(MobileDevice device, CloudPhoneQueryItem phone) {
        if (device == null || phone == null) {
            return;
        }
        device.setDeviceMode(StrUtil.blankToDefault(phone.getPhoneModelName(), phone.getModel()));
        // 平台多数情况采集不到 manufacturer/brand，退回品牌机型名
        device.setDeviceCategory(StrUtil.blankToDefault(phone.getManufacturer(),
                StrUtil.blankToDefault(phone.getBrand(), phone.getPhoneModelName())));
        device.setManufacturer(phone.getManufacturer());
        device.setBrand(phone.getBrand());
        device.setModel(phone.getModel());
        // 系统版本取不到时退回镜像的 Android 版本名（如 Android 14）
        device.setSystemVersion(StrUtil.blankToDefault(phone.getAndroidVersion(), phone.getImageAndroidVersionLabel()));
        device.setDeviceIp(phone.getIpAddress());
        device.setConIdx(phone.getSlotIndex());
        device.setDeviceStatus(toDeviceStatus(phone));
        device.setResolutionRatio(toResolution(phone));
        device.setDevicePort(DEVICE_ADB_PORT);
        device.setDeployed(Boolean.TRUE);
        device.setSystemImageSrc(toImage(phone));
    }

    /**
     * 云机运行状态转设备状态。
     * <p>优先用运行状态（2=运行中、1=启动中 视为在线），没有运行画像时用上报的在线状态。
     *
     * @param phone 云机
     * @return 设备状态
     */
    public String toDeviceStatus(CloudPhoneQueryItem phone) {
        Integer status = phone.getStatus();
        if (status != null) {
            return (status == 1 || status == 2) ? DeviceStateEnum.ONLINE.name() : DeviceStateEnum.OFFLINE.name();
        }
        return Boolean.TRUE.equals(phone.getOnline())
                ? DeviceStateEnum.ONLINE.name() : DeviceStateEnum.OFFLINE.name();
    }

    /**
     * 云机分辨率。
     *
     * @param phone 云机
     * @return 分辨率，形如 {@code 1080x1920}，采集不到时返回 null
     */
    public String toResolution(CloudPhoneQueryItem phone) {
        if (phone.getScreenWidth() == null || phone.getScreenHeight() == null) {
            return null;
        }
        return phone.getScreenWidth() + "x" + phone.getScreenHeight();
    }

    /**
     * 云机镜像标识。
     *
     * @param phone 云机
     * @return 镜像名称，采集不到时返回 null
     */
    public String toImage(CloudPhoneQueryItem phone) {
        if (StrUtil.isBlank(phone.getImageName())) {
            return null;
        }
        return StrUtil.isBlank(phone.getImageTag())
                ? phone.getImageName() : phone.getImageName() + ":" + phone.getImageTag();
    }
}

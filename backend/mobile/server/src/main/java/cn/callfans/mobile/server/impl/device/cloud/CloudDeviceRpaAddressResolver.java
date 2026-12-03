package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.mobile.api.entities.ArmServer;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.arm.IArmServerService;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 云机在 RPA 侧的设备地址解析。
 * <p>
 * 云机（{@link ArmChipEnum#CLOUD_PHONE}）的 ADB 跑在本机隧道里，设备表里的
 * {@code device_ip} 是平台内网地址（10.128.x.x），RPA 服务器根本路由不到，
 * 所以下发给 RPA 的地址要换成「隧道对外公布的地址 + 隧道端口」：
 * <ul>
 *     <li>地址取隧道对外公布的地址（{@code callfans.cloud.adb.publish-host}，没配执行机 IP 时），
 *     隧道管理器里正在托管这台云机时直接问它要，保证跟公布给别人的地址完全一致；</li>
 *     <li>显式配了 {@code callfans.cloud.adb.task-execute-ip} 时用它
 *     （NAT 场景：对外公布的地址不是 RPA 能拨的地址）；</li>
 *     <li>端口取 {@code mobile_cloud_adb_tunnel_log.local_address} 的端口（如 10.128.58.14:5555 取 5555）</li>
 * </ul>
 * 任务表 / 日志表仍然落设备自身的 {@code device_ip}，不受这里影响。
 * <p>
 * 非云机或云机还没有隧道记录时返回 {@code null}，调用方继续走原有
 * {@code device_ip:5555} / {@code serial_number} 逻辑。
 */
@Slf4j
@Component
public class CloudDeviceRpaAddressResolver {

    /**
     * RPA 访问云机 ADB 隧道使用的宿主地址，云机隧道都建在这台机器上。
     * <p>
     * 留空表示直接用隧道对外公布的地址。
     */
    @Value("${callfans.cloud.adb.task-execute-ip:}")
    private String taskExecuteIp;

    @Resource
    private IMobileDeviceService mobileDeviceService;

    @Resource
    private IArmServerService armServerService;

    @Resource
    private CloudAdbTunnelLogService cloudAdbTunnelLogService;

    @Resource
    private CloudAdbTunnelManager cloudAdbTunnelManager;

    /**
     * 按设备 id 解析 RPA 执行地址。
     *
     * @param deviceId 设备 id
     * @return 云机返回「执行 IP:隧道端口」；非云机、设备不存在或没有隧道记录时返回 null
     */
    public String resolveByDeviceId(String deviceId) {
        if (StrUtil.isBlank(deviceId)) {
            return null;
        }
        MobileDevice device = mobileDeviceService.getById(deviceId);
        if (device == null) {
            return null;
        }
        return resolve(device);
    }

    /**
     * 按设备实体解析 RPA 执行地址。
     *
     * @param device 设备实体
     * @return 云机返回「执行 IP:隧道端口」；非云机或没有隧道记录时返回 null
     */
    public String resolve(MobileDevice device) {
        if (device == null || device.getArmId() == null) {
            return null;
        }
        if (!isCloudArm(device.getArmId())) {
            return null;
        }
        return resolveCloud(device);
    }

    /**
     * 不判断芯片类型，直接按隧道记录拼「隧道地址:隧道端口」。
     * <p>
     * 板卡映射时整块板卡已经按 {@link #isCloudArm(Long)} 判断过一次芯片，
     * 逐台设备再查一遍服务器没必要，直接走这里。
     *
     * @param device 设备实体
     * @return 有隧道端口时返回「隧道地址:隧道端口」，否则返回 null
     */
    public String resolveCloud(MobileDevice device) {
        if (device == null) {
            return null;
        }
        String localAddress = cloudAdbTunnelLogService.latestLocalAddress(device.getDeviceCode());
        String port = parsePort(localAddress);
        if (StrUtil.isBlank(port)) {
            log.warn("云机[{}]没有可用的 ADB 隧道端口, RPA 地址回退为设备自身地址, localAddress={}",
                    device.getDeviceCode(), localAddress);
            return null;
        }
        // 1. 显式配了执行机 IP 就用它（NAT 场景）
        if (StrUtil.isNotBlank(taskExecuteIp)) {
            return taskExecuteIp + StrUtil.COLON + port;
        }
        // 2. 本进程正托管这台云机：直接问隧道管理器要地址，保证跟对外公布的一致
        CloudAdbTunnel tunnel = cloudAdbTunnelManager.getTunnel(device.getDeviceCode());
        if (tunnel != null) {
            return cloudAdbTunnelManager.rpaDialAddress(tunnel);
        }
        // 3. 本进程没有这条隧道（由别的实例维护）：用隧道记录里的地址
        return localAddress;
    }

    /**
     * 判断 ARM 服务器是否是对接的云机。
     *
     * @param armId ARM 服务器 id
     * @return true 表示 chipCode 为 {@link ArmChipEnum#CLOUD_PHONE}
     */
    public boolean isCloudArm(Long armId) {
        if (armId == null) {
            return false;
        }
        ArmServer armServer = armServerService.getById(armId);
        return armServer != null && ArmChipEnum.CLOUD_PHONE == armServer.getChipCode();
    }

    /**
     * 从隧道地址里取出端口。
     *
     * @param localAddress 形如 {@code 10.128.58.14:5555} 或 {@code [::1]:5555} 的地址
     * @return 端口字符串，解析失败返回 null
     */
    private String parsePort(String localAddress) {
        if (StrUtil.isBlank(localAddress)) {
            return null;
        }
        int idx = localAddress.lastIndexOf(':');
        if (idx < 0 || idx == localAddress.length() - 1) {
            return null;
        }
        String port = localAddress.substring(idx + 1).trim();
        return StrUtil.isBlank(port) ? null : port;
    }
}

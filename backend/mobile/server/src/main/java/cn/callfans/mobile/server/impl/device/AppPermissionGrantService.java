package cn.callfans.mobile.server.impl.device;

import cn.callfans.mobile.server.impl.forest.cmdexec.ExecResult;
import cn.callfans.mobile.server.impl.forest.cmdexec.local.ExecLocal;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.List;

/**
 * APK 安装后一次性授予运行时权限（AIBOX / 本地容器路径）。
 *
 * <p>安装脚本本身带 {@code install -g}，但它只覆盖 Android 6~12 的运行时权限。
 * Android 13+ 新增的 {@code READ_MEDIA_*}、{@code POST_NOTIFICATIONS} 以及
 * 悬浮窗、修改系统设置这类特殊权限都不在 {@code -g} 覆盖范围内，需要装完之后补一刀。</p>
 *
 * <p>实测结论（Android 15 / adb shell uid=2000）：</p>
 * <ul>
 *   <li>{@code pm grant} 不需要 root，shell 直接生效；</li>
 *   <li>授予清单里没声明的权限静默成功；</li>
 *   <li>授予不存在的权限名会抛异常、退出码 255 —— 所以每条都必须吞掉错误，
 *       否则一条失败会中断后面全部授权；</li>
 *   <li>特殊权限 {@code pm grant} 无效，必须走 {@code appops set}。</li>
 * </ul>
 *
 * <p>授权失败不影响安装结果：本类所有异常就地吞掉，只记日志。</p>
 *
 * @author lja
 */
@Slf4j
@Service
public class AppPermissionGrantService {

    /** 单台设备授权超时（毫秒）。一次 adb 往返 + 30 条 pm grant，实测 1~3s，10s 足够。 */
    private static final long GRANT_TIMEOUT_MS = 10_000L;

    /** adb connect 超时（毫秒）。设备离线时 connect 会一直重试，主动放弃。 */
    private static final long CONNECT_TIMEOUT_MS = 8_000L;

    /** adb 命令前缀，与 {@code AiboxNewDeviceService} 保持一致（依赖 PATH 上的 adb）。 */
    private static final String ADB = "adb";

    /**
     * 运行时权限清单（API ≤ 32）。Android 12 及以下用外部存储权限。
     */
    private static final List<String> PERMISSIONS_LEGACY = List.of(
            "android.permission.READ_EXTERNAL_STORAGE",
            "android.permission.WRITE_EXTERNAL_STORAGE",
            "android.permission.CAMERA",
            "android.permission.RECORD_AUDIO",
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.ACCESS_COARSE_LOCATION",
            "android.permission.READ_CONTACTS",
            "android.permission.WRITE_CONTACTS",
            "android.permission.READ_PHONE_STATE",
            "android.permission.CALL_PHONE",
            "android.permission.READ_CALL_LOG",
            "android.permission.SEND_SMS",
            "android.permission.READ_SMS",
            "android.permission.RECEIVE_SMS",
            "android.permission.BODY_SENSORS",
            "android.permission.ACTIVITY_RECOGNITION",
            "android.permission.GET_ACCOUNTS",
            "android.permission.READ_CALENDAR",
            "android.permission.WRITE_CALENDAR",
            "android.permission.BLUETOOTH_SCAN",
            "android.permission.BLUETOOTH_CONNECT",
            "android.permission.BLUETOOTH_ADVERTISE",
            "android.permission.NEARBY_WIFI_DEVICES",
            "android.permission.POST_NOTIFICATIONS"
    );

    /**
     * 运行时权限清单（API ≥ 33）。Android 13 起外部存储拆成细分媒体权限。
     */
    private static final List<String> PERMISSIONS_MODERN = List.of(
            "android.permission.READ_MEDIA_IMAGES",
            "android.permission.READ_MEDIA_VIDEO",
            "android.permission.READ_MEDIA_AUDIO",
            "android.permission.READ_MEDIA_VISUAL_USER_SELECTED",
            "android.permission.CAMERA",
            "android.permission.RECORD_AUDIO",
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.ACCESS_COARSE_LOCATION",
            "android.permission.READ_CONTACTS",
            "android.permission.WRITE_CONTACTS",
            "android.permission.READ_PHONE_STATE",
            "android.permission.CALL_PHONE",
            "android.permission.READ_CALL_LOG",
            "android.permission.SEND_SMS",
            "android.permission.READ_SMS",
            "android.permission.RECEIVE_SMS",
            "android.permission.BODY_SENSORS",
            "android.permission.ACTIVITY_RECOGNITION",
            "android.permission.GET_ACCOUNTS",
            "android.permission.READ_CALENDAR",
            "android.permission.WRITE_CALENDAR",
            "android.permission.BLUETOOTH_SCAN",
            "android.permission.BLUETOOTH_CONNECT",
            "android.permission.BLUETOOTH_ADVERTISE",
            "android.permission.NEARBY_WIFI_DEVICES",
            "android.permission.POST_NOTIFICATIONS"
    );

    /** API 33 = Android 13，媒体权限从这里开始取代外部存储权限。 */
    private static final int API_MEDIA_PERMISSIONS = 33;

    /**
     * 指定 SDK 版本应授予的权限清单。
     *
     * @param sdkInt 设备 SDK 版本（{@code ro.build.version.sdk}）
     * @return 该版本适用的运行时权限；{@code sdkInt >= 33} 返回媒体权限档，否则返回存储权限档
     */
    public static List<String> permissionsFor(int sdkInt) {
        return sdkInt >= API_MEDIA_PERMISSIONS ? PERMISSIONS_MODERN : PERMISSIONS_LEGACY;
    }

    /**
     * 判断本次安装是否需要执行授权。
     *
     * <p><b>默认开启</b>：安装成功即授权，调用方无需传参。只有显式传 {@code FALSE}
     * 才跳过，保留线上出问题时的降级能力。</p>
     *
     * @param autoGrantPermission 调用方开关；{@code null} / {@code true} = 授权，
     *                            {@code false} = 跳过
     * @param installSucceeded    安装是否成功；失败时不得再跑授权
     * @return 是否需要授权
     */
    public static boolean shouldGrant(Boolean autoGrantPermission, boolean installSucceeded) {
        return !Boolean.FALSE.equals(autoGrantPermission) && installSucceeded;
    }

    /**
     * 生成授予权限的 shell 脚本。
     *
     * <p>SDK 版本在设备侧判定（{@code getprop}），服务端不查库：
     * 安装记录 DTO 没有系统版本字段，为它加字段要改 mapper 与 SQL，
     * 而一次 adb 往返的代价远小于此。</p>
     *
     * <p>每条 {@code pm grant} 都带 {@code 2>/dev/null || true}：
     * 实测授予不存在的权限名会以 255 退出，不隔离的话一条失败会中断后面全部授权。</p>
     *
     * @param packageName 应用包名
     * @return 可交给 {@code adb shell} 执行的脚本
     */
    public static String buildScript(String packageName) {
        StringBuilder sb = new StringBuilder(1024);
        sb.append("sdk=$(getprop ro.build.version.sdk); ");
        sb.append("if [ \"$sdk\" -ge ").append(API_MEDIA_PERMISSIONS).append(" ]; then ");
        sb.append("PERMS=\"").append(String.join(" ", PERMISSIONS_MODERN)).append("\"; ");
        sb.append("else ");
        sb.append("PERMS=\"").append(String.join(" ", PERMISSIONS_LEGACY)).append("\"; ");
        sb.append("fi; ");
        // 逐条授权，单条失败不影响后续
        sb.append("for p in $PERMS; do pm grant ").append(packageName)
                .append(" \"$p\" 2>/dev/null || true; done; ");
        // 特殊权限 pm grant 管不了，必须 appops
        sb.append("appops set ").append(packageName).append(" SYSTEM_ALERT_WINDOW allow 2>/dev/null || true; ");
        sb.append("appops set ").append(packageName).append(" WRITE_SETTINGS allow 2>/dev/null || true; ");
        sb.append("exit 0");
        return sb.toString();
    }

    /**
     * 对一批设备执行授权。单台失败只记日志，不影响其他设备，也不向调用方抛异常。
     *
     * @param deviceIps   设备的 adb 目标地址（{@code mobile_device.device_ip}），空值跳过
     * @param packageName 应用包名
     */
    public void grantForDeviceIps(List<String> deviceIps, String packageName) {
        if (deviceIps == null || deviceIps.isEmpty()) {
            return;
        }
        if (packageName == null || packageName.isBlank()) {
            log.warn("自动授权跳过：包名为空");
            return;
        }
        String script = buildScript(packageName);
        int ok = 0;
        int failed = 0;
        for (String deviceIp : deviceIps) {
            if (deviceIp == null || deviceIp.isBlank()) {
                log.warn("自动授权跳过：设备 adb 地址为空（packageName={}）", packageName);
                continue;
            }
            try {
                // 安装脚本收尾默认 adb disconnect（SKIP_DISCONNECT 未设置），
                // 授权紧跟其后，必须先重连，否则 adb -s 报 device not found。
                ensureConnected(deviceIp);
                ExecResult result = execAdb(deviceIp, script, GRANT_TIMEOUT_MS);
                if (isGranted(result)) {
                    ok++;
                } else {
                    failed++;
                    log.warn("自动授权失败：deviceIp={}，packageName={}，结果={}", deviceIp, packageName,
                            result == null ? "null" : result.getResult());
                }
            } catch (Exception e) {
                // 必须就地消化：冒泡到 CompletableFuture 的 exceptionally 会被误报成「安装超时」
                failed++;
                log.warn("自动授权异常：deviceIp={}，packageName={}，原因={}", deviceIp, packageName, e.getMessage());
            }
        }
        log.info("自动授权完成：packageName={}，成功 {} 台，失败 {} 台", packageName, ok, failed);
    }

    /**
     * 执行单台设备的授权脚本。抽成可覆盖方法，便于测试注入。
     *
     * <p>{@code adbTarget} 必须是 {@code ip:port} 形式：adb 的 {@code -s} 按
     * {@code adb devices} 列出的序列号精确匹配，库里存的纯 IP 匹配不到已连接的
     * {@code ip:5555} 设备。调用方负责补端口。</p>
     *
     * @param adbTarget     adb 目标（{@code ip:port}）
     * @param script        {@link #buildScript(String)} 生成的脚本
     * @param timeoutMillis 超时
     * @return 执行结果
     * @throws IOException 进程启动失败
     */
    ExecResult execAdb(String adbTarget, String script, long timeoutMillis) throws IOException {
        String command = ADB + " -s " + adbTarget + " shell " + script;
        return EXEC_LOCAL.execCommandMerged(command, timeoutMillis);
    }

    /**
     * 确保设备已连接（{@code adb connect}）。
     *
     * <p>安装脚本收尾默认执行 {@code adb disconnect}，授权紧跟其后，不重连就会
     * {@code device not found}。已连接时 {@code adb connect} 返回 "already connected"，
     * 幂等无副作用。</p>
     *
     * <p>连接失败不在这里抛错：交给后续的授权命令自然失败，日志更准确。</p>
     *
     * @param adbTarget adb 目标（{@code ip:port}）
     */
    void ensureConnected(String adbTarget) {
        try {
            ExecResult r = EXEC_LOCAL.execCommandMerged(ADB + " connect " + adbTarget, CONNECT_TIMEOUT_MS);
            log.debug("adb connect {} → {} | {}", adbTarget,
                    r == null ? "null" : r.getStates(),
                    r == null ? "" : r.getResult());
        } catch (Exception e) {
            log.warn("adb connect {} 异常：{}", adbTarget, e.getMessage());
        }
    }

    /**
     * 判断一次授权执行是否真的成功。
     *
     * <p>不能只看退出码：{@code adb -s <不存在的设备>} 的退出码是 <b>0</b>，
     * 错误信息写在 stderr（{@code execCommandMerged} 已合并进 result）。
     * 只认退出码会把「设备未连接」误判成授权成功。</p>
     *
     * @param result 执行结果
     * @return 是否成功
     */
    static boolean isGranted(ExecResult result) {
        if (result == null || !Boolean.TRUE.equals(result.getStates())) {
            return false;
        }
        String out = result.getResult();
        if (out == null || out.isBlank()) {
            return true;
        }
        String lower = out.toLowerCase();
        return !lower.contains("not found")
                && !lower.contains("no devices")
                && !lower.contains("device offline")
                && !lower.contains("cannot connect")
                && !lower.contains("error:");
    }

    /** 本地命令执行器：带超时、并行读取 stdout/stderr，超时强制销毁进程。 */
    private static final ExecLocal EXEC_LOCAL = new ExecLocal();
}

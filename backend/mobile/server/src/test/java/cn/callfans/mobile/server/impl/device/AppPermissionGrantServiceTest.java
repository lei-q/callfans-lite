package cn.callfans.mobile.server.impl.device;

import cn.callfans.mobile.server.impl.forest.cmdexec.ExecResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T-002 验收测试：APK 安装后自动授予运行时权限（AIBOX 路径）。
 * <p>覆盖：脚本按 SDK 分档、单条授权失败隔离、特殊权限走 appops、开关与触发条件、
 * 单台异常不影响其余设备。
 */
class AppPermissionGrantServiceTest {

    private static final String PKG = "com.xingin.xhs";

    // ---------- 1~5：脚本生成 ----------

    @Test
    @DisplayName("脚本按 SDK 版本分档")
    void shouldBranchOnSdkVersion() {
        String script = AppPermissionGrantService.buildScript(PKG);
        assertTrue(script.contains("getprop ro.build.version.sdk"), "必须读设备 SDK 版本");
        assertTrue(script.contains("-ge 33"), "必须有 API 33 分界判断");
        assertTrue(script.contains("else"), "必须有 else 分支");
    }

    @Test
    @DisplayName("API>=33 用 READ_MEDIA_*，不用 READ_EXTERNAL_STORAGE")
    void shouldUseMediaPermissionsOnModernSdk() {
        List<String> modern = AppPermissionGrantService.permissionsFor(33);
        assertTrue(modern.contains("android.permission.READ_MEDIA_IMAGES"), "API33+ 必须授媒体权限");
        assertTrue(modern.contains("android.permission.POST_NOTIFICATIONS"), "API33+ 必须授通知权限");
        assertFalse(modern.contains("android.permission.READ_EXTERNAL_STORAGE"), "API33+ 上存储权限已废弃");
    }

    @Test
    @DisplayName("API<=32 用 READ/WRITE_EXTERNAL_STORAGE")
    void shouldUseExternalStorageOnLegacySdk() {
        List<String> legacy = AppPermissionGrantService.permissionsFor(32);
        assertTrue(legacy.contains("android.permission.READ_EXTERNAL_STORAGE"), "API<=32 必须授存储权限");
        assertTrue(legacy.contains("android.permission.WRITE_EXTERNAL_STORAGE"), "API<=32 必须授写存储权限");
        assertFalse(legacy.contains("android.permission.READ_MEDIA_IMAGES"), "API<=32 无媒体权限");
    }

    @Test
    @DisplayName("每条 pm grant 都吞掉错误，单条失败不中断后续")
    void shouldIsolateEveryGrantFailure() {
        String script = AppPermissionGrantService.buildScript(PKG);
        long grantLines = script.lines().filter(l -> l.contains("pm grant")).count();
        assertTrue(grantLines >= 1, "脚本必须包含 pm grant");
        script.lines().filter(l -> l.contains("pm grant"))
                .forEach(l -> assertTrue(l.contains("2>/dev/null"),
                        "每条 pm grant 必须吞掉 stderr，否则不存在的权限（实测退出码 255）会中断后续: " + l));
        assertTrue(script.contains("|| true"), "循环体必须有兜底，防止非零退出中断");
    }

    @Test
    @DisplayName("特殊权限走 appops")
    void shouldGrantSpecialPermissionsByAppops() {
        String script = AppPermissionGrantService.buildScript(PKG);
        assertTrue(script.contains("appops set " + PKG + " SYSTEM_ALERT_WINDOW allow"), "悬浮窗权限 pm grant 管不了");
        assertTrue(script.contains("appops set " + PKG + " WRITE_SETTINGS allow"), "修改系统设置权限走 appops");
    }

    // ---------- 6~8：开关与触发条件 ----------

    @Test
    @DisplayName("不传开关时默认授权")
    void shouldGrantByDefaultWhenFlagNull() {
        assertTrue(AppPermissionGrantService.shouldGrant(null, true),
                "autoGrantPermission=null 必须授权：安装即授权，调用方无需传参");
    }

    @Test
    @DisplayName("显式关闭时不授权")
    void shouldSkipWhenExplicitlyDisabled() {
        assertFalse(AppPermissionGrantService.shouldGrant(false, true),
                "显式 false 必须跳过，保留运维降级能力");
    }

    @Test
    @DisplayName("安装失败时不授权")
    void shouldSkipGrantWhenInstallFailed() {
        assertFalse(AppPermissionGrantService.shouldGrant(true, false),
                "安装失败不得再跑授权");
    }

    @Test
    @DisplayName("开关打开且安装成功时授权")
    void shouldGrantAfterSuccessfulInstall() {
        assertTrue(AppPermissionGrantService.shouldGrant(true, true),
                "安装成功 + 开关打开必须授权");
    }

    // ---------- 9：单台异常不影响其余 ----------

    @Test
    @DisplayName("单台 adb 异常不影响其他设备，且不外抛")
    void shouldContinueOtherDevicesWhenOneFails() {
        List<String> execd = new ArrayList<>();
        AppPermissionGrantService service = new AppPermissionGrantService() {
            @Override
            void ensureConnected(String adbTarget) {
                // 单测不真的连设备
            }

            @Override
            ExecResult execAdb(String deviceIp, String script, long timeoutMillis) throws IOException {
                execd.add(deviceIp);
                if ("10.0.0.1".equals(deviceIp)) {
                    throw new IOException("adb: device offline");
                }
                return ok();
            }
        };

        List<String> ips = new ArrayList<>();
        ips.add("10.0.0.1");   // 会抛异常
        ips.add("10.0.0.2");   // 必须仍然执行
        ips.add("");           // device_ip 为空，跳过
        ips.add(null);         // null，跳过

        service.grantForDeviceIps(ips, PKG);

        assertEquals(2, execd.size(), "第一台抛异常后第二台仍必须执行；空/null IP 跳过");
        assertTrue(execd.contains("10.0.0.2"), "第二台必须被授权");
        assertFalse(execd.contains(""), "device_ip 为空的设备必须跳过");
    }

    @Test
    @DisplayName("包名为空时不执行任何 adb")
    void shouldSkipWhenPackageNameBlank() {
        List<String> execd = new ArrayList<>();
        AppPermissionGrantService service = new AppPermissionGrantService() {
            @Override
            void ensureConnected(String adbTarget) {
                execd.add("connect:" + adbTarget);
            }

            @Override
            ExecResult execAdb(String deviceIp, String script, long timeoutMillis) {
                execd.add(deviceIp);
                return ok();
            }
        };
        service.grantForDeviceIps(List.of("10.0.0.1"), "  ");
        assertTrue(execd.isEmpty(), "包名为空不得执行授权");
    }

    @Test
    @DisplayName("授权前必须先 adb connect：安装脚本收尾会 disconnect")
    void shouldConnectBeforeGrant() {
        List<String> calls = new ArrayList<>();
        AppPermissionGrantService service = new AppPermissionGrantService() {
            @Override
            void ensureConnected(String adbTarget) {
                calls.add("connect:" + adbTarget);
            }

            @Override
            ExecResult execAdb(String deviceIp, String script, long timeoutMillis) {
                calls.add("grant:" + deviceIp);
                return ok();
            }
        };
        service.grantForDeviceIps(List.of("10.0.0.1:5555"), PKG);
        assertEquals(List.of("connect:10.0.0.1:5555", "grant:10.0.0.1:5555"), calls,
                "必须先 connect 再 grant，顺序颠倒会 device not found");
    }

    // ---------- 10：执行成功判定（复盘修复） ----------

    @Test
    @DisplayName("adb 报 device not found 时退出码为 0，必须判失败")
    void shouldFailWhenDeviceNotFound() {
        ExecResult r = new ExecResult(Boolean.TRUE,
                "adb.exe: device '10.0.0.9' not found");
        assertFalse(AppPermissionGrantService.isGranted(r),
                "退出码 0 + stderr 错误必须判失败，否则设备离线会被误报为授权成功");
    }

    @Test
    @DisplayName("静默成功（无输出）视为授权成功")
    void shouldPassWhenSilentSuccess() {
        assertTrue(AppPermissionGrantService.isGranted(new ExecResult(Boolean.TRUE, "")));
        assertTrue(AppPermissionGrantService.isGranted(new ExecResult(Boolean.TRUE, (String) null)));
    }

    @Test
    @DisplayName("states=false 一律失败")
    void shouldFailWhenProcessFails() {
        assertFalse(AppPermissionGrantService.isGranted(new ExecResult(Boolean.FALSE, "cmd failed")));
        assertFalse(AppPermissionGrantService.isGranted(null));
    }

    @Test
    @DisplayName("真实授权输出（含 warnings）视为成功")
    void shouldPassWithRealGrantOutput() {
        // pm grant 对已授权权限可能输出 Warning 而非静默
        assertTrue(AppPermissionGrantService.isGranted(new ExecResult(Boolean.TRUE,
                "Warning: permission android.permission.CAMERA is already granted.")));
    }

    // ---------- 11：入参契约 ----------

    @Test
    @DisplayName("服务入参暴露 autoGrantPermission 开关")
    void shouldExposeSwitchOnServiceParam() throws Exception {
        java.lang.reflect.Field f = cn.callfans.mobile.api.service.device.param
                .InstallApkToDevicesParam.class.getDeclaredField("autoGrantPermission");
        assertEquals(Boolean.class, f.getType(),
                "类型必须是 Boolean：包装类型才能用 null 表示「未传」，保证存量调用行为不变");
    }

    // ---------- helpers ----------

    private static ExecResult ok() {
        return new ExecResult(Boolean.TRUE, "Success");
    }
}

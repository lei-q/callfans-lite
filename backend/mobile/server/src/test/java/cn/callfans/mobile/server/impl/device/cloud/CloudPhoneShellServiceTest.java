package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.mobile.server.impl.device.cloud.vo.CloudScriptResultVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 云机命令执行服务的单元测试。
 * <p>
 * 这条路替代的是「应用自己连云机的 ADB」：云机的 adbd 只接一条传输，
 * 应用连一下就会把 RPA 那条顶掉，所以操作云机一律走开放平台的脚本接口。
 *
 * @author everyBody
 */
class CloudPhoneShellServiceTest {

    /**
     * 设备编号
     */
    private static final String DEVICE_ID = "1";

    /**
     * 磁盘挂载检查用的目录
     */
    private static final String DISK_PATH = "/sdcard/Movies";

    private CloudPhoneShellService service;

    private CloudPhoneScriptService scriptService;

    @BeforeEach
    void setUp() {
        service = new CloudPhoneShellService();
        scriptService = mock(CloudPhoneScriptService.class);
        ReflectionTestUtils.setField(service, "scriptService", scriptService);
    }

    @Test
    @DisplayName("目录存在时脚本判定成功，并且脚本里用的是白名单路径")
    void shouldDetectExistingDirectory() {
        when(scriptService.execute(any(), any(), any())).thenReturn(List.of(
                CloudScriptResultVO.builder()
                        .deviceId(DEVICE_ID)
                        .taskId("1001")
                        .exitCode(0)
                        .success(true)
                        .output("Directory exists\n")
                        .build()));

        assertTrue(service.diskExists(DEVICE_ID, DISK_PATH));

        ArgumentCaptor<String> scriptCaptor = ArgumentCaptor.forClass(String.class);
        verify(scriptService).execute(eq(List.of(DEVICE_ID)), scriptCaptor.capture(), any());
        assertTrue(scriptCaptor.getValue().contains("-d '/sdcard/Movies'"), scriptCaptor.getValue());
    }

    @Test
    @DisplayName("目录不存在时判定为失效")
    void shouldDetectMissingDirectory() {
        when(scriptService.execute(any(), any(), any())).thenReturn(List.of(
                CloudScriptResultVO.builder()
                        .deviceId(DEVICE_ID)
                        .taskId("1002")
                        .exitCode(1)
                        .success(false)
                        .remark("脚本执行失败，退出码 1")
                        .build()));

        assertFalse(service.diskExists(DEVICE_ID, DISK_PATH));
    }

    @Test
    @DisplayName("目录不合法时直接判为失效，脚本都不会提交")
    void shouldRejectUnsafePath() {
        assertFalse(service.diskExists(DEVICE_ID, "/sdcard/a b"));
        assertFalse(service.diskExists(DEVICE_ID, "/sdcard/x; rm -rf /"));
        assertFalse(service.diskExists(DEVICE_ID, "/sdcard/../etc"));
        assertFalse(service.diskExists(DEVICE_ID, "/sdcard/$(whoami)"));
        assertFalse(service.diskExists(DEVICE_ID, ""));

        verify(scriptService, never()).execute(any(), any(), any());
    }

    @Test
    @DisplayName("脚本被平台受理就算重启成功")
    void shouldRebootWhenAccepted() {
        when(scriptService.execute(any(), any(), any())).thenReturn(List.of(
                CloudScriptResultVO.builder()
                        .deviceId(DEVICE_ID)
                        .taskId("2001")
                        .success(false)
                        .remark("脚本任务还没有结束")
                        .build()));

        assertTrue(service.reboot(DEVICE_ID));

        ArgumentCaptor<String> scriptCaptor = ArgumentCaptor.forClass(String.class);
        verify(scriptService).execute(eq(List.of(DEVICE_ID)), scriptCaptor.capture(), any());
        assertTrue(scriptCaptor.getValue().contains("reboot"), scriptCaptor.getValue());
    }

    @Test
    @DisplayName("平台没受理脚本时重启失败")
    void shouldNotRebootWhenRejected() {
        when(scriptService.execute(any(), any(), any())).thenReturn(List.of(
                CloudScriptResultVO.builder()
                        .deviceId(DEVICE_ID)
                        .success(false)
                        .remark("云平台未受理该云机的脚本任务")
                        .build()));

        assertFalse(service.reboot(DEVICE_ID));
    }

    @Test
    @DisplayName("平台调用异常时不让异常往上抛")
    void shouldSwallowPlatformError() {
        when(scriptService.execute(any(), any(), any())).thenThrow(new RuntimeException("网关内部错误"));

        assertNull(service.execScript(DEVICE_ID, "echo hi", null));
        assertFalse(service.diskExists(DEVICE_ID, DISK_PATH));
        assertFalse(service.reboot(DEVICE_ID));
    }

    @Test
    @DisplayName("设备编号为空时不提交脚本")
    void shouldSkipWhenDeviceIdBlank() {
        assertNull(service.execScript(" ", "echo hi", null));
        verify(scriptService, never()).execute(any(), any(), any());
    }

    @Test
    @DisplayName("通用脚本入口把平台结果原样带回来")
    void shouldReturnRawResult() {
        CloudScriptResultVO expected = CloudScriptResultVO.builder()
                .deviceId(DEVICE_ID)
                .taskId("3001")
                .exitCode(0)
                .success(true)
                .output("hello\n")
                .build();
        when(scriptService.execute(any(), any(), any())).thenReturn(List.of(expected));

        CloudScriptResultVO result = service.execScript(DEVICE_ID, "echo hello", 30000);

        assertEquals(expected, result);
        verify(scriptService).execute(eq(List.of(DEVICE_ID)), eq("echo hello"), eq(30000));
    }

    @Test
    @DisplayName("建目录：目录名带中文也能拼进脚本")
    void shouldCreateDirWithChineseName() {
        when(scriptService.execute(any(), any(), any())).thenReturn(List.of(
                CloudScriptResultVO.builder()
                        .deviceId(DEVICE_ID)
                        .taskId("4001")
                        .exitCode(0)
                        .success(true)
                        .build()));

        assertTrue(service.createDir(DEVICE_ID, "/sdcard/Movies/账号_1120_01_01"));

        ArgumentCaptor<String> scriptCaptor = ArgumentCaptor.forClass(String.class);
        verify(scriptService).execute(eq(List.of(DEVICE_ID)), scriptCaptor.capture(), any());
        assertTrue(scriptCaptor.getValue().contains("mkdir -p '/sdcard/Movies/账号_1120_01_01'"),
                scriptCaptor.getValue());
    }

    @Test
    @DisplayName("建目录：路径不合法时脚本都不提交")
    void shouldRejectUnsafeDirPath() {
        assertFalse(service.createDir(DEVICE_ID, "/sdcard/../etc"));
        assertFalse(service.createDir(DEVICE_ID, "relative/path"));
        assertFalse(service.createDir(DEVICE_ID, "/sdcard/a b" + (char) 10 + "rm -rf /"));
        assertFalse(service.createDir(DEVICE_ID, ""));

        verify(scriptService, never()).execute(any(), any(), any());
    }

    @Test
    @DisplayName("建目录：路径里的空格与分号被单引号包住，不会被 shell 拆开")
    void shouldQuoteDirPath() {
        when(scriptService.execute(any(), any(), any())).thenReturn(List.of(
                CloudScriptResultVO.builder()
                        .deviceId(DEVICE_ID)
                        .taskId("4002")
                        .exitCode(0)
                        .success(true)
                        .build()));

        assertTrue(service.createDir(DEVICE_ID, "/sdcard/Movies/a b;rm -rf /"));

        ArgumentCaptor<String> scriptCaptor = ArgumentCaptor.forClass(String.class);
        verify(scriptService).execute(eq(List.of(DEVICE_ID)), scriptCaptor.capture(), any());
        assertTrue(scriptCaptor.getValue().contains("mkdir -p '/sdcard/Movies/a b;rm -rf /'"),
                scriptCaptor.getValue());
    }

    @Test
    @DisplayName("设置文件时间并刷新索引：所有文件合成一次脚本")
    void shouldApplyFileTimesAndRefreshIndex() {
        when(scriptService.execute(any(), any(), any())).thenReturn(List.of(
                CloudScriptResultVO.builder()
                        .deviceId(DEVICE_ID)
                        .taskId("5001")
                        .exitCode(0)
                        .success(true)
                        .build()));

        Map<String, LocalDateTime> fileTimes = new LinkedHashMap<>();
        fileTimes.put("/sdcard/Movies/IMG_1.jpg", LocalDateTime.of(2026, 11, 20, 15, 30, 45));
        fileTimes.put("/sdcard/Movies/IMG_2.jpg", LocalDateTime.of(2026, 11, 20, 15, 30, 46));

        assertTrue(service.applyFileTimesAndRefreshIndex(DEVICE_ID, fileTimes, "/sdcard/Movies/"));

        ArgumentCaptor<String> scriptCaptor = ArgumentCaptor.forClass(String.class);
        verify(scriptService).execute(eq(List.of(DEVICE_ID)), scriptCaptor.capture(), any());
        String script = scriptCaptor.getValue();
        assertTrue(script.contains("touch -t 20261120153045 '/sdcard/Movies/IMG_1.jpg'"), script);
        assertTrue(script.contains("touch -t 20261120153046 '/sdcard/Movies/IMG_2.jpg'"), script);
        assertTrue(script.contains("MEDIA_SCANNER_SCAN_FILE"), script);
        // 优先按绝对时间戳设置，云机时区跟标准服务不一样时也不会差几个小时
        assertTrue(script.contains("touch -d '@" + epochOf("2026-11-20T15:30:45") + "'"), script);
        assertTrue(script.contains("file:///sdcard/Movies/IMG_1.jpg"), script);
        assertTrue(script.contains("MEDIA_MOUNTED"), script);
    }

    /**
     * 换算 Unix 时间戳，跟生产代码一个口径。
     *
     * @param time 本地时间
     * @return Unix 时间戳（秒）
     */
    private static long epochOf(String time) {
        return LocalDateTime.parse(time).atZone(ZoneId.systemDefault()).toEpochSecond();
    }

    @Test
    @DisplayName("文件没设上时间时判定为失败")
    void shouldFailWhenTouchFailed() {
        when(scriptService.execute(any(), any(), any())).thenReturn(List.of(
                CloudScriptResultVO.builder()
                        .deviceId(DEVICE_ID)
                        .taskId("5002")
                        .exitCode(0)
                        .success(true)
                        .output("TOUCH_FAILED:0\n")
                        .build()));

        Map<String, LocalDateTime> fileTimes = new LinkedHashMap<>();
        fileTimes.put("/sdcard/Movies/IMG_1.jpg", LocalDateTime.of(2026, 11, 20, 15, 30, 45));

        assertFalse(service.applyFileTimesAndRefreshIndex(DEVICE_ID, fileTimes, "/sdcard/Movies/"));
    }

    @Test
    @DisplayName("文件在云机里不存在时判定为失败")
    void shouldFailWhenFileMissing() {
        when(scriptService.execute(any(), any(), any())).thenReturn(List.of(
                CloudScriptResultVO.builder()
                        .deviceId(DEVICE_ID)
                        .taskId("5003")
                        .exitCode(0)
                        .success(true)
                        .output("FILE_MISSING:0\n")
                        .build()));

        Map<String, LocalDateTime> fileTimes = new LinkedHashMap<>();
        fileTimes.put("/sdcard/Movies/IMG_1.jpg", LocalDateTime.of(2026, 11, 20, 15, 30, 45));

        assertFalse(service.applyFileTimesAndRefreshIndex(DEVICE_ID, fileTimes, "/sdcard/Movies/"));
    }
}

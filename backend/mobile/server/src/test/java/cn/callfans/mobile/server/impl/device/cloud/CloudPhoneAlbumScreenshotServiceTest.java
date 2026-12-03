package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudAlbumScreenshotVO;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudScriptResultVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 云机截图入相册服务的单元测试。
 * <p>
 * 覆盖脚本拼装、结果解析、目录白名单与失败场景。
 *
 * @author everyBody
 */
class CloudPhoneAlbumScreenshotServiceTest {

    /**
     * 设备编号
     */
    private static final String DEVICE_ID = "1";

    /**
     * 云机编号
     */
    private static final String PHONE_CODE = "P-1";

    private CloudPhoneAlbumScreenshotService service;

    private CloudPhoneScriptService scriptService;

    @BeforeEach
    void setUp() {
        service = new CloudPhoneAlbumScreenshotService();
        scriptService = mock(CloudPhoneScriptService.class);
        ReflectionTestUtils.setField(service, "scriptService", scriptService);
        ReflectionTestUtils.setField(service, "albumDir", "/sdcard/DCIM/Camera");
        ReflectionTestUtils.setField(service, "defaultTimeoutMs", 60000);
    }

    @Test
    @DisplayName("截图入相册：脚本在云机里执行 screencap，并把保存路径解析出来")
    void shouldScreenshotToAlbum() {
        when(scriptService.execute(any(), any(), anyInt())).thenReturn(List.of(
                CloudScriptResultVO.builder()
                        .deviceId(DEVICE_ID)
                        .phoneCode(PHONE_CODE)
                        .taskId("3001")
                        .exitCode(0)
                        .success(true)
                        .output("SAVED:/sdcard/DCIM/Camera/screenshot_20261112_101530.png:104857\n")
                        .build()));

        List<CloudAlbumScreenshotVO> results = service.screenshot(List.of(DEVICE_ID), null, null);

        assertEquals(1, results.size());
        CloudAlbumScreenshotVO result = results.get(0);
        assertEquals(DEVICE_ID, result.getDeviceId());
        assertEquals(PHONE_CODE, result.getPhoneCode());
        assertEquals("3001", result.getTaskId());
        assertEquals("/sdcard/DCIM/Camera/screenshot_20261112_101530.png", result.getFilePath());
        assertEquals("screenshot_20261112_101530.png", result.getFileName());
        assertEquals(104857L, result.getFileSize());
        assertTrue(result.getSuccess());

        ArgumentCaptor<String> scriptCaptor = ArgumentCaptor.forClass(String.class);
        verify(scriptService).execute(eq(List.of(DEVICE_ID)), scriptCaptor.capture(), eq(60000));
        String script = scriptCaptor.getValue();
        assertTrue(script.contains("screencap -p $FILE"), script);
        assertTrue(script.contains("DIR='/sdcard/DCIM/Camera'"), script);
        assertTrue(script.contains("MEDIA_SCANNER_SCAN_FILE"), script);
    }

    @Test
    @DisplayName("可以指定相册目录")
    void shouldUseGivenDirectory() {
        when(scriptService.execute(any(), any(), anyInt())).thenReturn(List.of(
                CloudScriptResultVO.builder()
                        .deviceId(DEVICE_ID)
                        .phoneCode(PHONE_CODE)
                        .taskId("3002")
                        .exitCode(0)
                        .success(true)
                        .output("SAVED:/sdcard/Pictures/a.png:10\n")
                        .build()));

        service.screenshot(List.of(DEVICE_ID), "/sdcard/Pictures", 30000);

        ArgumentCaptor<String> scriptCaptor = ArgumentCaptor.forClass(String.class);
        verify(scriptService).execute(any(), scriptCaptor.capture(), eq(30000));
        assertTrue(scriptCaptor.getValue().contains("DIR='/sdcard/Pictures'"), scriptCaptor.getValue());
    }

    @Test
    @DisplayName("screencap 失败时返回失败原因")
    void shouldFailWhenScreencapFailed() {
        when(scriptService.execute(any(), any(), anyInt())).thenReturn(List.of(
                CloudScriptResultVO.builder()
                        .deviceId(DEVICE_ID)
                        .phoneCode(PHONE_CODE)
                        .taskId("3003")
                        .exitCode(1)
                        .success(false)
                        .remark("脚本执行失败")
                        .output("SCREENCAP_FAILED:1\n")
                        .build()));

        CloudAlbumScreenshotVO result = service.screenshot(List.of(DEVICE_ID), null, null).get(0);

        assertFalse(result.getSuccess());
        assertTrue(result.getRemark().contains("screencap"), result.getRemark());
    }

    @Test
    @DisplayName("脚本没回显保存路径时算失败")
    void shouldFailWhenNoSavedPath() {
        when(scriptService.execute(any(), any(), anyInt())).thenReturn(List.of(
                CloudScriptResultVO.builder()
                        .deviceId(DEVICE_ID)
                        .phoneCode(PHONE_CODE)
                        .taskId("3004")
                        .exitCode(0)
                        .success(true)
                        .output("mkdir: can't create directory\n")
                        .build()));

        CloudAlbumScreenshotVO result = service.screenshot(List.of(DEVICE_ID), null, null).get(0);

        assertFalse(result.getSuccess());
        assertTrue(result.getRemark().contains("没拿到保存路径"), result.getRemark());
    }

    @Test
    @DisplayName("相册目录必须是 /sdcard/ 下的安全路径，非法目录直接报错")
    void shouldRejectIllegalDirectory() {
        assertThrows(BusinessException.class,
                () -> service.screenshot(List.of(DEVICE_ID), "/data/local/tmp", null));
        assertThrows(BusinessException.class,
                () -> service.screenshot(List.of(DEVICE_ID), "/sdcard/x; rm -rf /", null));
        assertThrows(BusinessException.class,
                () -> service.screenshot(List.of(DEVICE_ID), "/sdcard/$(whoami)", null));
        assertThrows(BusinessException.class,
                () -> service.screenshot(List.of(DEVICE_ID), "/sdcard/../etc", null));
        assertThrows(BusinessException.class,
                () -> service.screenshot(List.of(DEVICE_ID), "/sdcard/a b", null));
    }
}

package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.mobile.server.impl.device.cloud.vo.CloudFilePushResultVO;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudMaterialFile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 云机素材推送服务的单元测试。
 * <p>
 * 云机推素材走的是「本地文件 → 云平台租户文件 → 平台推进云机 → 脚本设时间刷索引」，
 * 不再走本地 adb push。
 *
 * @author everyBody
 */
class CloudPhoneMaterialPushServiceTest {

    /**
     * 设备编号
     */
    private static final String DEVICE_ID = "1";

    /**
     * 素材文件名
     */
    private static final String FILE_NAME = "IMG_1.jpg";

    /**
     * 素材目录名（带中文账号名）
     */
    private static final String FOLDER_NAME = "账号_1120_01_01";

    private CloudPhoneMaterialPushService service;

    private CloudFilePushService filePushService;

    private CloudTenantFileUploader tenantFileUploader;

    private CloudPhoneShellService shellService;

    @BeforeEach
    void setUp() {
        service = new CloudPhoneMaterialPushService();
        filePushService = mock(CloudFilePushService.class);
        tenantFileUploader = mock(CloudTenantFileUploader.class);
        shellService = mock(CloudPhoneShellService.class);

        ReflectionTestUtils.setField(service, "filePushService", filePushService);
        ReflectionTestUtils.setField(service, "tenantFileUploader", tenantFileUploader);
        ReflectionTestUtils.setField(service, "shellService", shellService);
        ReflectionTestUtils.setField(service, "tenantPathPrefix", "/material");
        ReflectionTestUtils.setField(service, "uploadWaitMs", 1000L);
    }

    @Test
    @DisplayName("素材推进云机：先上传成租户文件再由平台推送，最后设时间刷索引")
    void shouldPushMaterialThroughCloudPlatform() throws Exception {
        Path local = Files.createTempFile("material", ".jpg");
        Files.write(local, new byte[]{1, 2, 3});
        when(shellService.createDir(any(), any())).thenReturn(true);
        LocalDateTime fileTime = LocalDateTime.of(2026, 11, 20, 15, 30, 45);
        when(tenantFileUploader.ensureTenantFile(any(), anyLong(), anyString(), anyString(), anyString(),
                anyString(), anyLong())).thenReturn("file-tid-1");
        when(filePushService.pushExisting(eq(List.of(DEVICE_ID)), eq("file-tid-1"), isNull(), isNull(),
                eq("/sdcard/Movies/" + FILE_NAME))).thenReturn(List.of(
                        CloudFilePushResultVO.builder()
                                .deviceId(DEVICE_ID)
                                .destination("/sdcard/Movies/" + FILE_NAME)
                                .success(true)
                                .build()));
        when(shellService.applyFileTimesAndRefreshIndex(eq(DEVICE_ID), any(), eq("/sdcard/Movies/")))
                .thenReturn(true);

        List<CloudMaterialFile> materials = List.of(CloudMaterialFile.builder()
                .localPath(local.toString())
                .fileName(FILE_NAME)
                .fileTime(fileTime)
                .build());

        assertTrue(service.pushMaterials(DEVICE_ID, FOLDER_NAME, materials));

        // 目录要先建出来
        verify(shellService).createDir(DEVICE_ID, "/sdcard/Movies/" + FOLDER_NAME);
        // 平台推进云机的目标路径是完整文件路径
        verify(filePushService).pushExisting(List.of(DEVICE_ID), "file-tid-1", null, null,
                "/sdcard/Movies/" + FILE_NAME);

        ArgumentCaptor<Map<String, LocalDateTime>> timesCaptor = ArgumentCaptor.forClass(Map.class);
        verify(shellService).applyFileTimesAndRefreshIndex(eq(DEVICE_ID), timesCaptor.capture(),
                eq("/sdcard/Movies/"));
        assertEquals(fileTime, timesCaptor.getValue().get("/sdcard/Movies/" + FILE_NAME));
    }

    @Test
    @DisplayName("平台推送失败时判定为失败，并且不再设置文件时间")
    void shouldFailWhenPushFailed() throws Exception {
        Path local = Files.createTempFile("material", ".jpg");
        Files.write(local, new byte[]{1, 2, 3});
        when(tenantFileUploader.ensureTenantFile(any(), anyLong(), anyString(), anyString(), anyString(),
                anyString(), anyLong())).thenReturn("file-tid-1");
        when(shellService.createDir(any(), any())).thenReturn(true);
        when(filePushService.pushExisting(any(), any(), any(), any(), any())).thenReturn(List.of(
                CloudFilePushResultVO.builder()
                        .deviceId(DEVICE_ID)
                        .success(false)
                        .remark("平台报错了")
                        .build()));

        List<CloudMaterialFile> materials = List.of(CloudMaterialFile.builder()
                .localPath(local.toString())
                .fileName(FILE_NAME)
                .fileTime(LocalDateTime.of(2026, 11, 20, 15, 30, 45))
                .build());

        assertFalse(service.pushMaterials(DEVICE_ID, FOLDER_NAME, materials));

        verify(shellService, never()).applyFileTimesAndRefreshIndex(any(), any(), any());
    }

    @Test
    @DisplayName("本地素材文件不存在时跳过这个文件")
    void shouldSkipWhenLocalFileMissing() {
        List<CloudMaterialFile> materials = List.of(CloudMaterialFile.builder()
                .localPath("/tmp/not-exists-" + System.currentTimeMillis() + ".jpg")
                .fileName(FILE_NAME)
                .fileTime(LocalDateTime.of(2026, 11, 20, 15, 30, 45))
                .build());

        assertFalse(service.pushMaterials(DEVICE_ID, FOLDER_NAME, materials));

        verify(filePushService, never()).pushExisting(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("没有素材时什么都不做")
    void shouldDoNothingWhenNoMaterial() {
        assertTrue(service.pushMaterials(DEVICE_ID, FOLDER_NAME, List.of()));

        verify(shellService, never()).createDir(any(), any());
        verify(filePushService, never()).pushExisting(any(), any(), any(), any(), any());
    }
}

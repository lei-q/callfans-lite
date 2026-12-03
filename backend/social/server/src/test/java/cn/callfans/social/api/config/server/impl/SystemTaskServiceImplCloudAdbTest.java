package cn.callfans.social.api.config.server.impl;

import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.mobile.server.impl.device.cloud.CloudDeviceRpaAddressResolver;
import cn.callfans.mobile.server.impl.device.cloud.CloudPhoneLocalAdbGuard;
import cn.callfans.mobile.server.impl.device.cloud.CloudPhoneMaterialPushService;
import cn.callfans.mobile.server.impl.device.cloud.CloudPhoneShellService;
import cn.callfans.social.api.config.api.dto.forest.body.RunJobBody;
import cn.callfans.social.api.config.api.dto.task.TaskDTO;
import cn.callfans.social.api.config.api.entities.DynamicForm;
import cn.callfans.social.api.config.api.entities.SystemTask;
import cn.callfans.social.api.config.api.enums.MobileTaskCategory;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import com.gy.android.cmd.AdbCmd;
import com.gy.android.cmd.ConnectCmd;
import com.gy.android.cmd.CreateDirToPhoneCmd;
import com.gy.android.cmd.PushUrlToPhoneCmd;
import com.gy.android.cmd.RefreshFileIndexToPhoneCmd;
import com.gy.android.cmdexec.local.ExecLocal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 任务下发时不能占用云机 ADB 名额的单元测试。
 * <p>
 * 云机的 adbd 只接一条传输，后端应用自己 {@code adb connect} 一次就把 RPA 那条顶掉，
 * RPA 侧设备立刻变 {@code offline}、Appium 报「找不到设备」。
 * 所以只建通道模式下：云机不下发任务时不再本地 connect，FT 的磁盘检查/重启改走开放平台脚本接口。
 *
 * @author everyBody
 */
class SystemTaskServiceImplCloudAdbTest {

    /**
     * 设备编号
     */
    private static final String DEVICE_ID = "1";

    /**
     * 板卡 id
     */
    private static final Long ARM_ID = 9L;

    /**
     * 云机在 RPA 侧的地址（执行 IP + 隧道端口）
     */
    private static final String RPA_ADDRESS = "172.25.0.30:6155";

    /**
     * FT 任务检查的磁盘目录
     */
    private static final String DISK_PATH = "/sdcard/Movies";

    private SystemTaskServiceImpl service;

    private IMobileDeviceService mobileDeviceService;

    private CloudDeviceRpaAddressResolver addressResolver;

    private CloudPhoneShellService shellService;

    private CloudPhoneLocalAdbGuard localAdbGuard;

    private CloudPhoneMaterialPushService materialPushService;

    /**
     * 当前准备的设备
     */
    private MobileDevice device;

    @BeforeEach
    void setUp() {
        service = new SystemTaskServiceImpl();
        mobileDeviceService = mock(IMobileDeviceService.class);
        addressResolver = mock(CloudDeviceRpaAddressResolver.class);
        shellService = mock(CloudPhoneShellService.class);
        localAdbGuard = mock(CloudPhoneLocalAdbGuard.class);
        materialPushService = mock(CloudPhoneMaterialPushService.class);

        ReflectionTestUtils.setField(service, "mobileDeviceService", mobileDeviceService);
        ReflectionTestUtils.setField(service, "accountRepository", mock(AccountRepository.class));
        ReflectionTestUtils.setField(service, "cloudDeviceRpaAddressResolver", addressResolver);
        ReflectionTestUtils.setField(service, "cloudPhoneShellService", shellService);
        ReflectionTestUtils.setField(service, "cloudPhoneLocalAdbGuard", localAdbGuard);
        ReflectionTestUtils.setField(service, "cloudPhoneMaterialPushService", materialPushService);
    }

    @Test
    @DisplayName("云机下发任务：不再本地 adb connect，连接交给 RPA 发起")
    void shouldNotConnectLocalAdbForCloudPhone() {
        arrangeCloudPhone();
        when(localAdbGuard.localAdbForbidden(any())).thenReturn(true);

        try (MockedStatic<ExecLocal> execLocal = mockStatic(ExecLocal.class)) {
            RunJobBody body = service.createRunJobBody(DEVICE_ID, form(MobileTaskCategory.YH),
                    new TaskDTO(), new SystemTask());

            // 下发给 RPA 的地址不变
            assertEquals(List.of(RPA_ADDRESS), body.getPhones_run());
            // 关键：没有本地 adb connect
            execLocal.verify(() -> ExecLocal.execCommand(any(AdbCmd.class)), never());
        }
    }

    @Test
    @DisplayName("云机 FT 任务：磁盘检查与重启走开放平台脚本接口，不碰本地 adb")
    void shouldUseScriptApiForCloudPhoneFtTask() {
        arrangeCloudPhone();
        when(localAdbGuard.localAdbForbidden(any())).thenReturn(true);
        when(shellService.diskExists(eq(DEVICE_ID), eq(DISK_PATH))).thenReturn(true);

        try (MockedStatic<ExecLocal> execLocal = mockStatic(ExecLocal.class)) {
            service.createRunJobBody(DEVICE_ID, form(MobileTaskCategory.FT), new TaskDTO(), new SystemTask());

            verify(shellService).diskExists(DEVICE_ID, DISK_PATH);
            verify(shellService, never()).reboot(any());
            execLocal.verify(() -> ExecLocal.execCommand(any(AdbCmd.class)), never());
        }
    }

    @Test
    @DisplayName("实体机：照旧本地 adb connect")
    void shouldStillConnectLocalAdbForRealDevice() {
        MobileDevice device = new MobileDevice();
        device.setId(1L);
        device.setArmId(ARM_ID);
        device.setIsRealPhone(Boolean.TRUE.toString());
        device.setSerialNumber("emulator-5554");
        when(mobileDeviceService.getById(DEVICE_ID)).thenReturn(device);
        when(localAdbGuard.localAdbForbidden(any())).thenReturn(false);

        try (MockedStatic<ExecLocal> execLocal = mockStatic(ExecLocal.class)) {
            RunJobBody body = service.createRunJobBody(DEVICE_ID, form(MobileTaskCategory.YH),
                    new TaskDTO(), new SystemTask());

            assertEquals(List.of("emulator-5554"), body.getPhones_run());
            execLocal.verify(() -> ExecLocal.execCommand(any(ConnectCmd.class)));
        }
    }

    @Test
    @DisplayName("云机 FT 任务：素材推进云平台，不再本地 adb push / 广播")
    void shouldPushMaterialViaCloudApiForCloudPhone() {
        arrangeCloudPhone();
        SystemTask task = new SystemTask();
        task.setId("task-1");
        task.setProgramCategory(MobileTaskCategory.FT);
        task.setTaskData(Map.of(
                "folder", "账号_1120_01_01",
                "file", List.of(Map.of("fileUrl", "social/oss/view/material.jpg"))));
        when(materialPushService.pushMaterials(any(), any(), any())).thenReturn(true);

        try (MockedStatic<ExecLocal> execLocal = mockStatic(ExecLocal.class)) {
            assertTrue(service.pushMaterialToDevice(task, device));

            // 关键：没有本地 adb 建目录、推文件、刷媒体索引
            execLocal.verify(() -> ExecLocal.execCommand(any(CreateDirToPhoneCmd.class)), never());
            execLocal.verify(() -> ExecLocal.execCommand(any(PushUrlToPhoneCmd.class)), never());
            execLocal.verify(() -> ExecLocal.execCommand(any(RefreshFileIndexToPhoneCmd.class)), never());
            execLocal.verify(() -> ExecLocal.execCommand(any(ConnectCmd.class)), never());
            // 素材交给云平台推送
            verify(materialPushService).pushMaterials(eq("1"), eq("账号_1120_01_01"), any());
        }
    }

    /**
     * 准备一台云机。
     */
    private void arrangeCloudPhone() {
        device = new MobileDevice();
        device.setId(1L);
        device.setArmId(ARM_ID);
        device.setIsRealPhone(Boolean.FALSE.toString());
        device.setDeviceIp("10.128.58.14");
        device.setDeviceCode("P-1");
        when(mobileDeviceService.getById(DEVICE_ID)).thenReturn(device);
        when(addressResolver.resolve(device)).thenReturn(RPA_ADDRESS);
        when(addressResolver.isCloudArm(ARM_ID)).thenReturn(true);
    }

    /**
     * 构造一个只有任务类型、表单为空的应用功能。
     *
     * @param category 任务类型
     * @return 应用功能
     */
    private static DynamicForm form(MobileTaskCategory category) {
        DynamicForm form = new DynamicForm();
        form.setProgramName("测试任务");
        form.setScriptId("1");
        form.setProgramCategory(category);
        form.setApplicationManagementId("1");
        form.setForm(List.of());
        return form;
    }
}

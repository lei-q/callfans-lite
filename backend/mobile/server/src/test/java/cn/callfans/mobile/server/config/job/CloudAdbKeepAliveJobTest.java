package cn.callfans.mobile.server.config.job;

import cn.callfans.mobile.server.impl.device.cloud.CloudAdbTunnelManager;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudPhoneDeviceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 云机 ADB 通道保活任务的开关测试。
 * <p>
 * 任务总开关（{@code callfans.cloud.adb.keep-alive-job-enabled}）关闭时，
 * 这个实例不建立也不维护云机 ADB 通道：不查云机列表、不建通道、不续期保活。
 *
 * @author everyBody
 */
class CloudAdbKeepAliveJobTest {

    private CloudAdbKeepAliveJob job;

    private CloudAdbTunnelManager tunnelManager;

    private CloudPhoneDeviceService cloudPhoneDeviceService;

    @BeforeEach
    void setUp() {
        job = new CloudAdbKeepAliveJob();
        tunnelManager = mock(CloudAdbTunnelManager.class);
        cloudPhoneDeviceService = mock(CloudPhoneDeviceService.class);
        ReflectionTestUtils.setField(job, "tunnelManager", tunnelManager);
        ReflectionTestUtils.setField(job, "cloudPhoneDeviceService", cloudPhoneDeviceService);
        ReflectionTestUtils.setField(job, "enabled", true);
        ReflectionTestUtils.setField(job, "autoEnsure", true);
        // 应用已完全启动，否则任务会在就绪判断那里直接返回
        ReflectionTestUtils.setField(job, "applicationReady", true);
    }

    @Test
    @DisplayName("开关关闭：整轮不执行，不查云机列表也不保活")
    void shouldDoNothingWhenJobDisabled() {
        ReflectionTestUtils.setField(job, "keepAliveJobEnabled", false);

        job.keepAlive();

        verifyNoInteractions(cloudPhoneDeviceService);
        verifyNoInteractions(tunnelManager);
    }

    @Test
    @DisplayName("开关关闭：应用启动回调也不建通道")
    void shouldNotStartWhenJobDisabled() {
        ReflectionTestUtils.setField(job, "keepAliveJobEnabled", false);

        job.onApplicationReady();

        verify(cloudPhoneDeviceService, never()).listAllPhones();
        verify(tunnelManager, never()).refreshTunnels();
    }

    @Test
    @DisplayName("开关打开：查云机列表并执行保活")
    void shouldKeepAliveWhenJobEnabled() {
        ReflectionTestUtils.setField(job, "keepAliveJobEnabled", true);
        when(cloudPhoneDeviceService.listAllPhones()).thenReturn(List.of());

        job.keepAlive();

        verify(cloudPhoneDeviceService).listAllPhones();
        verify(tunnelManager).refreshTunnels();
    }

    @Test
    @DisplayName("开关打开但应用没完全启动：不建通道")
    void shouldNotKeepAliveBeforeApplicationReady() {
        ReflectionTestUtils.setField(job, "keepAliveJobEnabled", true);
        ReflectionTestUtils.setField(job, "applicationReady", false);

        job.keepAlive();

        verify(cloudPhoneDeviceService, never()).listAllPhones();
        verify(tunnelManager, never()).refreshTunnels();
    }

    @Test
    @DisplayName("开关关闭时完全不碰隧道")
    void shouldNotTouchTunnelWhenDisabled() {
        ReflectionTestUtils.setField(job, "keepAliveJobEnabled", false);

        job.keepAlive();

        verifyNoInteractions(tunnelManager);
        verify(cloudPhoneDeviceService, never()).listAllPhones();
    }
}

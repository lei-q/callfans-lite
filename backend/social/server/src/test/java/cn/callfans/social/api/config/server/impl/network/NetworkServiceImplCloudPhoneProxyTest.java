package cn.callfans.social.api.config.server.impl.network;

import cn.callfans.framework.cache.RedisUtil;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.mobile.server.impl.device.cloud.CloudPhoneProxyService;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudProxyResultVO;
import cn.callfans.social.api.config.api.dto.network.MobileNetworkProxyDTO;
import cn.callfans.social.api.config.api.dto.network.MobileNetworkUnbindDTO;
import cn.callfans.social.api.config.api.entities.MobileNetwork;
import cn.callfans.social.api.config.api.entities.MobileNetworkAssociation;
import cn.callfans.social.api.config.api.enums.MobileNetworkEnum;
import cn.callfans.social.api.config.api.enums.ProtocolTypeEnum;
import cn.callfans.social.api.config.api.repository.MobileNetworkAssRepository;
import cn.callfans.social.api.config.api.repository.MobileNetworkRepository;
import cn.callfans.social.api.config.server.forest.ProxyClient;
import cn.callfans.social.api.config.server.forest.RouteManager;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.context.MessageSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.Serializable;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 云机代理启停兼容性的单元测试。
 * <p>
 * 覆盖：芯片类型为 {@code CLOUD_PHONE} 的设备，开启/关闭代理都走云 IaaS 开放平台，
 * 而不是落到「不支持代理」的失败分支。
 *
 * @author everyBody
 */
class NetworkServiceImplCloudPhoneProxyTest {

    /**
     * 设备编号
     */
    private static final String DEVICE_ID = "1";

    /**
     * 云机编号
     */
    private static final String PHONE_CODE = "P-1";

    /**
     * 代理主机
     */
    private static final String HOST = "203.0.113.10";

    /**
     * 代理端口
     */
    private static final int PORT = 1080;

    private NetworkServiceImpl service;

    private MobileNetworkRepository networkRepository;

    private MobileNetworkAssRepository assRepository;

    private IMobileDeviceService mobileDeviceService;

    private CloudPhoneProxyService cloudPhoneProxyService;

    @BeforeEach
    void setUp() {
        service = new NetworkServiceImpl();
        networkRepository = mock(MobileNetworkRepository.class);
        assRepository = mock(MobileNetworkAssRepository.class);
        mobileDeviceService = mock(IMobileDeviceService.class);
        cloudPhoneProxyService = mock(CloudPhoneProxyService.class);

        ReflectionTestUtils.setField(service, "mobileNetworkRepository", networkRepository);
        ReflectionTestUtils.setField(service, "mobileNetworkAssRepository", assRepository);
        ReflectionTestUtils.setField(service, "mobileDeviceService", mobileDeviceService);
        ReflectionTestUtils.setField(service, "cloudPhoneProxyService", cloudPhoneProxyService);
        ReflectionTestUtils.setField(service, "redisUtil", mock(RedisUtil.class));
        ReflectionTestUtils.setField(service, "messageSource", mock(MessageSource.class));
    }

    @Test
    @DisplayName("云机开启代理：走云平台接口，不再落到「不支持代理」")
    void shouldStartProxyOnCloudPlatform() {
        arrangeNetwork();
        when(cloudPhoneProxyService.startProxy(any(), any(), any(), anyInt(), any(), any()))
                .thenReturn(List.of(CloudProxyResultVO.builder()
                        .deviceId(DEVICE_ID)
                        .phoneCode(PHONE_CODE)
                        .taskId("32015-1")
                        .success(Boolean.TRUE)
                        .build()));

        service.updateProxy(proxyDto(Boolean.TRUE));

        verify(cloudPhoneProxyService).startProxy(eq(List.of(DEVICE_ID)), eq("SOCKS5"),
                eq(HOST), eq(PORT), eq("user"), eq("pass"));
    }

    @Test
    @DisplayName("云机关闭代理：走云平台接口")
    void shouldStopProxyOnCloudPlatform() {
        arrangeNetwork();
        when(cloudPhoneProxyService.stopProxy(any())).thenReturn(List.of(CloudProxyResultVO.builder()
                .deviceId(DEVICE_ID)
                .phoneCode(PHONE_CODE)
                .taskId("32016-1")
                .success(Boolean.TRUE)
                .build()));

        service.disableProxy(proxyDto(Boolean.FALSE));

        verify(cloudPhoneProxyService).stopProxy(eq(List.of(DEVICE_ID)));
    }

    @Test
    @DisplayName("云机代理按设备编号查设备，不依赖平台内网 IP")
    void shouldResolveCloudDeviceByDeviceId() {
        arrangeNetwork();
        when(cloudPhoneProxyService.startProxy(any(), any(), any(), anyInt(), any(), any()))
                .thenReturn(List.of(CloudProxyResultVO.builder()
                        .deviceId(DEVICE_ID)
                        .phoneCode(PHONE_CODE)
                        .success(Boolean.TRUE)
                        .build()));

        service.updateProxy(proxyDto(Boolean.TRUE));

        verify(mobileDeviceService).listByDeviceIds(eq(List.of(DEVICE_ID)));
        verify(mobileDeviceService, never()).getDeviceByIp(anyString());
    }

    @Test
    @DisplayName("云机批次不做平台侧出口 IP 预检：云机代理可用性由云平台预探测负责")
    void shouldSkipPlatformPrecheckForCloudPhone() {
        arrangeNetwork();
        ProxyClient proxyClient = mock(ProxyClient.class);
        ReflectionTestUtils.setField(service, "proxyClient", proxyClient);
        // 预检开关打开：实体机批次这时取不到出口 IP 就会直接中止下发
        ReflectionTestUtils.setField(service, "proxyPrecheckRequired", true);
        when(cloudPhoneProxyService.startProxy(any(), any(), any(), anyInt(), any(), any()))
                .thenReturn(List.of(CloudProxyResultVO.builder()
                        .deviceId(DEVICE_ID)
                        .phoneCode(PHONE_CODE)
                        .success(Boolean.TRUE)
                        .build()));

        service.updateProxy(proxyDto(Boolean.TRUE));

        // 云机跑在云平台容器里，本服务容器到代理通不通不代表云机通不通，不该用它来判
        verify(proxyClient, never()).testProxy(anyString(), anyInt(), anyString());
        verify(proxyClient, never()).testProxyWithAuth(anyString(), anyInt(), anyString(), anyString(), anyString());
        verify(cloudPhoneProxyService).startProxy(eq(List.of(DEVICE_ID)), eq("SOCKS5"),
                eq(HOST), eq(PORT), eq("user"), eq("pass"));
    }

    @Test
    @DisplayName("实体机批次仍然做平台侧出口 IP 预检，取不到就中止下发")
    void shouldStillPrecheckForNonCloudDevice() {
        arrangeNetwork();
        // 换成实体机芯片：这时预检要照常做
        when(assRepository.getChipCodeByDeviceId(DEVICE_ID)).thenReturn("ARM_3588");
        ProxyClient proxyClient = mock(ProxyClient.class);
        ReflectionTestUtils.setField(service, "proxyClient", proxyClient);
        ReflectionTestUtils.setField(service, "proxyPrecheckRequired", true);
        // 直连测不到出口 IP 时会退到「加临时路由经网关重试」，这里没有网关可用
        RouteManager routeManager = mock(RouteManager.class);
        when(routeManager.isEnabled()).thenReturn(false);
        ReflectionTestUtils.setField(service, "routeManager", routeManager);

        org.junit.jupiter.api.Assertions.assertThrows(
                cn.callfans.commons.exception.BusinessException.class,
                () -> service.updateProxy(proxyDto(Boolean.TRUE)));

        verify(proxyClient).testProxyWithAuth(eq(HOST), eq(PORT), eq("user"), eq("pass"), anyString());
        verify(cloudPhoneProxyService, never()).startProxy(any(), any(), any(), anyInt(), any(), any());
    }

    @Test
    @DisplayName("平台未受理时算失败，不再静默返回成功")
    void shouldFailWhenCloudPlatformRejects() {
        arrangeNetwork();
        when(cloudPhoneProxyService.startProxy(any(), any(), any(), anyInt(), any(), any()))
                .thenThrow(new cn.callfans.commons.exception.BusinessException("云机不在线"));

        // 有设备未下发成功时必须把失败透出去，否则平台显示"已启用"而设备实际没代理
        org.junit.jupiter.api.Assertions.assertThrows(
                cn.callfans.commons.exception.BusinessException.class,
                () -> service.updateProxy(proxyDto(Boolean.TRUE)));

        verify(cloudPhoneProxyService).startProxy(eq(List.of(DEVICE_ID)), eq("SOCKS5"),
                eq(HOST), eq(PORT), eq("user"), eq("pass"));
    }

    @Test
    @DisplayName("解绑网络时云机也要关闭代理")
    void shouldStopProxyWhenUnbinding() {
        arrangeNetwork();
        when(cloudPhoneProxyService.stopProxy(any())).thenReturn(List.of(CloudProxyResultVO.builder()
                .deviceId(DEVICE_ID)
                .phoneCode(PHONE_CODE)
                .taskId("32016-2")
                .success(Boolean.TRUE)
                .build()));
        when(networkRepository.getById(any(Serializable.class))).thenReturn(network());

        MobileNetworkUnbindDTO dto = new MobileNetworkUnbindDTO();
        dto.setId("100");
        dto.setAssIds(List.of("1"));

        service.unbindNetwork(dto);

        verify(cloudPhoneProxyService).stopProxy(eq(List.of(DEVICE_ID)));
    }

    /**
     * 准备一个绑定了一台云机的网络。
     */
    private void arrangeNetwork() {
        MobileNetwork network = network();

        MobileNetworkAssociation association = new MobileNetworkAssociation();
        association.setId(1L);
        association.setNetworkId(100L);
        association.setPhoneId(DEVICE_ID);
        association.setPhoneIp("172.25.9.9");

        MobileDevice device = new MobileDevice();
        device.setId(Long.valueOf(DEVICE_ID));
        device.setDeviceCode(PHONE_CODE);
        device.setDeviceIp("172.25.9.9");
        device.setDeviceStatus("ONLINE");

        @SuppressWarnings("unchecked")
        IService<MobileNetwork> networkService = mock(IService.class);
        when(networkService.getById(any(Serializable.class))).thenReturn(network);
        when(networkRepository.getService()).thenReturn(networkService);


        @SuppressWarnings("unchecked")
        IService<MobileNetworkAssociation> assService = mock(IService.class);
        when(assService.list(ArgumentMatchers.<Wrapper<MobileNetworkAssociation>>any()))
                .thenReturn(List.of(association));
        when(assRepository.getService()).thenReturn(assService);
        when(assRepository.getChipCodeByDeviceId(DEVICE_ID)).thenReturn("CLOUD_PHONE");

        when(mobileDeviceService.listByDeviceIds(List.of(DEVICE_ID))).thenReturn(List.of(device));
    }

    /**
     * 构造网络配置。
     *
     * @return 网络
     */
    private MobileNetwork network() {
        MobileNetwork network = new MobileNetwork();
        network.setId(100L);
        network.setAgreement(ProtocolTypeEnum.SOCKS5);
        network.setNetworkStatus(MobileNetworkEnum.BINDING);
        network.setNetworkLink(HOST + ":" + PORT + ":user:pass");
        network.setOperationStatus(Boolean.TRUE.toString());
        return network;
    }

    /**
     * 构造代理开关请求。
     *
     * @param operationStatus true 开启、false 关闭
     * @return 请求
     */
    private MobileNetworkProxyDTO proxyDto(Boolean operationStatus) {
        MobileNetworkProxyDTO dto = new MobileNetworkProxyDTO();
        dto.setNetworkId("100");
        dto.setOperationStatus(operationStatus);
        return dto;
    }
}

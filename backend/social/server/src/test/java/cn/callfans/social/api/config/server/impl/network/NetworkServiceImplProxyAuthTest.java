package cn.callfans.social.api.config.server.impl.network;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.dto.network.MobileNetworkProxyDTO;
import cn.callfans.social.api.config.api.dto.network.MobileNetworkUpdateDTO;
import cn.callfans.social.api.config.api.dto.network.NetworkLinkDTO;
import cn.callfans.social.api.config.api.vo.network.ProxySplitLinkVO;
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
import org.mockito.ArgumentCaptor;
import org.springframework.context.MessageSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * 代理启用认证与编辑保留凭据的单元测试。
 */
class NetworkServiceImplProxyAuthTest {

    private static final String HOST = "36.137.6.147";
    private static final int PORT = 26258;
    private static final String NETWORK_ID = "100";

    private NetworkServiceImpl service;
    private MobileNetworkRepository networkRepository;
    private MobileNetworkAssRepository assRepository;
    private IService<MobileNetwork> networkService;
    private IService<MobileNetworkAssociation> assService;
    private ProxyClient proxyClient;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        service = new NetworkServiceImpl();
        networkRepository = mock(MobileNetworkRepository.class);
        assRepository = mock(MobileNetworkAssRepository.class);
        networkService = mock(IService.class);
        assService = mock(IService.class);
        proxyClient = mock(ProxyClient.class);
        RouteManager routeManager = mock(RouteManager.class);
        when(routeManager.isEnabled()).thenReturn(false);
        when(networkRepository.getService()).thenReturn(networkService);
        when(assRepository.getService()).thenReturn(assService);

        ReflectionTestUtils.setField(service, "mobileNetworkRepository", networkRepository);
        ReflectionTestUtils.setField(service, "mobileNetworkAssRepository", assRepository);
        ReflectionTestUtils.setField(service, "messageSource", mock(MessageSource.class));
        ReflectionTestUtils.setField(service, "proxyClient", proxyClient);
        ReflectionTestUtils.setField(service, "routeManager", routeManager);
        ReflectionTestUtils.setField(service, "proxyPrecheckRequired", true);
    }

    @Test
    @DisplayName("networkLink 只有 host:port 时，启用代理应使用落库的 username/password 做 SOCKS 认证")
    void updateProxyUsesStoredCredentialsWhenLinkHasNoAuth() {
        MobileNetwork network = baseNetwork();
        network.setNetworkLink(HOST + ":" + PORT);
        network.setProxyLinkIp(HOST);
        network.setProxyLinkPort(String.valueOf(PORT));
        network.setUsername("proxyUser");
        network.setPassword("proxyPass");

        MobileNetworkAssociation assoc = new MobileNetworkAssociation();
        assoc.setId(1L);
        assoc.setNetworkId(100L);
        assoc.setPhoneId("1");
        assoc.setPhoneIp("172.25.9.9");

        when(networkService.getById(any(Serializable.class))).thenReturn(network);
        when(assService.list(any(Wrapper.class))).thenReturn(List.of(assoc));
        when(assRepository.getChipCodeByDeviceId("1")).thenReturn("ARM_3588");

        MobileNetworkProxyDTO dto = new MobileNetworkProxyDTO();
        dto.setNetworkId(NETWORK_ID);
        dto.setOperationStatus(Boolean.TRUE);

        assertThrows(BusinessException.class, () -> service.updateProxy(dto));

        verify(proxyClient).testProxyWithAuth(eq(HOST), eq(PORT), eq("proxyUser"), eq("proxyPass"), anyString());
        verify(proxyClient, never()).testProxy(anyString(), anyInt(), anyString());
    }

    @Test
    @DisplayName("批量编辑只改区域/协议/到期时间时，不应把 username/password 清空")
    void updateNetworkKeepsStoredCredentials() {
        MobileNetwork existing = baseNetwork();
        existing.setNetworkLink(HOST + ":" + PORT);
        existing.setProxyLinkIp(HOST);
        existing.setProxyLinkPort(String.valueOf(PORT));
        existing.setUsername("proxyUser");
        existing.setPassword("proxyPass");
        when(networkRepository.getById(NETWORK_ID)).thenReturn(existing);
        when(assService.exists(any(Wrapper.class))).thenReturn(false);
        when(networkRepository.updateById(any(MobileNetwork.class))).thenReturn(1);

        MobileNetworkUpdateDTO dto = new MobileNetworkUpdateDTO();
        dto.setId(NETWORK_ID);
        dto.setArea("日本");
        dto.setAgreement("SOCKS5");
        dto.setExpirationTime(LocalDateTime.now().plusMonths(1));

        service.updateNetwork(dto);

        ArgumentCaptor<MobileNetwork> captor = ArgumentCaptor.forClass(MobileNetwork.class);
        verify(networkRepository).updateById(captor.capture());
        MobileNetwork updated = captor.getValue();
        assertEquals("proxyUser", updated.getUsername());
        assertEquals("proxyPass", updated.getPassword());
        assertEquals(HOST, updated.getProxyLinkIp());
        assertEquals(String.valueOf(PORT), updated.getProxyLinkPort());
    }


    @Test
    @DisplayName("splitLink 合并链接与落库凭据：链接只有 host:port 时保留 DTO 中的 username/password")
    void splitLinkMergesStoredCredentials() {
        NetworkServiceImpl plain = new NetworkServiceImpl();
        ReflectionTestUtils.setField(plain, "messageSource", mock(MessageSource.class));
        ProxySplitLinkVO vo = plain.splitLink(NetworkLinkDTO.builder()
                .networkLink(HOST + ":" + PORT)
                .username("proxyUser")
                .password("proxyPass")
                .build());
        assertEquals(HOST, vo.getProxyLinkIp());
        assertEquals(String.valueOf(PORT), vo.getProxyLinkPort());
        assertEquals("proxyUser", vo.getUsername());
        assertEquals("proxyPass", vo.getPassword());
    }

    private MobileNetwork baseNetwork() {
        MobileNetwork network = new MobileNetwork();
        network.setId(100L);
        network.setIp(HOST);
        network.setAgreement(ProtocolTypeEnum.SOCKS5);
        network.setNetworkStatus(MobileNetworkEnum.BINDING);
        network.setOperationStatus(Boolean.TRUE.toString());
        return network;
    }
}

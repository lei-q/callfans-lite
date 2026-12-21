package cn.callfans.social.api.config.server.service.network;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.dto.network.MobileNetworkSaveDTO;
import cn.callfans.social.api.config.api.dto.network.MobileNetworkUpdateDTO;
import cn.callfans.social.api.config.api.entities.MobileNetwork;
import cn.callfans.social.api.config.api.repository.MobileNetworkRepository;
import cn.callfans.social.api.config.server.impl.network.NetworkServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class NetworkHostValidationTest {
    private final NetworkServiceImpl service = new NetworkServiceImpl();
    private final MobileNetworkRepository networks = mock(MobileNetworkRepository.class);

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "mobileNetworkRepository", networks);
        ReflectionTestUtils.setField(service, "messageSource", new StaticMessageSource());
    }

    @ParameterizedTest
    @ValueSource(strings = {"1", "67", "256.10.0.1"})
    void rejectsMalformedAddressBeforeSaveOrUpdate(String address) {
        var create = new MobileNetworkSaveDTO();
        create.setIp(address);
        var update = new MobileNetworkUpdateDTO();
        update.setId("1");
        update.setIp(address);

        assertThrows(BusinessException.class, () -> service.saveNetwork(create));
        assertThrows(BusinessException.class, () -> service.updateNetwork(update));
        verifyNoInteractions(networks);
    }

    @Test
    void rejectsMalformedExplicitProxyHost() {
        var create = new MobileNetworkSaveDTO();
        create.setIp("192.0.2.1");
        create.setProxyLinkIp("67");

        assertThrows(BusinessException.class, () -> service.saveNetwork(create));
        verifyNoInteractions(networks);
    }

    @ParameterizedTest
    @ValueSource(strings = {"socks5://67:1080", "http://256.10.0.1:8080", "proxy.example.com"})
    void validatesTheHostAndPortFromTheLinkBeforeSaveOrUpdate(String link) {
        var create = new MobileNetworkSaveDTO();
        create.setNetworkLink(link);
        var update = new MobileNetworkUpdateDTO();
        update.setId("1");
        update.setNetworkLink(link);
        when(networks.getById("1")).thenReturn(new MobileNetwork());

        assertThrows(BusinessException.class, () -> service.saveNetwork(create));
        assertThrows(BusinessException.class, () -> service.updateNetwork(update));

        verify(networks).getById("1");
        verifyNoMoreInteractions(networks);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "192.0.2.1", "proxy.example.com"})
    void validAndOptionalHostsReachNormalUpdateLookup(String address) {
        var update = new MobileNetworkUpdateDTO();
        update.setId("1");
        update.setIp(address);

        assertThrows(BusinessException.class, () -> service.updateNetwork(update));
        verify(networks).getById("1");
    }
}

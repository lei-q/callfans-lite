package cn.callfans.social.api.config.server.impl.network;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.dto.network.MobileNetworkRenewDTO;
import cn.callfans.social.api.config.api.entities.MobileNetwork;
import cn.callfans.social.api.config.api.entities.MobileNetworkAssociation;
import cn.callfans.social.api.config.api.enums.MobileNetworkEnum;
import cn.callfans.social.api.config.api.repository.MobileNetworkAssRepository;
import cn.callfans.social.api.config.api.repository.MobileNetworkRepository;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.MessageSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 网络续费到期时间语义的单元测试。
 * <p>
 * 覆盖三种入参形态：显式指定到期时间、未指定时沿用「+6 个月」、以及非法时间被拒绝；
 * 同时锁定续费后网络状态仍按「是否绑定设备」在 BINDING / LEISURE 之间切换。
 *
 * @author callfans
 */
class NetworkServiceImplRenewTest {

    private static final Long NETWORK_ID = 1L;

    private static final String NETWORK_ID_STR = "1";

    private NetworkServiceImpl service;

    private MobileNetworkRepository networkRepository;

    private MobileNetworkAssRepository assRepository;

    private IService<MobileNetworkAssociation> assService;

    private IService<MobileNetwork> networkService;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        service = new NetworkServiceImpl();
        networkRepository = mock(MobileNetworkRepository.class);
        assRepository = mock(MobileNetworkAssRepository.class);
        networkService = mock(IService.class);
        assService = mock(IService.class);

        when(networkRepository.getService()).thenReturn(networkService);
        when(assRepository.getService()).thenReturn(assService);

        ReflectionTestUtils.setField(service, "mobileNetworkRepository", networkRepository);
        ReflectionTestUtils.setField(service, "mobileNetworkAssRepository", assRepository);
        ReflectionTestUtils.setField(service, "messageSource", mock(MessageSource.class));
    }

    @Test
    @DisplayName("指定到期时间：精确写入该值，不再叠加 6 个月")
    void shouldSetSpecifiedExpiration() {
        arrangeNetwork(LocalDateTime.now().plusMonths(1));
        LocalDateTime target = LocalDateTime.of(2027, 6, 30, 12, 0, 0);

        service.renewNetwork(renewDto(target));

        assertEquals(target, captured().getExpirationTime());
    }

    @Test
    @DisplayName("未指定到期时间：沿用原语义，在原到期时间上加 6 个月")
    void shouldKeepSixMonthsWhenNotSpecified() {
        LocalDateTime original = LocalDateTime.of(2026, 12, 31, 0, 0, 0);
        arrangeNetwork(original);

        service.renewNetwork(renewDto(null));

        assertEquals(original.plusMonths(6), captured().getExpirationTime());
    }

    @Test
    @DisplayName("指定时间早于当前时间：抛业务异常且不落库")
    void shouldRejectPastExpiration() {
        arrangeNetwork(LocalDateTime.now().plusMonths(1));

        assertThrows(BusinessException.class,
                () -> service.renewNetwork(renewDto(LocalDateTime.now().minusDays(1))));

        verify(networkRepository, never()).updateById(any(MobileNetwork.class));
    }

    @Test
    @DisplayName("原到期时间为空且未指定新值：以当前时间为基准加 6 个月，不抛空指针")
    void shouldFallbackToNowWhenCurrentExpirationNull() {
        arrangeNetwork(null);
        LocalDateTime before = LocalDateTime.now();

        service.renewNetwork(renewDto(null));

        LocalDateTime expected = before.plusMonths(6);
        LocalDateTime actual = captured().getExpirationTime();
        // 基准取 now，允许毫秒级偏差
        assertTrue(ChronoUnit.SECONDS.between(expected, actual) <= 1,
                "期望约 " + expected + "，实际 " + actual);
    }

    @Test
    @DisplayName("续费后仍绑定设备：状态置为 BINDING")
    void shouldMarkBindingWhenAssociated() {
        arrangeNetwork(LocalDateTime.now().plusMonths(1));
        when(assService.exists(any(Wrapper.class))).thenReturn(true);

        service.renewNetwork(renewDto(LocalDateTime.now().plusMonths(3)));

        assertEquals(MobileNetworkEnum.BINDING, captured().getNetworkStatus());
    }

    @Test
    @DisplayName("续费后无绑定设备：状态置为 LEISURE")
    void shouldMarkLeisureWhenNotAssociated() {
        arrangeNetwork(LocalDateTime.now().plusMonths(1));
        when(assService.exists(any(Wrapper.class))).thenReturn(false);

        service.renewNetwork(renewDto(LocalDateTime.now().plusMonths(3)));

        assertEquals(MobileNetworkEnum.LEISURE, captured().getNetworkStatus());
    }

    private void arrangeNetwork(LocalDateTime expirationTime) {
        MobileNetwork network = new MobileNetwork();
        network.setId(NETWORK_ID);
        network.setExpirationTime(expirationTime);
        when(networkRepository.getById(NETWORK_ID_STR)).thenReturn(network);
        when(networkRepository.updateById(any(MobileNetwork.class))).thenReturn(1);
    }

    private MobileNetworkRenewDTO renewDto(LocalDateTime expirationTime) {
        MobileNetworkRenewDTO dto = new MobileNetworkRenewDTO();
        dto.setId(NETWORK_ID_STR);
        dto.setExpirationTime(expirationTime);
        return dto;
    }

    private MobileNetwork captured() {
        ArgumentCaptor<MobileNetwork> captor = ArgumentCaptor.forClass(MobileNetwork.class);
        verify(networkRepository).updateById(captor.capture());
        return captor.getValue();
    }
}

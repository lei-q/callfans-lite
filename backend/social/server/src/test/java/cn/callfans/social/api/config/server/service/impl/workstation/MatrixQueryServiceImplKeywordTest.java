package cn.callfans.social.api.config.server.service.impl.workstation;

import cn.callfans.mobile.api.entities.ArmServer;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.social.api.config.api.entities.Account;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@link MatrixQueryServiceImpl#filterDevicesByKeyword} 的单元测试。
 *
 * <p>对应矩阵总览「模糊搜索」字段(OverviewQueryDTO.keyword),覆盖设计 §4.2
 * "按设备名称/编号/IP/账号名实时过滤"的实现,以及芯片名兜底覆盖。
 *
 * <p>关注四个语义:
 * <ol>
 *   <li><b>设备级命中</b>:deviceName / deviceCode / deviceIp 任一子串命中即保留该设备;</li>
 *   <li><b>账号级命中</b>:social_account.nick_name / app_account 命中 → deviceId 命中,
 *       走 DB 链路查 accountRepository;</li>
 *   <li><b>全不命中</b> 返回空 Map,触发上层节点级裁剪;</li>
 *   <li><b>null / 空 keyword 短路</b>:不查 DB、不抛异常,返回原 devicesByNode。</li>
 * </ol>
 *
 * <p>通过 {@link ReflectionTestUtils} 注入 mock {@link AccountRepository},直接调用 private 方法验证返回值。
 * 芯片级路径依赖 {@code cachedArmNodes} 字段(节点→armId 反查),不在本测试覆盖 — 与
 * {@code MatrixQueryServiceImplNetworkRegionsTest} 一致,聚焦单一过滤函数语义。
 *
 * @author lja
 * @since 2026-09-23
 */
class MatrixQueryServiceImplKeywordTest {

    private MatrixQueryServiceImpl service;
    private AccountRepository accountRepository;

    @BeforeEach
    void setUp() {
        service = new MatrixQueryServiceImpl();
        accountRepository = mock(AccountRepository.class);
        ReflectionTestUtils.setField(service, "accountRepository", accountRepository);
    }

    // -----------------------------------------------------------------
    // 1) 命中:keyword 匹配设备 IP(deviceIp 子串命中)
    // -----------------------------------------------------------------
    @Test
    @DisplayName("命中:keyword 匹配设备 IP 时该设备保留,同节点其他设备被剔除")
    void keywordHitsDeviceIp() {
        // 账号级无命中(空列表),只看设备级匹配
        when(accountRepository.list(any(Wrapper.class))).thenReturn(Collections.emptyList());

        Map<Long, List<MobileDevice>> input = new LinkedHashMap<>();
        input.put(9001L, Arrays.asList(
                MobileDevice.builder().id(1001L).deviceIp("192.168.1.10").deviceName("dev-A").build(),
                MobileDevice.builder().id(1002L).deviceIp("10.0.0.5").deviceName("dev-B").build()
        ));
        Map<Long, ArmServer> serverMap = Collections.emptyMap();

        Map<Long, List<MobileDevice>> result = invokeFilter(input, serverMap, "192.168");

        assertAll(
                () -> assertEquals(1, result.size(), "只保留 IP 命中的设备所在节点"),
                () -> assertTrue(result.containsKey(9001L)),
                () -> assertEquals(1, result.get(9001L).size(), "9001 节点下仅留 device 1001"),
                () -> assertEquals(1001L, result.get(9001L).get(0).getId()),
                () -> assertEquals("192.168.1.10", result.get(9001L).get(0).getDeviceIp())
        );
    }

    // -----------------------------------------------------------------
    // 2) 命中:keyword 通过账号昵称命中(走 DB 链路)→ 设备被保留
    //    该用例对应线上场景:输入"zzz-no-such-device-xyz",若设备级无命中但账号级也全不命中,
    //    则应返回空集(用例 3 验证);此处 mock 账号命中,验证三段并集语义生效。
    // -----------------------------------------------------------------
    @Test
    @DisplayName("命中:keyword 匹配账号昵称时,即使设备级不命中,该设备也保留")
    void keywordHitsAccountNickName() {
        // 设备级无命中(deviceIp/name/code 都为空)
        // 账号级命中:nickName 含 "zzz" 的账号 → deviceId="1001"
        Account acct = Account.builder()
                .id(5001L)
                .deviceId("1001")
                .nickName("zzz-hit-nickname")
                .appAccount("zzz_account_xyz")
                .build();
        when(accountRepository.list(any(Wrapper.class)))
                .thenReturn(Collections.singletonList(acct));

        Map<Long, List<MobileDevice>> input = new LinkedHashMap<>();
        input.put(9001L, Arrays.asList(
                MobileDevice.builder().id(1001L).build(),
                MobileDevice.builder().id(1002L).build()
        ));
        Map<Long, ArmServer> serverMap = Collections.emptyMap();

        // keyword 与设备级字段均不匹配;但账号级命中 → deviceId 1001 进入 allowed
        Map<Long, List<MobileDevice>> result = invokeFilter(input, serverMap, "no-such-device");

        assertAll(
                () -> assertEquals(1, result.size(), "账号命中仅保留 device 1001"),
                () -> assertTrue(result.containsKey(9001L)),
                () -> assertEquals(1001L, result.get(9001L).get(0).getId(), "device 1001 被保留"),
                () -> assertEquals(1, result.get(9001L).size(), "device 1002 被过滤")
        );
    }

    // -----------------------------------------------------------------
    // 3) 不命中:keyword 与设备级 / 账号级都无任何匹配 → 返回空 Map(线上场景:输入 zzz-no-such-device-xyz)
    // -----------------------------------------------------------------
    @Test
    @DisplayName("不命中:keyword 全无匹配(设备级 + 账号级)时返回空 Map,触发节点级裁剪")
    void keywordMissReturnsEmpty() {
        when(accountRepository.list(any(Wrapper.class))).thenReturn(Collections.emptyList());

        Map<Long, List<MobileDevice>> input = new LinkedHashMap<>();
        input.put(9001L, Arrays.asList(
                MobileDevice.builder()
                        .id(1001L)
                        .deviceIp("192.168.1.10")
                        .deviceName("dev-A")
                        .deviceCode("DC-001")
                        .build()
        ));
        Map<Long, ArmServer> serverMap = Collections.emptyMap();

        Map<Long, List<MobileDevice>> result = invokeFilter(input, serverMap, "zzz-no-such-device-xyz");

        assertAll(
                () -> assertTrue(result.isEmpty(), "全无命中应返回空 Map"),
                () -> assertFalse(input.isEmpty(), "入参未被改动"),
                () -> assertEquals(1, input.get(9001L).size(), "入参设备列表未被改动")
        );
    }

    // -----------------------------------------------------------------
    // 4) 短路:keyword = null 或 空串 → 不查 DB,直接返回原 devicesByNode
    // -----------------------------------------------------------------
    @Test
    @DisplayName("短路:keyword 为 null 或空白时不查 DB、不抛异常,返回原 devicesByNode")
    void nullOrBlankShortCircuits() {
        // 即便 mock 抛异常,本测试也不应触发;用 thenThrow 守住"未访问"边界
        when(accountRepository.list(any(Wrapper.class)))
                .thenThrow(new AssertionError("keyword 为空时不应查 accountRepository"));

        Map<Long, List<MobileDevice>> input = new LinkedHashMap<>();
        input.put(9001L, Arrays.asList(MobileDevice.builder().id(1001L).build()));
        Map<Long, ArmServer> serverMap = Collections.emptyMap();

        Map<Long, List<MobileDevice>> r1 = invokeFilter(input, serverMap, null);
        Map<Long, List<MobileDevice>> r2 = invokeFilter(input, serverMap, "");
        Map<Long, List<MobileDevice>> r3 = invokeFilter(input, serverMap, "   ");

        assertAll(
                () -> assertEquals(input, r1, "null keyword 短路返回原 map"),
                () -> assertEquals(input, r2, "空 keyword 短路返回原 map"),
                () -> assertEquals(input, r3, "纯空白 keyword 短路返回原 map")
        );
    }

    // -----------------------------------------------------------------
    // 5) LIKE 通配符:keyword 含 % 或 _ 时不抛异常(escapeLike 路径生效)
    // -----------------------------------------------------------------
    @Test
    @DisplayName("LIKE 转义:keyword 含 % / _ 时不抛异常,且能正常走完整过滤流程")
    void likeEscapeDoesNotThrow() {
        when(accountRepository.list(any(Wrapper.class))).thenReturn(Collections.emptyList());

        Map<Long, List<MobileDevice>> input = new LinkedHashMap<>();
        input.put(9001L, Arrays.asList(
                MobileDevice.builder().id(1001L).deviceIp("192.168.1.10").build()
        ));
        Map<Long, ArmServer> serverMap = Collections.emptyMap();

        // keyword 含 SQL LIKE 通配符:内存匹配按原文 contains 走,SQL 走 escapeLike 转义
        Map<Long, List<MobileDevice>> result = assertDoesNotThrow(
                () -> invokeFilter(input, serverMap, "100%_\\"));

        assertAll(
                () -> assertTrue(result.isEmpty(), "设备 IP 不含 '100%_\\' 字面量 → 应无命中"),
                () -> assertFalse(input.isEmpty(), "入参未被改动")
        );
    }

    // =================================================================
    // 工具方法
    // =================================================================

    @SuppressWarnings("unchecked")
    private Map<Long, List<MobileDevice>> invokeFilter(
            Map<Long, List<MobileDevice>> devicesByNode,
            Map<Long, ArmServer> serverMap,
            String keyword) {
        try {
            Method m = MatrixQueryServiceImpl.class.getDeclaredMethod(
                    "filterDevicesByKeyword", Map.class, Map.class, String.class);
            m.setAccessible(true);
            return (Map<Long, List<MobileDevice>>) m.invoke(service, devicesByNode, serverMap, keyword);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    private static <T> T assertDoesNotThrow(Supplier<T> supplier) {
        try {
            return supplier.get();
        } catch (Exception e) {
            throw new AssertionError("expected no exception, but got: " + e, e);
        }
    }
}

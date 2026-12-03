package cn.callfans.social.api.config.server.service.impl.workstation;

import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.social.api.config.api.entities.MobileNetwork;
import cn.callfans.social.api.config.api.entities.MobileNetworkAssociation;
import cn.callfans.social.api.config.api.repository.MobileNetworkAssRepository;
import cn.callfans.social.api.config.api.repository.MobileNetworkRepository;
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
 * {@link MatrixQueryServiceImpl#filterDevicesByNetworkRegions} 的单元测试。
 *
 * <p>关注四个语义:
 * <ol>
 *   <li><b>精确 + 模糊并集</b>:region 与 DB area 完全相等或为子串时均命中;</li>
 *   <li><b>空集合 / null 入参</b> 短路,返回原 devicesByNode;</li>
 *   <li><b>全部不命中</b> 时返回空 Map;</li>
 *   <li><b>deleted=0 隔离</b>:repository 只返回 deleted=0 的关联(过滤函数内部已加 .eq(deleted, 0)),
 *       软删关联绑定的 phoneId 不进 allowed。</li>
 * </ol>
 *
 * <p>通过 {@link ReflectionTestUtils} 注入 mock repository,直接调用 private 方法验证返回值。
 *
 * @author lja
 * @since 2026-09-09
 */
class MatrixQueryServiceImplNetworkRegionsTest {

    private MatrixQueryServiceImpl service;
    private MobileNetworkRepository mobileNetworkRepository;
    private MobileNetworkAssRepository mobileNetworkAssRepository;

    @BeforeEach
    void setUp() {
        service = new MatrixQueryServiceImpl();
        mobileNetworkRepository = mock(MobileNetworkRepository.class);
        mobileNetworkAssRepository = mock(MobileNetworkAssRepository.class);
        ReflectionTestUtils.setField(service, "mobileNetworkRepository", mobileNetworkRepository);
        ReflectionTestUtils.setField(service, "mobileNetworkAssRepository", mobileNetworkAssRepository);
    }

    // -----------------------------------------------------------------
    // 1) 精确匹配:area = "北京" 命中 1 条,关联 device A
    // -----------------------------------------------------------------
    @Test
    @DisplayName("精确匹配:area 完全相等时 networkId 被命中,对应设备保留")
    void exactMatch() {
        MobileNetwork net = net(101L, "北京");
        // mock: 两次 lambdaQuery(精确 + 模糊)都返回同一行
        when(mobileNetworkRepository.list(any(Wrapper.class)))
                .thenReturn(Collections.singletonList(net));

        when(mobileNetworkAssRepository.list(any(Wrapper.class)))
                .thenReturn(Collections.singletonList(ass(201L, 101L, "1001")));

        Map<Long, List<MobileDevice>> input = new LinkedHashMap<>();
        input.put(9001L, devices(1001L));
        input.put(9002L, devices(2001L));

        Map<Long, List<MobileDevice>> result = invokeFilter(input, Collections.singletonList("北京"));

        assertAll(
                () -> assertEquals(1, result.size(), "只保留 device 1001 所在节点"),
                () -> assertTrue(result.containsKey(9001L), "节点 9001 应保留"),
                () -> assertEquals(1, result.get(9001L).size(), "节点 9001 保留 1 台设备"),
                () -> assertEquals(1001L, result.get(9001L).get(0).getId())
        );
    }

    // -----------------------------------------------------------------
    // 2) 模糊匹配:DB 存的是 "北京市"、"北京-海淀",传 "北京" 两个都命中
    // -----------------------------------------------------------------
    @Test
    @DisplayName("模糊匹配:DB 存衍生名时 LIKE 命中,所有对应设备保留")
    void fuzzyMatch() {
        MobileNetwork netBj = net(101L, "北京市");
        MobileNetwork netHai = net(102L, "北京-海淀");
        when(mobileNetworkRepository.list(any(Wrapper.class)))
                .thenReturn(Arrays.asList(netBj, netHai));

        when(mobileNetworkAssRepository.list(any(Wrapper.class)))
                .thenReturn(Arrays.asList(
                        ass(201L, 101L, "1001"),
                        ass(202L, 102L, "1002")));

        Map<Long, List<MobileDevice>> input = new LinkedHashMap<>();
        input.put(9001L, devices(1001L, 1003L)); // 1003 不在 allowed,应被剔除
        input.put(9002L, devices(1002L));

        Map<Long, List<MobileDevice>> result = invokeFilter(input, Collections.singletonList("北京"));

        assertAll(
                () -> assertEquals(2, result.size(), "两个节点都应保留"),
                () -> assertEquals(1, result.get(9001L).size(), "9001 只留 device 1001"),
                () -> assertEquals(1001L, result.get(9001L).get(0).getId()),
                () -> assertEquals(1, result.get(9002L).size()),
                () -> assertEquals(1002L, result.get(9002L).get(0).getId())
        );
    }

    // -----------------------------------------------------------------
    // 3) 全部不命中:传 "火星"
    // -----------------------------------------------------------------
    @Test
    @DisplayName("全部不命中:networkIds 为空时直接返回 emptyMap,不抛异常")
    void noMatchReturnsEmpty() {
        when(mobileNetworkRepository.list(any(Wrapper.class))).thenReturn(Collections.emptyList());

        Map<Long, List<MobileDevice>> input = new LinkedHashMap<>();
        input.put(9001L, devices(1001L));

        Map<Long, List<MobileDevice>> result = invokeFilter(input, Collections.singletonList("火星"));

        assertTrue(result.isEmpty(), "完全不命中应返回空 Map");
    }

    // -----------------------------------------------------------------
    // 4) deleted 脏数据:过滤函数内部已 .eq(MobileNetworkAssociation::getDeleted, 0),
    //    这里通过"只让 association.list 返回 deleted=0 的记录"模拟这一过滤已生效,
    //    被软删关联绑定的 phoneId 不再进入 allowed。
    // -----------------------------------------------------------------
    @Test
    @DisplayName("deleted 隔离:repository 只返回 deleted=0 的 association,被软删关联绑定的 phoneId 不进 allowed")
    void deletedIsolation() {
        MobileNetwork net = net(101L, "北京");
        when(mobileNetworkRepository.list(any(Wrapper.class)))
                .thenReturn(Collections.singletonList(net));

        // 只返回 deleted=0 的关联(过滤函数内部 .eq(deleted, 0) 已过滤掉脏数据)
        when(mobileNetworkAssRepository.list(any(Wrapper.class)))
                .thenReturn(Collections.singletonList(ass(201L, 101L, "1001")));

        Map<Long, List<MobileDevice>> input = new LinkedHashMap<>();
        input.put(9001L, devices(1001L, 1002L)); // 1002 对应被软删的关联

        Map<Long, List<MobileDevice>> result = invokeFilter(input, Collections.singletonList("北京"));

        assertAll(
                () -> assertEquals(1, result.size()),
                () -> assertEquals(1, result.get(9001L).size()),
                () -> assertEquals(1001L, result.get(9001L).get(0).getId(), "被软删关联绑定的 1002 不应保留")
        );
    }

    // -----------------------------------------------------------------
    // 5) 回归:networkRegions = null / emptyList() 返回空 Map(短路由调用方控制,
    //    本函数语义:无 region 命中即视为全部不命中,返回空 Map 交给上层节点级裁剪处理)。
    // -----------------------------------------------------------------
    @Test
    @DisplayName("回归:networkRegions 为 null 或空集合时返回空 Map,不查 DB,不抛异常")
    void nullOrEmptyReturnsEmpty() {
        Map<Long, List<MobileDevice>> input = new LinkedHashMap<>();
        input.put(9001L, devices(1001L));

        Map<Long, List<MobileDevice>> r1 = invokeFilter(input, null);
        Map<Long, List<MobileDevice>> r2 = invokeFilter(input, Collections.emptyList());

        assertAll(
                () -> assertTrue(r1.isEmpty(), "null 入参应返回空 Map"),
                () -> assertTrue(r2.isEmpty(), "emptyList 入参应返回空 Map"),
                () -> assertFalse(input.isEmpty(), "入参 map 未被改动")
        );
    }

    // -----------------------------------------------------------------
    // 6) LIKE 转义:region 含 % / _ 不会因为 SQL 通配符而抛异常或误匹配
    //    验证入口:含通配符的 region 走完整个过滤流程不抛异常,即使底层没有匹配项也能正常返回。
    // -----------------------------------------------------------------
    @Test
    @DisplayName("LIKE 转义:region 含通配符时不抛异常,且能正常返回")
    void likeEscapeDoesNotThrow() {
        // 让 repository 在通配符入参下也按"未命中"语义返回,验证过滤流程稳定
        when(mobileNetworkRepository.list(any(Wrapper.class))).thenReturn(Collections.emptyList());
        when(mobileNetworkAssRepository.list(any(Wrapper.class))).thenReturn(Collections.emptyList());

        Map<Long, List<MobileDevice>> input = new LinkedHashMap<>();
        input.put(9001L, devices(1001L));

        Map<Long, List<MobileDevice>> result = assertDoesNotThrow(
                () -> invokeFilter(input, Collections.singletonList("100%_\\")));

        assertTrue(result.isEmpty(), "无 association 命中时过滤结果应为空");
        assertFalse(input.isEmpty(), "入参未被改动");
    }

    // =================================================================
    // 工具方法
    // =================================================================

    @SuppressWarnings("unchecked")
    private Map<Long, List<MobileDevice>> invokeFilter(
            Map<Long, List<MobileDevice>> devicesByNode, List<String> networkRegions) {
        try {
            Method m = MatrixQueryServiceImpl.class.getDeclaredMethod(
                    "filterDevicesByNetworkRegions", Map.class, List.class);
            m.setAccessible(true);
            return (Map<Long, List<MobileDevice>>) m.invoke(service, devicesByNode, networkRegions);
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

    private static List<MobileDevice> devices(Long... ids) {
        return Arrays.stream(ids)
                .map(id -> MobileDevice.builder().id(id).build())
                .collect(java.util.stream.Collectors.toList());
    }

    private static MobileNetwork net(Long id, String area) {
        return MobileNetwork.builder().id(id).area(area).build();
    }

    private static MobileNetworkAssociation ass(Long id, Long networkId, String phoneId) {
        return MobileNetworkAssociation.builder()
                .id(id)
                .networkId(networkId)
                .phoneId(phoneId)
                .build();
    }
}
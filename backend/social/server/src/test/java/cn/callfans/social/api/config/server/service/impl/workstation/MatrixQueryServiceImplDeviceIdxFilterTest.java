package cn.callfans.social.api.config.server.service.impl.workstation;

import cn.callfans.mobile.api.entities.MobileDevice;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 回归 {@link MatrixQueryServiceImpl} 中设备编号筛选
 * ({@code filterDevicesByDeviceIdx})的匹配列语义。
 *
 * <p>历史问题:该筛选原先匹配 {@code device_idx}(组合序号 con_idx-device_no-arm_idx),
 * 内嵌全局自增裸编号 device_no,按裸数字搜索会误命中一批无关设备
 * (搜 50 会命中组合序号 4-50-7 这类 device_no 段为 50 的设备);
 * 后续又改成匹配 {@code con_idx}(卡面编号),同样与列表页 {@code /social/device/page}
 * 的"只匹配别名"口径不一致。
 *
 * <p>现语义:只匹配 {@code device_aliases}(别名),模糊子串匹配、大小写不敏感;
 * 不再匹配 {@code con_idx} / {@code device_idx} / {@code device_no}。
 *
 * @author lja
 * @since 2026-10-28
 */
class MatrixQueryServiceImplDeviceIdxFilterTest {

    private MatrixQueryServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new MatrixQueryServiceImpl();
    }

    @Test
    @DisplayName("deviceIdx=50:只命中别名含 50 的设备,con_idx=50 与组合序号内嵌 50 的设备不再命中")
    void matchesAliasOnly() {
        Map<Long, List<MobileDevice>> devices = Map.of(1L, List.of(
                // con_idx = 50,但别名不含 50 → 不该命中
                device(1L, 50, "aibox-57", "50-428-342"),
                // device_no 段为 50 → 不该命中
                device(2L, 4, "RK3588-l100", "4-50-7"),
                // 别名含 50 → 命中
                device(3L, 7, "aibox-50", "7-428-342"),
                // 完全无关 → 不命中
                device(4L, 9, "other", "9-428-342")));

        Map<Long, List<MobileDevice>> filtered = ReflectionTestUtils.invokeMethod(
                service, "filterDevicesByDeviceIdx", devices, "50");

        List<Long> keptIds = filtered.get(1L).stream().map(MobileDevice::getId).toList();
        assertEquals(List.of(3L), keptIds, "只应保留别名含 50 的设备");
    }

    @Test
    @DisplayName("deviceIdx 匹配别名时大小写不敏感")
    void aliasMatchIsCaseInsensitive() {
        Map<Long, List<MobileDevice>> devices = Map.of(1L, List.of(
                device(1L, 7, "AIBox-50", "7-428-342")));

        Map<Long, List<MobileDevice>> filtered = ReflectionTestUtils.invokeMethod(
                service, "filterDevicesByDeviceIdx", devices, "aibox");

        assertEquals(1, filtered.get(1L).size(), "别名匹配应大小写不敏感");
    }

    @Test
    @DisplayName("deviceIdx 为空串/空白 → 不过滤,原样返回")
    void blankKeywordKeepsAllDevices() {
        Map<Long, List<MobileDevice>> devices = Map.of(1L, List.of(
                device(1L, 50, "aibox-57", "50-428-342"),
                device(2L, 9, "other", "9-428-342")));

        Map<Long, List<MobileDevice>> filtered = ReflectionTestUtils.invokeMethod(
                service, "filterDevicesByDeviceIdx", devices, "   ");

        assertEquals(2, filtered.get(1L).size(), "空白条件不应过滤任何设备");
    }

    @Test
    @DisplayName("无命中设备 → 该节点不出现在结果里")
    void noMatchDropsNode() {
        Map<Long, List<MobileDevice>> devices = Map.of(1L, List.of(
                device(1L, 9, "other", "9-428-342")));

        Map<Long, List<MobileDevice>> filtered = ReflectionTestUtils.invokeMethod(
                service, "filterDevicesByDeviceIdx", devices, "50");

        assertTrue(filtered.isEmpty(), "无命中时应剔除该节点");
        assertNull(filtered.get(1L));
    }

    private MobileDevice device(Long id, Integer conIdx, String aliases, String deviceIdx) {
        return MobileDevice.builder()
                .id(id)
                .conIdx(conIdx)
                .deviceAliases(aliases)
                .deviceIdx(deviceIdx)
                .build();
    }
}

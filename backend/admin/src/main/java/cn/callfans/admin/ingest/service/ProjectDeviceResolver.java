package cn.callfans.admin.ingest.service;

import cn.callfans.social.api.config.api.entities.DispatchDevicePool;
import cn.callfans.social.api.config.api.repository.DispatchDevicePoolRepository;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Objects;

/**
 * 项目设备池 → 平台设备 ID 列表。
 *
 * <p>{@code scope=ALL} 消除时用 projectId 圈定范围，避免「无界清理」。
 * 设备池里的 {@code device_id} 存的是平台 {@code mobile_device.id} 的字符串形式，
 * 这里换算成 bigint（非法值跳过）后交给 rx 库的统计表使用。</p>
 *
 * <p>本 Bean 不标 {@code @DS}：走 {@link DispatchDevicePoolRepository} 自带的
 * {@code callfans-standard} 数据源，与 rx 库读写分开，互不干扰。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProjectDeviceResolver {

    private final DispatchDevicePoolRepository dispatchDevicePoolRepository;

    public List<Long> resolveDeviceIds(Long projectId) {
        if (projectId == null) {
            return List.of();
        }
        List<DispatchDevicePool> pools = dispatchDevicePoolRepository.getService().list(
                new LambdaQueryWrapper<DispatchDevicePool>()
                        .eq(DispatchDevicePool::getProjectId, projectId));
        return pools.stream()
                .map(DispatchDevicePool::getDeviceId)
                .filter(StringUtils::hasText)
                .map(this::parseLong)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
    }

    private Long parseLong(String value) {
        try {
            return Long.valueOf(value.trim());
        } catch (NumberFormatException e) {
            log.warn("[ProjectDeviceResolver] 设备池 device_id 非平台 bigint，已跳过: {}", value);
            return null;
        }
    }
}

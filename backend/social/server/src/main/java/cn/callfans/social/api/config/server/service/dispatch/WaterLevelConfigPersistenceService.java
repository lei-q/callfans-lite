package cn.callfans.social.api.config.server.service.dispatch;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.dto.dispatch.DispatchWaterLevelStepsUpdateDTO;
import cn.callfans.social.api.config.api.dto.dispatch.DispatchWaterLevelUpdateDTO;
import cn.callfans.social.api.config.api.entities.DispatchWaterLevelConfig;
import cn.callfans.social.api.config.api.entities.DispatchWaterLevelConfigDet;
import cn.callfans.social.api.config.api.enums.EntryModeEnum;
import cn.callfans.social.api.config.api.repository.DispatchWaterLevelConfigDetRepository;
import cn.callfans.social.api.config.api.repository.DispatchWaterLevelConfigRepository;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 水位配置写门面 + 当前生效水位读取门面。
 * <p>
 * 写语义：
 * <ul>
 *     <li>{@link #saveSteps} —— 阶梯批量入口，主表 UPSERT + 子表<b>完全替换</b>
 *         （先清 det 表该项目所有阶梯点，再插新阶梯点）</li>
 *     <li>{@link #saveConfig(DispatchWaterLevelUpdateDTO)} —— <b>单值 / 多组水位子表数据</b>兼容入口，
 *         优先用 {@code dto.steps}（多组子表数据），为空时回退到 {@code dto.waterLevel} 单值；
 *         内部统一包装成 {@code DispatchWaterLevelStepsUpdateDTO} 后调 {@code saveSteps}</li>
 * </ul>
 * 读语义：
 * <ul>
 *     <li>{@link #getCurrentWaterLevel} —— 调度运行时查当前生效水位阈值：
 *         {@code time_point <= NOW() ORDER BY time_point DESC LIMIT 1}</li>
 * </ul>
 * <p>
 * <b>为什么单独门面</b>（参照 {@code DispatchJobTaskWriter} 模式）：
 * <ul>
 *     <li>调用方语义复杂：主表 UPSERT + 子表清空 + 子表批量插入，需事务一致</li>
 *     <li>避免在 {@code DispatchCoreServiceImpl} 4500 行里再加 80 行事务逻辑</li>
 *     <li>{@link DS}({@link DB#CS}) 仓库约定</li>
 * </ul>
 *
 * @author lay
 */
@Slf4j
@Service
@DS(DB.CS)
public class WaterLevelConfigPersistenceService {

    @Resource
    private DispatchWaterLevelConfigRepository configRepository;

    @Resource
    private DispatchWaterLevelConfigDetRepository configDetRepository;

    // ===================== 写 =====================

    /**
     * 阶梯批量入口 —— 完全替换语义。
     * <p>
     * 流程（在 {@code @Transactional} 内）：
     * <ol>
     *     <li>UPSERT 主表（{@code slope / programId / entryMode} 三项）</li>
     *     <li>清空子表该项目所有阶梯点（{@code remove} by projectId）</li>
     *     <li>批量插入新阶梯点（{@code configId} + {@code timePoint} + {@code waterLevel}）</li>
     * </ol>
     * 任意一步失败回滚，保证主表与子表阶梯点集合一致。
     *
     * @param dto 阶梯配置 DTO（项目ID、坡度、programId、entryMode、阶梯点列表）
     */
    @Transactional(rollbackFor = Exception.class)
    public void saveSteps(DispatchWaterLevelStepsUpdateDTO dto) {
        if (dto == null || StrUtil.isBlank(dto.getProjectId())) {
            log.debug("水位阶梯保存跳过, dto 或 projectId 为空");
            return;
        }
        Long projectId = Long.parseLong(dto.getProjectId());
        int safeSlope = dto.getSlope() != null ? dto.getSlope() : 1;
        EntryModeEnum safeMode = dto.getEntryMode() != null ? dto.getEntryMode() : EntryModeEnum.SMART_MIXED;
        String safeProgramId = StrUtil.isBlank(dto.getProgramId()) ? null : dto.getProgramId();
        List<DispatchWaterLevelStepsUpdateDTO.WaterLevelStep> steps = dto.getSteps();

        // 1) UPSERT 主表
        DispatchWaterLevelConfig config = configRepository.getService().getOne(
                new LambdaQueryWrapper<DispatchWaterLevelConfig>()
                        .eq(DispatchWaterLevelConfig::getProjectId, projectId)
                        .last("LIMIT 1"));
        if (config == null) {
            config = new DispatchWaterLevelConfig();
            config.setProjectId(projectId);
            configRepository.getService().save(config);
        }
        // 更新主表固定配置项
        config.setSlope(safeSlope);
        config.setProgramId(safeProgramId);
        config.setEntryMode(safeMode);
        // peak:DTO 传 null 时保留主表旧值(不更新);传 0 表示显式清空上限
        if (dto.getPeak() != null) {
            config.setPeak(dto.getPeak());
        }
        configRepository.getService().updateById(config);

        // 2) 清空子表该项目所有阶梯点（完全替换语义）
        configDetRepository.getService().remove(
                new LambdaQueryWrapper<DispatchWaterLevelConfigDet>()
                        .eq(DispatchWaterLevelConfigDet::getProjectId, projectId));

        // 3) 批量插入新阶梯点
        if (CollUtil.isNotEmpty(steps)) {
            List<DispatchWaterLevelConfigDet> dets = new ArrayList<>(steps.size());
            for (DispatchWaterLevelStepsUpdateDTO.WaterLevelStep step : steps) {
                if (step == null || step.getTimePoint() == null || step.getWaterLevel() == null) {
                    log.warn("水位阶梯点非法, 跳过, projectId={}, step={}", projectId, step);
                    continue;
                }
                DispatchWaterLevelConfigDet det = new DispatchWaterLevelConfigDet();
                det.setConfigId(config.getId());
                det.setProjectId(projectId);
                det.setTimePoint(step.getTimePoint());
                det.setWaterLevel(step.getWaterLevel());
                dets.add(det);
            }
            if (!dets.isEmpty()) {
                configDetRepository.getService().saveBatch(dets);
            }
        }
        log.info("水位阶梯保存完成, projectId={}, stepCount={}", projectId,
                steps == null ? 0 : steps.size());
    }

    /**
     * 单值 / 多组水位子表数据兼容入口 —— 把入参包装成阶梯点位后调 {@link #saveSteps}。
     * <p>
     * 优先级：
     * <ol>
     *     <li>{@code dto.steps} 非空 → 用入参的阶梯点位列表（多组水位子表数据）写入；{@code waterLevel} 字段被忽略</li>
     *     <li>否则 {@code dto.waterLevel} 非空 → 包装成单个阶梯点（{@code timePoint} 兜底当前时间）写入；
     *         兼容旧 {@code DispatchWaterLevelUpdateDTO} 调用方</li>
     *     <li>两者皆空 → 跳过</li>
     * </ol>
     * <p>
     * 不直接写 det 表 —— 复用 {@link #saveSteps} 的 UPSERT 主表 + 清空 det + 批量插入 det 事务逻辑，
     * 保证主表与子表阶梯点集合一致。
     *
     * @param dto 单值或多组水位 DTO（含 projectId / 至少一个 waterLevel 来源 / slope / programId / entryMode）
     */
    public void saveConfig(DispatchWaterLevelUpdateDTO dto) {
        if (dto == null || StrUtil.isBlank(dto.getProjectId())) {
            log.debug("水位配置保存跳过, dto 或 projectId 为空");
            return;
        }
        // 1) 多组水位子表数据：入参 steps 非空时直接用阶梯点位列表
        if (CollUtil.isNotEmpty(dto.getWaterLevelSteps())) {
            DispatchWaterLevelStepsUpdateDTO stepsDto = new DispatchWaterLevelStepsUpdateDTO();
            stepsDto.setProjectId(dto.getProjectId());
            stepsDto.setSlope(dto.getSlope());
            stepsDto.setProgramId(dto.getProgramId());
            stepsDto.setEntryMode(dto.getEntryMode());
            stepsDto.setPeak(dto.getPeak());
            stepsDto.setSteps(dto.getWaterLevelSteps());
            saveSteps(stepsDto);
            log.info("水位配置(多组)保存完成, projectId={}, stepCount={}",
                    dto.getProjectId(), dto.getWaterLevelSteps().size());
            return;
        }
        // 2) 单值兼容：timePoint 兜底为当前时间（保持"立即生效"语义）
        if (dto.getWaterLevel() == null && dto.getPeak() == null) {
            log.debug("水位配置保存跳过, steps 与 waterLevel/peak 都为空, projectId={}", dto.getProjectId());
            return;
        }
        DispatchWaterLevelStepsUpdateDTO stepsDto = new DispatchWaterLevelStepsUpdateDTO();
        stepsDto.setProjectId(dto.getProjectId());
        stepsDto.setSlope(dto.getSlope());
        stepsDto.setProgramId(dto.getProgramId());
        stepsDto.setEntryMode(dto.getEntryMode());
        stepsDto.setPeak(dto.getPeak());
        DispatchWaterLevelStepsUpdateDTO.WaterLevelStep step =
                new DispatchWaterLevelStepsUpdateDTO.WaterLevelStep();
        step.setTimePoint(LocalDateTime.now());
        step.setWaterLevel(dto.getWaterLevel());
        stepsDto.setSteps(dto.getWaterLevel() != null ? List.of(step) : List.of());
        saveSteps(stepsDto);
        log.info("水位配置保存完成, projectId={}, waterLevel={}, peak={}",
                dto.getProjectId(), dto.getWaterLevel(), dto.getPeak());
    }

    /**
     * 移除单个水位阶梯点 —— 按子表主键 ID 逻辑删除。
     * <p>
     * 语义：{@code id} 不存在或已被软删 → 直接返回(幂等);存在 → 设 {@code deleted=1} 写回。
     * 走 {@code updateById} 而非 {@code remove(id)},因为后者要求传入完整实体,
     * 这里用 {@code LambdaUpdateWrapper} 直接 UPDATE 软删字段更轻量。
     * <p>
     * 历史明细保留(append-only 语义延伸:含"可软删"的删除链路也保留),后续 detail 接口
     * 查询时通过 {@code eq(deleted, 0)} 过滤即可。
     *
     * @param id 子表 social_dispatch_water_level_config_det 主键 id
     */
    public void removeStep(Long id) {
        if (id == null) {
            log.debug("水位阶梯点移除跳过, id 为空");
            return;
        }
        boolean updated = configDetRepository.getService().update(
                new LambdaUpdateWrapper<DispatchWaterLevelConfigDet>()
                        .eq(DispatchWaterLevelConfigDet::getId, id)
                        .eq(DispatchWaterLevelConfigDet::getDeleted, false)
                        .set(DispatchWaterLevelConfigDet::getDeleted, true));
        if (updated) {
            log.info("水位阶梯点移除成功, detId={}", id);
        } else {
            log.debug("水位阶梯点移除无更新(不存在或已删除), detId={}", id);
        }
    }

    // ===================== 读 =====================

    /**
     * 查询项目当前生效水位阈值。
     * <p>
     * 语义：从阶梯点位里找 {@code time_point <= asOf} 中最大的那条 det，
     * 返回其 {@code waterLevel}。这是"水位阶梯增长"语义下的标准读取路径。
     * <p>
     * 注意：本方法<b>不读主表的 {@code waterLevel} 字段</b> —— 主表本就不存水位值。
     *
     * @param projectId 项目ID
     * @param asOf     判定时刻（通常传 {@code LocalDateTime.now()}）
     * @return 当前生效水位阈值；无任何阶梯点生效时返回 {@code 0}
     *         （{@code 0} 表示"未配置目标水位",调用方据此走按 slope 持续补量路径）
     */
    public Integer getCurrentWaterLevel(Long projectId, LocalDateTime asOf) {
        if (projectId == null || asOf == null) {
            return 0;
        }
        DispatchWaterLevelConfigDet latest = configDetRepository.getService().getOne(
                new LambdaQueryWrapper<DispatchWaterLevelConfigDet>()
                        .eq(DispatchWaterLevelConfigDet::getProjectId, projectId)
                        .le(DispatchWaterLevelConfigDet::getTimePoint, asOf)
                        .orderByDesc(DispatchWaterLevelConfigDet::getTimePoint)
                        .last("LIMIT 1"));

        // 无任何阶梯点 → 返回 0（"未配置目标水位"哨兵值,触发 WaterLevelTaskManager 的 slope 补量路径）
        if (latest == null || latest.getWaterLevel() == null) {
            return 0;
        }
        return latest.getWaterLevel();
    }

    /** 最近的未来阶梯点（待生效目标）。 */
    public record NextStep(Integer waterLevel, LocalDateTime time) {
    }

    /**
     * R12：最近的未来阶梯点（{@code time_point > asOf} 中最小的一条）；没有则返回 {@code null}。
     * 仅用于看板展示「待生效目标」，调度侧仍用 {@link #getCurrentWaterLevel}（0 = 未配置）。
     */
    public NextStep getNextWaterLevelStep(Long projectId, LocalDateTime asOf) {
        if (projectId == null || asOf == null) {
            return null;
        }
        DispatchWaterLevelConfigDet next = configDetRepository.getService().getOne(
                new LambdaQueryWrapper<DispatchWaterLevelConfigDet>()
                        .eq(DispatchWaterLevelConfigDet::getProjectId, projectId)
                        .gt(DispatchWaterLevelConfigDet::getTimePoint, asOf)
                        .orderByAsc(DispatchWaterLevelConfigDet::getTimePoint)
                        .last("LIMIT 1"));
        if (next == null || next.getWaterLevel() == null || next.getTimePoint() == null) {
            return null;
        }
        return new NextStep(next.getWaterLevel(), next.getTimePoint());
    }

    /**
     * R12：看板展示用目标水位 = 当前已生效阶梯；没有已生效阶梯（返回 0）时回落到最近的未来阶梯（待生效目标）。
     * 完全没有阶梯时返回 0。
     */
    public Integer getDisplayTargetWaterLevel(Long projectId, LocalDateTime asOf) {
        Integer current = getCurrentWaterLevel(projectId, asOf);
        if (current != null && current > 0) {
            return current;
        }
        NextStep next = getNextWaterLevelStep(projectId, asOf);
        return next != null ? next.waterLevel() : (current == null ? 0 : current);
    }

    /**
     * 查询项目水位峰值上限。
     * <p>
     * 读 {@code social_dispatch_water_level_config.peak} 主表字段(项目级固定配置)。
     * {@code null} 或 {@code 0} 表示无上限 —— 调用方需自行判定是否设上限。
     * <p>
     * 主要调用方：{@link cn.callfans.social.api.config.server.job.LiveRoomViewerMonitorJobHandler#triggerEntry}
     * 在每次入场派单前读取,与直播间当前人数比较,达到上限时跳过入场。
     *
     * @param projectId 项目ID
     * @return 峰值上限;主表无记录或字段为 {@code null} 时返回 {@code null}
     */
    public Integer getPeak(Long projectId) {
        if (projectId == null) {
            return null;
        }
        DispatchWaterLevelConfig config = configRepository.getService().getOne(
                new LambdaQueryWrapper<DispatchWaterLevelConfig>()
                        .eq(DispatchWaterLevelConfig::getProjectId, projectId)
                        .last("LIMIT 1"));
        return config != null ? config.getPeak() : null;
    }
}
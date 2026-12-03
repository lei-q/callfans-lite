package cn.callfans.social.api.config.server.job;

import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.enums.ProjectStatusEnum;
import cn.callfans.social.api.config.api.repository.DispatchProjectRepository;
import cn.callfans.social.api.config.api.service.dispatch.DispatchCoreService;
import cn.callfans.social.api.config.api.utils.RedisKeyUtils;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import static cn.callfans.social.api.config.api.utils.RedisKeyUtils.LIVE_ROOM_OVER_COUNTDOWN;

/**
 * 直播间结束 15 分钟倒计时扫描 Job。
 * <p>
 * <b>触发条件：</b>{@link cn.callfans.admin.websocket.WaterLevelWebSocketHandler} 在
 * 推送组合数据时，读取 {@link cn.callfans.social.api.config.server.impl.dispatch.strategy.LiveRoomViewerCache}
 * 最新一条缓存；若 {@code isOver=true}，首次写入
 * {@link RedisKeyUtils#LIVE_ROOM_OVER_COUNTDOWN} + projectId，value = 首次触发时间戳（毫秒）。
 * <p>
 * <b>本 Job 职责：</b>每分钟扫描该 key 前缀，距首次触发 ≥ 15 分钟且项目仍处于 EXECUTING 的 → 终止项目并 DEL key。
 * <p>
 * <b>取消路径：</b>前端调用
 * {@link cn.callfans.admin.social.controller.admin.dispatch.DispatchController#liveOverContinue}
 * → DEL 该 key → 本 Job 下次轮询扫描不到 → 不再触发终止。
 * <p>
 * <b>并发保护：</b>用 {@code SCAN} 替代 {@code KEYS} 避免阻塞 Redis；同一项目两台机器同时跑 Job
 * 时通过"先调用 {@code terminate()}，仅当终止成功后才 DEL key"保证至多触发一次终止。
 * terminate 内部已用 {@code projectStatus != EXECUTING} 判定幂等；DEL 放在 terminate 之后
 * 是为了 terminate 抛异常时 key 仍在 → 下次扫描重试，避免项目永远卡 EXECUTING。
 * <p>
 * <b>执行频率：</b>{@code @Scheduled(cron = "0 * * * * ?")}，与
 * {@link ProjectAutoTerminateJob} 对齐到分钟边界 :00。
 */
@Slf4j
@Component
public class LiveRoomOverCountdownJob {

    /** 倒计时窗口默认分钟数：null/非正数时按 15 fallback（与历史硬编码行为一致） */
    private static final int DEFAULT_COUNTDOWN_MINUTES = 15;

    @Resource
    private RedisTemplate<String, Object> redisTemplate;

    @Resource
    private DispatchProjectRepository dispatchProjectRepository;

    @Resource
    private DispatchCoreService dispatchCoreService;

    @Scheduled(cron = "0 * * * * ?")
    public void execute() {
        long now = System.currentTimeMillis();
        ScanOptions options = ScanOptions.scanOptions()
                .match(LIVE_ROOM_OVER_COUNTDOWN + "*")
                .count(256)
                .build();
        try (Cursor<String> cursor = redisTemplate.scan(options)) {
            while (cursor.hasNext()) {
                String key = cursor.next();
                if (StrUtil.isBlank(key)) {
                    continue;
                }
                String projectIdStr = key.substring(LIVE_ROOM_OVER_COUNTDOWN.length());
                if (StrUtil.isBlank(projectIdStr)) {
                    continue;
                }
                handleKey(key, projectIdStr, now);
            }
        } catch (Exception e) {
            log.error("直播间结束倒计时扫描异常", e);
        }
    }

    /**
     * 处理单个 key：读出首次触发时间戳，距 now 超过窗口则终止项目并 DEL key。
     * <p>
     * 幂等：DEL 已不存在的 key 不报错；终止只对 EXECUTING 状态生效。
     */
    private void handleKey(String key, String projectIdStr, long now) {
        Object raw;
        try {
            raw = redisTemplate.opsForValue().get(key);
        } catch (Exception e) {
            log.warn("直播间结束倒计时: 读 key 异常, projectId={}, err={}", projectIdStr, e.getMessage());
            return;
        }
        if (raw == null) {
            return;
        }
        long triggeredAt;
        try {
            if (raw instanceof Number n) {
                triggeredAt = n.longValue();
            } else {
                triggeredAt = Long.parseLong(String.valueOf(raw));
            }
        } catch (NumberFormatException nfe) {
            log.warn("直播间结束倒计时: 时间戳解析失败, projectId={}, raw={}", projectIdStr, raw);
            // 兜底：无法解析时直接清掉 key，避免脏数据残留
            safeDelete(key);
            return;
        }
        long elapsed = now - triggeredAt;
        Long projectId;
        try {
            projectId = Long.valueOf(projectIdStr);
        } catch (NumberFormatException nfe) {
            log.warn("直播间结束倒计时: projectId 非法, projectId={}", projectIdStr);
            safeDelete(key);
            return;
        }
        // ★ 修复：先查项目读出实际的倒计时分钟数再做判定。
        //   旧实现有一段 "elapsed < 15*60*1000" 的硬编码早出 return，
        //   导致用户配置 1-14 分钟的项目，elapsed 还没到 15 分钟就提前 return，
        //   永远走不到下面的精确判断 → 项目不会被终止（被静默放大为 15 分钟）。
        //   改为每次命中 key 都查 project 读 liveRoomOverCountdownMinutes：
        //   countdownKey 只在 isOver=true && !userContinued 时存在，正常运行时大部分时间无此 key，
        //   每分钟一次 DB 查询代价可接受，且不再有"小窗口项目永不终止"的 BUG。
        DispatchProject project;
        try {
            project = dispatchProjectRepository.getById(projectId);
        } catch (Exception e) {
            log.warn("直播间结束倒计时: 查询项目异常, projectId={}", projectId, e);
            return;
        }
        if (project == null) {
            log.warn("直播间结束倒计时: 项目不存在, projectId={}, 直接清 key", projectId);
            safeDelete(key);
            return;
        }
        if (project.getProjectStatus() != ProjectStatusEnum.EXECUTING) {
            log.info("直播间结束倒计时: 项目非执行中, 清 key 跳过终止, projectId={}, status={}",
                    projectId, project.getProjectStatus());
            safeDelete(key);
            return;
        }
        // 倒计时窗口动态从 project.liveRoomOverCountdownMinutes 读取，null/非正数按 15 fallback。
        int minutes = project.getLiveRoomOverCountdownMinutes() != null && project.getLiveRoomOverCountdownMinutes() > 0
                ? project.getLiveRoomOverCountdownMinutes()
                : DEFAULT_COUNTDOWN_MINUTES;
        long windowMs = (long) minutes * 60L * 1000L;
        if (elapsed < windowMs) {
            log.info("直播间结束倒计时: 项目配置的 {} 分钟窗口尚未到点, projectId={}, elapsed={}ms, 剩余={}ms",
                    minutes, projectId, elapsed, windowMs - elapsed);
            return;
        }
        boolean terminated = false;
        try {
            log.info("直播间结束倒计时: {} 分钟已到, 触发项目终止, projectId={}, elapsed={}ms, triggeredAt={}",
                    minutes, projectId, elapsed, triggeredAt);
            dispatchCoreService.terminate(String.valueOf(projectId));
            terminated = true;
        } catch (Exception e) {
            log.error("直播间结束倒计时: 终止项目异常, projectId={}, 下次扫描自动重试",
                    projectId, e);
        }
        // ★ 终止成功才 DEL key；失败时 key 保留供下次重试
        if (terminated) {
            safeDelete(key);
        }
    }

    private boolean safeDelete(String key) {
        try {
            Boolean deleted = redisTemplate.delete(key);
            return deleted != null && deleted;
        } catch (Exception e) {
            log.warn("直播间结束倒计时: DEL key 异常, key={}, err={}", key, e.getMessage());
            return false;
        }
    }
}
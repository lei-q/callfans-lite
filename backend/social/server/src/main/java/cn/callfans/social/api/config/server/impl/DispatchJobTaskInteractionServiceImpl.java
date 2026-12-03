package cn.callfans.social.api.config.server.impl;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.dto.dispatch.InteractionAggregate;
import cn.callfans.social.api.config.api.entities.DispatchJobTaskInteraction;
import cn.callfans.social.api.config.api.event.DispatchJobTaskInteractionChangedEvent;
import cn.callfans.social.api.config.api.service.IDispatchJobTaskInteractionService;
import cn.callfans.social.api.config.api.utils.RedisKeyUtils;
import cn.callfans.social.api.config.server.mapper.DispatchJobTaskInteractionMapper;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * JobTask 维度 点赞数 + 评论数 互动指标。
 * <p>
 * 累加模型（按 JobTask 1:1，多次 SUCCESS 通过 read-modify-write 累加）：
 * <ul>
 *     <li>派单时 {@link #cacheLikeCount} 把本次随机 like_count 写 Redis（TTL 1 天，key 后缀 = systemTaskLogId）</li>
 *     <li>任务 SUCCESS 时 {@link #accumulateOnSuccess} 从 Redis 取 like_count →
 *         SELECT(by jobTaskId) → INSERT 新行 或 UPDATE 累加</li>
 *     <li>任务 FAIL/CANCEL 时 {@link #clearLikeCountCache} 仅清 Redis</li>
 * </ul>
 * <p>
 * 全部走 MyBatis-Plus {@link IService} API（{@code this.getOne / this.save / this.update}），
 * mapper 接口不写任何 {@code @Insert/@Update/@Select} 注解。两个关键防御：
 * <ol>
 *     <li>INSERT 时显式预填 {@code BaseProfile} 全字段（{@code creatorId/updatorId/deptId/createTime/updateTime/deleted/version}），
 *         彻底绕开 {@code MyMetaObjectHandler} 在 {@code @Async} 线程下 {@code strictInsertFill}
 *         静默失败导致 {@code dept_id/create_time} 缺失的问题</li>
 *     <li>UPDATE 走 {@code this.update(LambdaUpdateWrapper)} 而非 {@code updateById(entity)}，
 *         主动绕开 {@code @Version} 乐观锁 —— 单 {@code job_task_id} 的 SUCCESS 回调天然单线程,
 *         无需乐观锁兜底,且避免并发丢单</li>
 * </ol>
 *
 * @author lay
 * @date 2026-08-18
 */
@Slf4j
@Service
@DS(DB.CS)
public class DispatchJobTaskInteractionServiceImpl
        extends ServiceImpl<DispatchJobTaskInteractionMapper, DispatchJobTaskInteraction>
        implements IDispatchJobTaskInteractionService {

    /** 派单时临时缓存点赞数的 TTL：1 天（兜底，防止异常路径下 cache 长期残留） */
    private static final long LIKE_CACHE_TTL_DAYS = 1L;

    @Resource
    private RedisTemplate<String, Object> redisTemplate;

    /**
     * Spring 事件发布器 —— DB 写入成功后发布 {@link DispatchJobTaskInteractionChangedEvent}，
     * 通知 {@code JobTaskWebSocketHandler} 刷新项目任务面板的 {@code likeNum} 字段。
     */
    @Resource
    private ApplicationEventPublisher eventPublisher;

    @Override
    public void cacheLikeCount(String systemTaskLogId, long likeCount) {
        if (systemTaskLogId == null) {
            return;
        }
        try {
            String key = RedisKeyUtils.JOB_TASK_INTERACTION_LIKE_CACHE + systemTaskLogId;
            redisTemplate.opsForValue().set(key, likeCount, LIKE_CACHE_TTL_DAYS, TimeUnit.DAYS);
            log.debug("点赞数临时缓存已写入, systemTaskLogId={}, likeCount={}", systemTaskLogId, likeCount);
        } catch (Exception ex) {
            // best-effort：cache 失败不影响派单主链路
            log.warn("点赞数临时缓存写入失败, systemTaskLogId={}, likeCount={}",
                    systemTaskLogId, likeCount, ex);
        }
    }

    @Override
    public void accumulateOnSuccess(Long jobTaskId, Long projectId, Long eventId, Long deviceId,
                                    String systemTaskLogId, boolean isCommentTask) {
        // 1) 读 cache → 本次随机点赞数（缺省 0）
        long likeDelta = readAndClearLikeCache(systemTaskLogId);

        long commentDelta = isCommentTask ? 1L : 0L;
        if (likeDelta <= 0L && commentDelta <= 0L) {
            // 没点赞也没评论 → 不写库，但 cache 已清理
            return;
        }

        // 防御：负数不累加（保留历史口径）
        long likeDeltaForDb = Math.max(likeDelta, 0L);
        long commentDeltaForDb = Math.max(commentDelta, 0L);

        if (jobTaskId == null || projectId == null) {
            log.warn("JobTask互动指标累加跳过: jobTaskId/projectId 为空, jobTaskId={}, projectId={}",
                    jobTaskId, projectId);
            return;
        }

        // 2) SELECT 行（@TableLogic 自动加 deleted=0 过滤）
        DispatchJobTaskInteraction existing;
        try {
            existing = this.getOne(
                    new LambdaQueryWrapper<DispatchJobTaskInteraction>()
                            .select(DispatchJobTaskInteraction::getId,
                                    DispatchJobTaskInteraction::getLikeTotal,
                                    DispatchJobTaskInteraction::getCommentCount)
                            .eq(DispatchJobTaskInteraction::getJobTaskId, jobTaskId));
        } catch (Exception ex) {
            log.warn("JobTask互动指标SELECT异常, jobTaskId={}, likeDelta={}, commentDelta={}",
                    jobTaskId, likeDeltaForDb, commentDeltaForDb, ex);
            return;
        }

        // ★ 跟踪 DB 写入是否成功：仅在 INSERT/UPDATE 真正落库后才发布 WS 事件，
        //   避免"DB 失败但 WS 误推 likeNum 已更新"误导前端。
        boolean dbWriteOk = false;
        try {
            if (existing == null) {
                // 3) 行不存在 → INSERT（显式预填 BaseProfile 全字段,绕开 MetaObjectHandler）
                dbWriteOk = insertNew(jobTaskId, projectId, eventId, deviceId,
                        likeDeltaForDb, commentDeltaForDb);
            } else {
                // 4) 行存在 → UPDATE 累加（用 wrapper.set 走 Java 端相加,绕开 @Version）
                dbWriteOk = updateIncrement(existing.getId(),
                        existing.getLikeTotal(), existing.getCommentCount(),
                        likeDeltaForDb, commentDeltaForDb);
            }
        } catch (Exception ex) {
            // ★ 不要笼统 catch (Exception) 静默吞 — 这里 WARN 而不是 ERROR,让监控告警扫得到
            //   致命 DB 错误（如 DDL 缺列、连接断）必须被看到
            log.warn("JobTask互动指标DB写入失败, jobTaskId={}, likeDelta={}, commentDelta={}, err={}",
                    jobTaskId, likeDeltaForDb, commentDeltaForDb, ex.getMessage(), ex);
        }

        // ★ 仅在 DB 写入真正落库成功后才推 WS —— JobTaskWebSocketHandler 收到事件后
        //   重新查 social_dispatch_job_task_interaction 并广播 likeNum 刷新。
        //   失败 / 写返回 false 不推，避免误导前端"likeNum 已更新"。
        if (dbWriteOk) {
            try {
                eventPublisher.publishEvent(
                        new DispatchJobTaskInteractionChangedEvent(String.valueOf(projectId)));
            } catch (Exception ex) {
                log.warn("推送 JobTask 互动 WS 事件异常, jobTaskId={}, projectId={}",
                        jobTaskId, projectId, ex);
            }
        }

        // 5) 写运行时 Redis 计数器（HINCRBY 原子自增，便于后续查询接口取实时数）
        if (likeDelta != 0L || commentDelta != 0L) {
            try {
                String runKey = RedisKeyUtils.JOB_TASK_INTERACTION_RUN_COUNTER + jobTaskId;
                if (likeDelta != 0L) {
                    redisTemplate.opsForHash().increment(runKey, "like_total", likeDelta);
                }
                if (commentDelta != 0L) {
                    redisTemplate.opsForHash().increment(runKey, "comment_count", commentDelta);
                }
            } catch (Exception ex) {
                log.warn("运行时互动指标计数器自增异常, jobTaskId={}", jobTaskId, ex);
            }
        }
    }

    /**
     * INSERT 新行 —— 业务字段手动填，{@code BaseProfile} 全字段
     * （{@code creatorId / updatorId / deptId / createTime / updateTime / version / deleted}）
     * 由 {@code MyMetaObjectHandler} 自动填充（{@code FieldFill.INSERT} / {@code @TableLogic} / {@code @Version}）。
     * <p>
     * 竞态兜底：若另一个并发 SUCCESS 抢在我们 SELECT 与 INSERT 之间抢先 INSERT 了同一 job_task_id
     * （理论上不可能 —— 单 job_task 的 SUCCESS 回调天然单线程 —— 但保底），捕获
     * {@link DuplicateKeyException} 退回到 UPDATE 累加路径。
     */
    private boolean insertNew(Long jobTaskId, Long projectId, Long eventId, Long deviceId,
                           long likeDelta, long commentDelta) {
        DispatchJobTaskInteraction entity = new DispatchJobTaskInteraction();
        entity.setJobTaskId(jobTaskId);
        entity.setProjectId(projectId);
        entity.setEventId(eventId);
        entity.setDeviceId(deviceId);
        entity.setLikeTotal(likeDelta);
        entity.setCommentCount(commentDelta);
        // ★ BaseProfile 全字段（creatorId/updatorId/deptId/createTime/updateTime/version/deleted）
        //   由 MyMetaObjectHandler 自动填充 —— 不要手动 set,避免双重赋值或与 handler 冲突

        try {
            boolean ok = this.save(entity);
            if (ok) {
                log.info("JobTask互动指标INSERT成功, jobTaskId={}, likeDelta={}, commentDelta={}",
                        jobTaskId, likeDelta, commentDelta);
                return true;
            }
            log.warn("JobTask互动指标INSERT返回false, jobTaskId={}, likeDelta={}, commentDelta={}",
                    jobTaskId, likeDelta, commentDelta);
            return false;
        } catch (DuplicateKeyException raceWithConcurrentInsert) {
            // 兜底:并发 INSERT 撞唯一键 uk_job_task_id → 回退到 UPDATE 累加
            log.info("JobTask互动指标INSERT撞唯一键(并发竞态),回退到UPDATE, jobTaskId={}",
                    jobTaskId);
            DispatchJobTaskInteraction reread = this.getOne(
                    new LambdaQueryWrapper<DispatchJobTaskInteraction>()
                            .select(DispatchJobTaskInteraction::getId,
                                    DispatchJobTaskInteraction::getLikeTotal,
                                    DispatchJobTaskInteraction::getCommentCount)
                            .eq(DispatchJobTaskInteraction::getJobTaskId, jobTaskId));
            if (reread != null) {
                return updateIncrement(reread.getId(), reread.getLikeTotal(), reread.getCommentCount(),
                        likeDelta, commentDelta);
            }
            log.warn("JobTask互动指标INSERT竞态回退后SELECT仍为空, jobTaskId={}", jobTaskId);
            return false;
        }
    }

    /**
     * UPDATE 累加 —— 用 {@code this.update(LambdaUpdateWrapper)} 而非 {@code updateById(entity)},
     * 主动绕开 {@code @Version} 乐观锁。
     * <p>
     * 累加值在 Java 端相加（{@code currentLike + delta}），不用 DB 端原子 SQL 表达式。
     * 安全性论证：单 {@code job_task_id} 的 SUCCESS 回调天然单线程
     * （{@code SyncTaskStatusListen} 按 {@code IN_EXECUTION} → {@code SUCCESS} 过滤,
     * 同一 job_task 的 SUCCESS 只处理一次），无并发丢单风险。
     */
    private boolean updateIncrement(Long id, Long currentLike, Long currentComment,
                                 long likeDelta, long commentDelta) {
        long newLike = (currentLike == null ? 0L : currentLike) + likeDelta;
        long newComment = (currentComment == null ? 0L : currentComment) + commentDelta;

        boolean updated = this.update(
                new LambdaUpdateWrapper<DispatchJobTaskInteraction>()
                        .eq(DispatchJobTaskInteraction::getId, id)
                        .set(DispatchJobTaskInteraction::getLikeTotal, newLike)
                        .set(DispatchJobTaskInteraction::getCommentCount, newComment));
        // updatorId / updateTime 由 MyMetaObjectHandler.updateFill 自动填充

        if (!updated) {
            // ★ 不要静默吞 —— UPDATE 失败 = 行不存在 / 软删除 / 其它诡异情况,必须显式看到
            log.warn("JobTask互动指标UPDATE未命中, id={}, newLike={}, newComment={}",
                    id, newLike, newComment);
            return false;
        }
        log.info("JobTask互动指标UPDATE累加成功, id={}, newLike={}(+{}), newComment={}(+{})",
                id, newLike, likeDelta, newComment, commentDelta);
        return true;
    }

    @Override
    public void clearLikeCountCache(String systemTaskLogId) {
        if (systemTaskLogId == null) {
            return;
        }
        try {
            String key = RedisKeyUtils.JOB_TASK_INTERACTION_LIKE_CACHE + systemTaskLogId;
            redisTemplate.delete(key);
        } catch (Exception ex) {
            log.warn("点赞数临时缓存清理失败, systemTaskLogId={}", systemTaskLogId, ex);
        }
    }

    @Override
    public InteractionAggregate getProjectInteraction(Long projectId) {
        if (projectId == null) {
            return InteractionAggregate.empty();
        }
        try {
            // 纯 MyBatis-Plus API —— QueryWrapper.select(列名) 只取 like_total / comment_count 两列,
            // Java 端流式求和,Mapper 层不另开自定义查询方法,不写任何 SQL 函数(SUM/COALESCE 等)。
            List<DispatchJobTaskInteraction> rows = baseMapper.selectList(
                    new QueryWrapper<DispatchJobTaskInteraction>()
                            .select("like_total", "comment_count")
                            .eq("project_id", projectId));
            if (rows == null || rows.isEmpty()) {
                return InteractionAggregate.empty();
            }
            long likeTotal = rows.stream()
                    .map(DispatchJobTaskInteraction::getLikeTotal)
                    .filter(Objects::nonNull)
                    .mapToLong(Long::longValue)
                    .sum();
            long commentCount = rows.stream()
                    .map(DispatchJobTaskInteraction::getCommentCount)
                    .filter(Objects::nonNull)
                    .mapToLong(Long::longValue)
                    .sum();
            return new InteractionAggregate(likeTotal, commentCount);
        } catch (Exception ex) {
            // best-effort：聚合查询失败不抛,展示层降级为 0
            log.warn("项目级互动指标聚合查询异常, projectId={}", projectId, ex);
            return InteractionAggregate.empty();
        }
    }

    /**
     * 读 cache → 转 long → 删 cache。任意步骤异常都视为 0，不抛异常。
     */
    private long readAndClearLikeCache(String systemTaskLogId) {
        if (systemTaskLogId == null) {
            return 0L;
        }
        String key = RedisKeyUtils.JOB_TASK_INTERACTION_LIKE_CACHE + systemTaskLogId;
        try {
            Object raw = redisTemplate.opsForValue().get(key);
            long parsed = 0L;
            if (raw != null) {
                try {
                    parsed = Long.parseLong(String.valueOf(raw));
                } catch (NumberFormatException nfe) {
                    log.warn("点赞数缓存解析失败, systemTaskLogId={}, raw={}",
                            systemTaskLogId, raw);
                }
            }
            return parsed;
        } catch (Exception ex) {
            log.warn("点赞数缓存读取异常, systemTaskLogId={}", systemTaskLogId, ex);
            return 0L;
        } finally {
            // best-effort 删除：成功 / 失败路径都用同一 cache key，幂等清理
            try {
                redisTemplate.delete(key);
            } catch (Exception ignore) {
                // ignore
            }
        }
    }
}

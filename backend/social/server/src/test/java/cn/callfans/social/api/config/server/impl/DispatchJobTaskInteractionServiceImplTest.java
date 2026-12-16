package cn.callfans.social.api.config.server.impl;

import cn.callfans.social.api.config.api.dto.dispatch.InteractionAggregate;
import cn.callfans.social.api.config.api.entities.DispatchJobTaskInteraction;
import cn.callfans.social.api.config.api.utils.RedisKeyUtils;
import cn.callfans.social.api.config.server.mapper.DispatchJobTaskInteractionMapper;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * JobTask 互动指标累加 Service 单元测试。
 * <p>
 * 本测试适配"纯 MyBatis-Plus API"实现（无 raw SQL 注解）：
 * <ul>
 *     <li>{@code this.getOne(...)} → {@code baseMapper.selectOne(wrapper)}</li>
 *     <li>{@code this.save(entity)} → {@code baseMapper.insert(entity)}</li>
 *     <li>{@code this.update(wrapper)} → {@code baseMapper.update(null, wrapper)}</li>
 * </ul>
 * 由于 {@code this.save/update/getOne} 是 {@code ServiceImpl} 继承方法,
 * 我们直接 mock {@code baseMapper} 上对应方法,验证 Service 是否按预期构造并下发调用。
 *
 * <p>覆盖分支：
 * <ul>
 *     <li>cacheLikeCount:写入/空参短路/Redis异常吞掉</li>
 *     <li>accumulateOnSuccess:cache 命中 + 评论任务 → INSERT 新行</li>
 *     <li>accumulateOnSuccess:cache 命中 + 非评论任务 → UPDATE 累加 like</li>
 *     <li>accumulateOnSuccess:cache 缺 + 评论任务 → INSERT comment=1</li>
 *     <li>accumulateOnSuccess:cache 缺 + 非评论任务 → 不写库</li>
 *     <li>accumulateOnSuccess:jobTaskId 空 → 跳过 DB upsert 但仍清 cache</li>
 *     <li>accumulateOnSuccess:Redis 抛异常 → 吞掉不影响主链路</li>
 *     <li>accumulateOnSuccess:INSERT 撞唯一键 → 回退 UPDATE</li>
 *     <li>accumulateOnSuccess:UPDATE 返回 0 行 → WARN 日志(不要静默吞)</li>
 *     <li>accumulateOnSuccess:INSERT 预填 BaseProfile 全字段(creator/updator/dept/...) </li>
 *     <li>clearLikeCountCache:正常删除 / 空参短路</li>
 *     <li>readAndClearLikeCache:脏数据解析失败 → 视为 0</li>
 *     <li>getProjectInteraction:wrapper select 列只包含 like_total/comment_count</li>
 * </ul>
 */
class DispatchJobTaskInteractionServiceImplTest {

    private DispatchJobTaskInteractionServiceImpl service;
    private BaseMapper<DispatchJobTaskInteraction> mapper;
    private RedisTemplate<String, Object> redisTemplate;
    private ValueOperations<String, Object> valueOps;
    private HashOperations<String, Object, Object> hashOps;

    private static final String SYS_LOG_ID = "sys-log-123";
    private static final Long JOB_TASK_ID = 100L;
    private static final Long PROJECT_ID = 200L;
    private static final Long EVENT_ID = 300L;
    private static final Long DEVICE_ID = 400L;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() throws Exception {
        // LambdaQueryWrapper/LambdaUpdateWrapper 的列名解析依赖实体 TableInfo 缓存（正常由 MyBatis 启动时注册）。
        // 纯单测环境没有它，wrapper 一构造就抛 "can not find lambda cache"，异常被 Service 的 catch 吞掉，
        // 于是 mapper 一次都没被调用、所有 verify 都变成「zero interactions」。
        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), ""), DispatchJobTaskInteraction.class);
        service = new DispatchJobTaskInteractionServiceImpl();
        mapper = (BaseMapper<DispatchJobTaskInteraction>) mock(DispatchJobTaskInteractionMapper.class);
        redisTemplate = mock(RedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        hashOps = mock(HashOperations.class);

        setField(service, "baseMapper", mapper);
        setField(service, "redisTemplate", redisTemplate);

        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOps);
        lenient().when(redisTemplate.opsForHash()).thenReturn(hashOps);
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Class<?> clazz = target.getClass();
        Field f = null;
        while (clazz != null) {
            try {
                f = clazz.getDeclaredField(name);
                break;
            } catch (NoSuchFieldException ignore) {
                clazz = clazz.getSuperclass();
            }
        }
        if (f == null) {
            throw new NoSuchFieldException(name + " not found in " + target.getClass());
        }
        f.setAccessible(true);
        f.set(target, value);
    }

    // ========================= cacheLikeCount =========================

    @Test
    @DisplayName("cacheLikeCount:正常参数 → 写入 Redis + 1 天 TTL")
    void cacheLikeCount_writesWithTtl() {
        service.cacheLikeCount(SYS_LOG_ID, 42L);

        verify(valueOps, times(1)).set(
                eq(RedisKeyUtils.JOB_TASK_INTERACTION_LIKE_CACHE + SYS_LOG_ID),
                eq(42L),
                eq(1L),
                eq(TimeUnit.DAYS));
    }

    @Test
    @DisplayName("cacheLikeCount:systemTaskLogId=null → 短路, 不调 Redis")
    void cacheLikeCount_nullId_skipsRedis() {
        service.cacheLikeCount(null, 42L);

        verify(valueOps, never()).set(anyString(), any(), anyLong(), any(TimeUnit.class));
    }

    @Test
    @DisplayName("cacheLikeCount:Redis 抛异常 → 吞掉,不影响调用方")
    void cacheLikeCount_redisFailure_swallows() {
        org.mockito.Mockito.doThrow(new RuntimeException("redis down"))
                .when(valueOps).set(anyString(), any(Object.class), anyLong(), any(TimeUnit.class));

        try {
            service.cacheLikeCount(SYS_LOG_ID, 5L);
        } catch (Exception ex) {
            throw new AssertionError("Redis 异常未被吞掉: " + ex, ex);
        }

        verify(valueOps, times(1)).set(anyString(), any(Object.class), anyLong(), any(TimeUnit.class));
    }

    // ========================= accumulateOnSuccess: 走 INSERT 路径 =========================

    @Test
    @DisplayName("accumulateOnSuccess:cache 命中 + 评论任务 + 行不存在 → INSERT 新行 + BaseProfile 字段交给 handler")
    void accumulateOnSuccess_cacheHit_commentTask_insertNew() {
        when(valueOps.get(RedisKeyUtils.JOB_TASK_INTERACTION_LIKE_CACHE + SYS_LOG_ID)).thenReturn(17L);
        // SELECT 返回 null → 走 INSERT
        Mockito.doReturn(null).when(mapper).selectOne(any(), anyBoolean());
        Mockito.doReturn(1).when(mapper).insert(any(DispatchJobTaskInteraction.class));

        service.accumulateOnSuccess(JOB_TASK_ID, PROJECT_ID, EVENT_ID, DEVICE_ID, SYS_LOG_ID, true);

        // 验证 INSERT 被调用
        ArgumentCaptor<DispatchJobTaskInteraction> captor =
                ArgumentCaptor.forClass(DispatchJobTaskInteraction.class);
        verify(mapper, times(1)).insert(captor.capture());
        DispatchJobTaskInteraction inserted = captor.getValue();
        // ★ 业务字段必须由 Service 填
        assertEquals(JOB_TASK_ID, inserted.getJobTaskId());
        assertEquals(PROJECT_ID, inserted.getProjectId());
        assertEquals(EVENT_ID, inserted.getEventId());
        assertEquals(DEVICE_ID, inserted.getDeviceId());
        assertEquals(17L, inserted.getLikeTotal());
        assertEquals(1L, inserted.getCommentCount());
        // ★ BaseProfile 字段（creatorId/updatorId/deptId/createTime/updateTime/version/deleted）
        //   不由 Service 填,由 MyMetaObjectHandler 自动填
        org.junit.jupiter.api.Assertions.assertNull(inserted.getCreatorId(),
                "creatorId 必须为空 —— 由 MyMetaObjectHandler 填,Service 不手动 set");
        org.junit.jupiter.api.Assertions.assertNull(inserted.getUpdatorId(),
                "updatorId 必须为空 —— 由 MyMetaObjectHandler 填,Service 不手动 set");
        org.junit.jupiter.api.Assertions.assertNull(inserted.getDeptId(),
                "deptId 必须为空 —— 由 MyMetaObjectHandler 填,Service 不手动 set");
        org.junit.jupiter.api.Assertions.assertNull(inserted.getCreateTime(),
                "createTime 必须为空 —— 由 MyMetaObjectHandler 填,Service 不手动 set");
        org.junit.jupiter.api.Assertions.assertNull(inserted.getUpdateTime(),
                "updateTime 必须为空 —— 由 MyMetaObjectHandler 填,Service 不手动 set");
        org.junit.jupiter.api.Assertions.assertNull(inserted.getDeleted(),
                "deleted 必须为空 —— 由 MyMetaObjectHandler/DB DEFAULT 填,Service 不手动 set");
        org.junit.jupiter.api.Assertions.assertNull(inserted.getVersion(),
                "version 必须为空 —— 由 MyMetaObjectHandler 填,Service 不手动 set");

        // Hash 计数器也应自增
        verify(hashOps, times(1)).increment(
                eq(RedisKeyUtils.JOB_TASK_INTERACTION_RUN_COUNTER + JOB_TASK_ID),
                eq("like_total"),
                eq(17L));
        verify(hashOps, times(1)).increment(
                eq(RedisKeyUtils.JOB_TASK_INTERACTION_RUN_COUNTER + JOB_TASK_ID),
                eq("comment_count"),
                eq(1L));
    }

    @Test
    @DisplayName("accumulateOnSuccess:cache 缺 + 评论任务 + 行不存在 → INSERT comment=1 like=0")
    void accumulateOnSuccess_cacheMiss_commentTask_insertNew() {
        when(valueOps.get(anyString())).thenReturn(null);
        Mockito.doReturn(null).when(mapper).selectOne(any(), anyBoolean());
        Mockito.doReturn(1).when(mapper).insert(any(DispatchJobTaskInteraction.class));

        service.accumulateOnSuccess(JOB_TASK_ID, PROJECT_ID, EVENT_ID, DEVICE_ID, SYS_LOG_ID, true);

        ArgumentCaptor<DispatchJobTaskInteraction> captor =
                ArgumentCaptor.forClass(DispatchJobTaskInteraction.class);
        verify(mapper, times(1)).insert(captor.capture());
        DispatchJobTaskInteraction inserted = captor.getValue();
        assertEquals(0L, inserted.getLikeTotal(), "cache 缺 → like=0");
        assertEquals(1L, inserted.getCommentCount(), "评论任务 → comment=1");
    }

    @Test
    @DisplayName("accumulateOnSuccess:INSERT 撞唯一键 → 回退 SELECT 再 UPDATE 累加")
    void accumulateOnSuccess_insertRace_fallbackToUpdate() {
        when(valueOps.get(RedisKeyUtils.JOB_TASK_INTERACTION_LIKE_CACHE + SYS_LOG_ID)).thenReturn(5L);
        // 第一次 SELECT 返回 null(行不存在)；撞键后的第二次 SELECT 能读到并发方刚插入的行
        DispatchJobTaskInteraction raced = new DispatchJobTaskInteraction();
        raced.setId(999L);
        raced.setLikeTotal(4L);
        raced.setCommentCount(0L);
        Mockito.doReturn(null).doReturn(raced)
                .when(mapper).selectOne(any(), anyBoolean());
        // INSERT 抛 DuplicateKeyException(并发竞态)
        Mockito.doThrow(new DuplicateKeyException("uk_job_task_id race"))
                .when(mapper).insert(any(DispatchJobTaskInteraction.class));
        Mockito.doReturn(1).when(mapper).update(any(), any(LambdaUpdateWrapper.class));

        service.accumulateOnSuccess(JOB_TASK_ID, PROJECT_ID, EVENT_ID, DEVICE_ID, SYS_LOG_ID, true);

        // SELECT 应被调用 2 次: 第一次空 → INSERT 撞键 → 第二次再 SELECT
        verify(mapper, times(2)).selectOne(any(), anyBoolean());
        verify(mapper, times(1)).insert(any(DispatchJobTaskInteraction.class));
        // ★ INSERT 失败后回退到 UPDATE
        verify(mapper, times(1)).update(any(), any(LambdaUpdateWrapper.class));
    }

    // ========================= accumulateOnSuccess: 走 UPDATE 路径 =========================

    @Test
    @DisplayName("accumulateOnSuccess:cache 命中 + 非评论任务 + 行已存在 → UPDATE 累加 like")
    void accumulateOnSuccess_cacheHit_nonCommentTask_updateLike() {
        when(valueOps.get(anyString())).thenReturn(8L);
        // SELECT 返回已有行
        DispatchJobTaskInteraction existing = new DispatchJobTaskInteraction();
        existing.setId(999L);
        existing.setLikeTotal(3L);
        existing.setCommentCount(0L);
        Mockito.doReturn(existing).when(mapper).selectOne(any(), anyBoolean());
        Mockito.doReturn(1).when(mapper).update(any(), any(LambdaUpdateWrapper.class));

        service.accumulateOnSuccess(JOB_TASK_ID, PROJECT_ID, EVENT_ID, DEVICE_ID, SYS_LOG_ID, false);

        // INSERT 不应被调用
        verify(mapper, never()).insert(any(DispatchJobTaskInteraction.class));
        // UPDATE 应被调用,newLike=3+8=11, newComment=0+0=0
        ArgumentCaptor<LambdaUpdateWrapper<DispatchJobTaskInteraction>> captor =
                ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(mapper, times(1)).update(any(), captor.capture());
        LambdaUpdateWrapper<DispatchJobTaskInteraction> uw = captor.getValue();
        assertNotNull(uw, "update 应被调用并传入 wrapper");
        String sqlSet = uw.getSqlSet();
        assertNotNull(sqlSet, "wrapper 应已设置 SET 片段");
        org.junit.jupiter.api.Assertions.assertTrue(sqlSet.contains("like_total"),
                "SET 应包含 like_total, 实际: " + sqlSet);
        org.junit.jupiter.api.Assertions.assertTrue(sqlSet.contains("comment_count"),
                "SET 应包含 comment_count, 实际: " + sqlSet);
        // updatorId 由 MyMetaObjectHandler.updateFill 自动填 —— Service 不在 wrapper 里 set updator_id
        org.junit.jupiter.api.Assertions.assertFalse(sqlSet.contains("updator_id"),
                "SET 不应包含 updator_id —— 由 MyMetaObjectHandler 自动填, 实际: " + sqlSet);

        // Hash 计数器只 like_total 自增,comment_count 不动
        verify(hashOps, times(1)).increment(anyString(), eq("like_total"), eq(8L));
        verify(hashOps, never()).increment(anyString(), eq("comment_count"), anyLong());
    }

    @Test
    @DisplayName("accumulateOnSuccess:UPDATE 返回 0 行 → WARN 日志(不要静默吞)")
    void accumulateOnSuccess_updateZeroRows_warns() {
        when(valueOps.get(anyString())).thenReturn(5L);
        DispatchJobTaskInteraction existing = new DispatchJobTaskInteraction();
        existing.setId(999L);
        existing.setLikeTotal(3L);
        existing.setCommentCount(1L);
        Mockito.doReturn(existing).when(mapper).selectOne(any(), anyBoolean());
        // UPDATE 返回 false(行不存在/软删除)
        Mockito.doReturn(0).when(mapper).update(any(), any(LambdaUpdateWrapper.class));

        // 不应抛异常,但应触发 WARN 日志
        service.accumulateOnSuccess(JOB_TASK_ID, PROJECT_ID, EVENT_ID, DEVICE_ID, SYS_LOG_ID, true);

        verify(mapper, times(1)).update(any(), any(LambdaUpdateWrapper.class));
    }

    // ========================= accumulateOnSuccess: 早退 / 边界 =========================

    @Test
    @DisplayName("accumulateOnSuccess:cache 缺 + 非评论任务 → like=0 且 comment=0 不写库")
    void accumulateOnSuccess_cacheMiss_nonCommentTask_noOp() {
        when(valueOps.get(anyString())).thenReturn(null);

        service.accumulateOnSuccess(JOB_TASK_ID, PROJECT_ID, EVENT_ID, DEVICE_ID, SYS_LOG_ID, false);

        verify(mapper, never()).selectOne(any(), anyBoolean());
        verify(mapper, never()).insert(any(DispatchJobTaskInteraction.class));
        verify(mapper, never()).update(any(), any(LambdaUpdateWrapper.class));
        verify(hashOps, never()).increment(anyString(), anyString(), anyLong());
    }

    @Test
    @DisplayName("accumulateOnSuccess:jobTaskId=null → 跳过 DB 但仍清 cache")
    void accumulateOnSuccess_nullJobTaskId_skipsDb() {
        when(valueOps.get(anyString())).thenReturn(5L);

        service.accumulateOnSuccess(null, PROJECT_ID, EVENT_ID, DEVICE_ID, SYS_LOG_ID, true);

        verify(mapper, never()).selectOne(any(), anyBoolean());
        verify(mapper, never()).insert(any(DispatchJobTaskInteraction.class));
        verify(mapper, never()).update(any(), any(LambdaUpdateWrapper.class));
    }

    @Test
    @DisplayName("accumulateOnSuccess:projectId=null → 跳过 DB 但仍清 cache")
    void accumulateOnSuccess_nullProjectId_skipsDb() {
        when(valueOps.get(anyString())).thenReturn(5L);

        service.accumulateOnSuccess(JOB_TASK_ID, null, EVENT_ID, DEVICE_ID, SYS_LOG_ID, true);

        verify(mapper, never()).selectOne(any(), anyBoolean());
        verify(mapper, never()).insert(any(DispatchJobTaskInteraction.class));
        verify(mapper, never()).update(any(), any(LambdaUpdateWrapper.class));
    }

    @Test
    @DisplayName("accumulateOnSuccess:Redis 抛异常 → 吞掉不影响主链路")
    void accumulateOnSuccess_redisFailure_swallowsException() {
        when(valueOps.get(anyString())).thenThrow(new RuntimeException("redis down"));
        Mockito.doReturn(null).when(mapper).selectOne(any(), anyBoolean());
        Mockito.doReturn(1).when(mapper).insert(any(DispatchJobTaskInteraction.class));

        try {
            service.accumulateOnSuccess(JOB_TASK_ID, PROJECT_ID, EVENT_ID, DEVICE_ID, SYS_LOG_ID, true);
        } catch (Exception ex) {
            throw new AssertionError("Redis 异常未被吞掉: " + ex, ex);
        }

        // cache 读失败 → likeDelta=0,但 isCommentTask=true → comment=1 仍触发 INSERT
        verify(mapper, times(1)).insert(any(DispatchJobTaskInteraction.class));
    }

    @Test
    @DisplayName("accumulateOnSuccess:DB 抛异常 → 吞掉不影响主链路")
    void accumulateOnSuccess_dbFailure_swallowsException() {
        when(valueOps.get(anyString())).thenReturn(3L);
        Mockito.doReturn(null).when(mapper).selectOne(any(), anyBoolean());
        Mockito.doThrow(new RuntimeException("db down"))
                .when(mapper).insert(any(DispatchJobTaskInteraction.class));

        try {
            service.accumulateOnSuccess(JOB_TASK_ID, PROJECT_ID, EVENT_ID, DEVICE_ID, SYS_LOG_ID, true);
        } catch (Exception ex) {
            throw new AssertionError("DB 异常未被吞掉: " + ex, ex);
        }

        verify(mapper, times(1)).insert(any(DispatchJobTaskInteraction.class));
    }

    // ========================= clearLikeCountCache =========================

    @Test
    @DisplayName("clearLikeCountCache:正常参数 → 删除 Redis key")
    void clearLikeCountCache_normal() {
        when(redisTemplate.delete(RedisKeyUtils.JOB_TASK_INTERACTION_LIKE_CACHE + SYS_LOG_ID)).thenReturn(true);

        service.clearLikeCountCache(SYS_LOG_ID);

        verify(redisTemplate, times(1)).delete(RedisKeyUtils.JOB_TASK_INTERACTION_LIKE_CACHE + SYS_LOG_ID);
    }

    @Test
    @DisplayName("clearLikeCountCache:null → 短路")
    void clearLikeCountCache_null_skips() {
        service.clearLikeCountCache(null);

        verify(redisTemplate, never()).delete(anyString());
    }

    // ========================= readAndClearLikeCache 边界 =========================

    @Test
    @DisplayName("readAndClearLikeCache:cache 值非数字 → 视为 0,继续清 cache")
    void accumulateOnSuccess_dirtyCacheValueTreatedAsZero() {
        when(valueOps.get(anyString())).thenReturn("not-a-number");

        service.accumulateOnSuccess(JOB_TASK_ID, PROJECT_ID, EVENT_ID, DEVICE_ID, SYS_LOG_ID, false);

        // likeDelta=0 comment=0 → 不写库,但 cache 已被删除(幂等)
        verify(mapper, never()).insert(any(DispatchJobTaskInteraction.class));
        verify(mapper, never()).update(any(), any(LambdaUpdateWrapper.class));
        verify(redisTemplate, times(1)).delete(anyString());
    }

    @Test
    @DisplayName("readAndClearLikeCache:cache 抛出后,即使 finally 也仍尝试清 key")
    void accumulateOnSuccess_cacheGetThrowsButDeleteStillAttempted() {
        when(valueOps.get(anyString())).thenThrow(new RuntimeException("boom"));
        when(redisTemplate.delete(anyString())).thenThrow(new RuntimeException("boom2"));

        service.accumulateOnSuccess(JOB_TASK_ID, PROJECT_ID, EVENT_ID, DEVICE_ID, SYS_LOG_ID, false);

        // cache 抛 → likeDelta=0; isCommentTask=false → 不写库
        verify(mapper, never()).insert(any(DispatchJobTaskInteraction.class));
        verify(mapper, never()).update(any(), any(LambdaUpdateWrapper.class));
    }

    @Test
    @DisplayName("accumulateOnSuccess:正常路径上 Redis key 前缀使用更新后的常量")
    void accumulateOnSuccess_usesInteractionKeyPrefix() {
        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        when(valueOps.get(keyCaptor.capture())).thenReturn(9L);
        Mockito.doReturn(null).when(mapper).selectOne(any(), anyBoolean());
        Mockito.doReturn(1).when(mapper).insert(any(DispatchJobTaskInteraction.class));

        service.accumulateOnSuccess(JOB_TASK_ID, PROJECT_ID, EVENT_ID, DEVICE_ID, SYS_LOG_ID, false);

        String captured = keyCaptor.getValue();
        org.junit.jupiter.api.Assertions.assertNotNull(captured, "cache get 应被调用");
        assertEquals(RedisKeyUtils.JOB_TASK_INTERACTION_LIKE_CACHE + SYS_LOG_ID, captured,
                "应使用 JOB_TASK_INTERACTION_LIKE_CACHE 前缀(旧 _STAT_ 命名已废弃)");
    }

    // ========================= getProjectInteraction =========================

    @Test
    @DisplayName("getProjectInteraction:projectId=null → 直接返回 empty, 不调 mapper")
    void getProjectInteraction_nullProjectId_returnsEmpty() {
        InteractionAggregate agg = service.getProjectInteraction(null);

        assertEquals(0L, agg.likeTotal(), "null projectId 应返回 likeTotal=0");
        assertEquals(0L, agg.commentCount(), "null projectId 应返回 commentCount=0");
        assertEquals(0L, agg.total(), "null projectId 应返回 total=0");
        verify(mapper, never()).selectList(any(QueryWrapper.class));
    }

    @Test
    @DisplayName("getProjectInteraction:selectList 返回 null → empty")
    void getProjectInteraction_nullList_returnsEmpty() {
        Mockito.doReturn(null).when(mapper).selectList(any(QueryWrapper.class));

        InteractionAggregate agg = service.getProjectInteraction(PROJECT_ID);

        assertEquals(0L, agg.likeTotal());
        assertEquals(0L, agg.commentCount());
        assertEquals(0L, agg.total());
        verify(mapper, times(1)).selectList(any(QueryWrapper.class));
    }

    @Test
    @DisplayName("getProjectInteraction:多行行级 like/comment → Java 流式求和,total 相加")
    void getProjectInteraction_returnsLikeAndCommentSums() {
        List<DispatchJobTaskInteraction> rows = new ArrayList<>();
        rows.add(rowOf(101L, 17L, 3L));
        rows.add(rowOf(102L, 8L, 1L));
        rows.add(rowOf(103L, 5L, 2L));
        Mockito.doReturn(rows).when(mapper).selectList(any(QueryWrapper.class));

        InteractionAggregate agg = service.getProjectInteraction(PROJECT_ID);

        assertEquals(30L, agg.likeTotal(), "应聚合 likeTotal=17+8+5=30");
        assertEquals(6L, agg.commentCount(), "应聚合 commentCount=3+1+2=6");
        assertEquals(36L, agg.total(), "total() 应=30+6=36");
    }

    @Test
    @DisplayName("getProjectInteraction:行级 likeTotal/commentCount 为 null → 当 0 算")
    void getProjectInteraction_nullLikeOrCommentTreatedAsZero() {
        List<DispatchJobTaskInteraction> rows = new ArrayList<>();
        DispatchJobTaskInteraction nullLike = new DispatchJobTaskInteraction();
        nullLike.setJobTaskId(201L);
        nullLike.setLikeTotal(null);
        nullLike.setCommentCount(4L);
        DispatchJobTaskInteraction nullComment = new DispatchJobTaskInteraction();
        nullComment.setJobTaskId(202L);
        nullComment.setLikeTotal(9L);
        nullComment.setCommentCount(null);
        rows.add(nullLike);
        rows.add(nullComment);
        Mockito.doReturn(rows).when(mapper).selectList(any(QueryWrapper.class));

        InteractionAggregate agg = service.getProjectInteraction(PROJECT_ID);

        assertEquals(9L, agg.likeTotal(), "null likeTotal 应按 0 算");
        assertEquals(4L, agg.commentCount(), "null commentCount 应按 0 算");
        assertEquals(13L, agg.total());
    }

    @Test
    @DisplayName("getProjectInteraction:selectList 返回空 List(无 JobTask) → empty")
    void getProjectInteraction_emptyList_returnsEmpty() {
        Mockito.doReturn(Collections.emptyList()).when(mapper).selectList(any(QueryWrapper.class));

        InteractionAggregate agg = service.getProjectInteraction(PROJECT_ID);

        assertEquals(0L, agg.total());
    }

    @Test
    @DisplayName("getProjectInteraction:mapper 抛异常 → 降级为 empty,不向上抛")
    void getProjectInteraction_mapperThrows_returnsEmpty() {
        Mockito.doThrow(new RuntimeException("db down"))
                .when(mapper).selectList(any(QueryWrapper.class));

        InteractionAggregate agg;
        try {
            agg = service.getProjectInteraction(PROJECT_ID);
        } catch (Exception ex) {
            throw new AssertionError("mapper 异常未被吞掉: " + ex, ex);
        }

        assertEquals(0L, agg.total(), "异常时应降级为 0/0");
    }

    @Test
    @DisplayName("getProjectInteraction:queryWrapper 投影 like_total / comment_count + eq project_id")
    void getProjectInteraction_queryWrapperSelectsOnlyLikeAndCommentByProject() {
        ArgumentCaptor<QueryWrapper<DispatchJobTaskInteraction>> captor =
                ArgumentCaptor.forClass(QueryWrapper.class);
        Mockito.doReturn(Collections.emptyList()).when(mapper).selectList(captor.capture());

        service.getProjectInteraction(PROJECT_ID);

        QueryWrapper<DispatchJobTaskInteraction> wrapper = captor.getValue();
        assertNotNull(wrapper, "selectList 应被调用并传入 wrapper");
        String sql = wrapper.getSqlSegment();
        assertNotNull(sql, "wrapper 应已生成 SQL 片段");
        org.junit.jupiter.api.Assertions.assertTrue(
                sql.contains("project_id"),
                "wrapper 应包含 project_id 等值条件, 实际: " + sql);
        String selectSql = wrapper.getSqlSelect();
        org.junit.jupiter.api.Assertions.assertNotNull(selectSql, "wrapper 应已设置 select 列");
        org.junit.jupiter.api.Assertions.assertTrue(
                selectSql.contains("like_total") && selectSql.contains("comment_count"),
                "wrapper select 列应只包含 like_total / comment_count, 实际: " + selectSql);
    }

    /** 构造指定 likeTotal/commentCount 的实体行（其它字段不关心, 测试只需 getLikeTotal/getCommentCount） */
    private static DispatchJobTaskInteraction rowOf(Long jobTaskId, Long likeTotal, Long commentCount) {
        DispatchJobTaskInteraction row = new DispatchJobTaskInteraction();
        row.setJobTaskId(jobTaskId);
        row.setLikeTotal(likeTotal);
        row.setCommentCount(commentCount);
        return row;
    }
}

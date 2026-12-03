package cn.callfans.social.api.config.server.impl.dispatch.strategy;

import cn.callfans.social.api.config.api.utils.RedisKeyUtils;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * 直播间实时观看人数缓存读取工具。
 * <p>
 * Redis key：{@link RedisKeyUtils#LIVE_ROOM_VIEWER_COUNT} + projectId
 * <br>
 * Redis 类型：<strong>LIST</strong>（外部系统通过 {@code RPUSH} 每次上报一条）
 * <br>
 * 元素结构：{@code {"viewerCount": 1200, "timestamp": 1786007303574, "isOver": true}}
 * <br>
 * 注：{@code isOver} 为可选字段（旧上报方不会带），缺失时按 null 处理，调用方需自行判空。
 */
@Slf4j
public final class LiveRoomViewerCache {

    private LiveRoomViewerCache() {
    }

    /**
     * 读取缓存最新一条记录（按 timestamp 排序后的最后一条）。
     *
     * @return 最新一条 Cache；缓存为空或解析失败时返回 null
     */
    public static Cache readLatest(RedisTemplate<String, Object> redisTemplate,
                                   ObjectMapper objectMapper,
                                   Long projectId) {
        List<Cache> list = readList(redisTemplate, objectMapper, projectId);
        if (CollUtil.isEmpty(list)) {
            return null;
        }
        return list.get(list.size() - 1);
    }

    /**
     * 读取缓存全部记录，并按 timestamp 升序排序后返回（最新一条在末尾）。
     * <p>
     * 写入侧假设按时间顺序 RPUSH，本方法额外按 timestamp 排序以保证"最新一条"语义稳定。
     *
     * @return 全部 Cache 列表（按 timestamp 升序）；缓存为空或解析失败时返回空列表
     */
    public static List<Cache> readList(RedisTemplate<String, Object> redisTemplate,
                                       ObjectMapper objectMapper,
                                       Long projectId) {
        if (projectId == null) {
            return Collections.emptyList();
        }
        String key = RedisKeyUtils.LIVE_ROOM_VIEWER_COUNT + projectId;
        List<Object> rawList;
        try {
            // Redis LIST 类型：LRANGE key 0 -1
            rawList = redisTemplate.opsForList().range(key, 0, -1);
        } catch (Exception e) {
            log.warn("读取直播间人数缓存列表异常, projectId={}", projectId, e);
            return Collections.emptyList();
        }
        if (CollUtil.isEmpty(rawList)) {
            return Collections.emptyList();
        }
        List<Cache> result = new ArrayList<>(rawList.size());
        for (Object item : rawList) {
            if (item == null) {
                continue;
            }
            try {
                String json;
                if (item instanceof String) {
                    json = (String) item;
                } else if (objectMapper != null) {
                    // Redis 反序列化后类型可能是 Map/List，ObjectMapper 不能为空才能 JSON 化
                    json = objectMapper.writeValueAsString(item);
                } else {
                    // 调用方漏传 ObjectMapper 且缓存元素不是 String，无法解析 → 跳过该项
                    log.warn("直播间人数缓存项非 String 但 ObjectMapper 为空, 跳过, projectId={}, itemType={}",
                            projectId, item.getClass().getName());
                    continue;
                }
                if (StrUtil.isBlank(json)) {
                    continue;
                }
                if (objectMapper == null) {
                    // json 已有内容但缺反序列化 ObjectMapper，跳过
                    log.warn("直播间人数缓存项解析缺少 ObjectMapper, 跳过, projectId={}", projectId);
                    continue;
                }
                Cache c = objectMapper.readValue(json, Cache.class);
                if (c != null) {
                    result.add(c);
                }
            } catch (Exception e) {
                log.warn("解析直播间人数缓存项失败, projectId={}, item={}", projectId, item, e);
            }
        }
        // 显式按 timestamp 升序排序（保证最新一条在末尾；不依赖外部 RPUSH 顺序）
        result.sort(Comparator.comparingLong(c -> c.timestamp == null ? 0L : c.timestamp));
        return result;
    }

    /** 缓存元素结构：{@code {"viewerCount": 1200, "timestamp": 1786007303574, "isOver": true}} */
    public static class Cache {
        /** 当前直播间观看人数 */
        public Integer viewerCount;
        /** viewerCount 写入缓存的时间戳（毫秒） */
        public Long timestamp;
        /**
         * 直播间是否已结束。
         * <p>
         * 该字段为<b>可选</b>：旧上报方不会写这个字段，反序列化后为 null；
         * 调用方必须用 {@code Boolean.TRUE.equals(cache.isOver)} 判空后再判断 true。
         */
        public Boolean isOver;
    }
}
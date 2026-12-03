package cn.callfans.social.api.config.server.impl.dispatch.event;

import cn.callfans.social.api.config.api.utils.RedisKeyUtils;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 调度中心「事件撤销栈 / 项目最近活跃时间」的 Redis 访问收口。
 * <p>
 * 只搬运原先散落在 {@code DispatchCoreServiceImpl} 里的 Redis 读写，<b>key 字符串逐字不变</b>：
 * <ul>
 *     <li>撤销栈：{@code dispatch:event:undo:stack{projectId}}（List，leftPush / leftPop）</li>
 *     <li>重做栈：{@code dispatch:event:redo:stack{projectId}}（List，leftPush / leftPop；撤销时压入撤销前状态，新编辑清空）</li>
 *     <li>最近活跃：{@code dispatch:project:last:active:{projectId}}（Value，LocalDateTime 或 "yyyy-MM-dd HH:mm:ss" 字符串）</li>
 * </ul>
 */
@Component
public class DispatchCacheRepository {

    /** 撤销栈 key 前缀；完整 key = 前缀 + projectId（注意：无分隔符，历史如此，不可改） */
    public static final String EVENT_UNDO_KEY_PREFIX = "dispatch:event:undo:stack";

    /** 重做栈 key 前缀；完整 key = 前缀 + projectId（风格同撤销栈，无分隔符） */
    public static final String EVENT_REDO_KEY_PREFIX = "dispatch:event:redo:stack";

    @Resource
    private RedisTemplate<String, Object> redisTemplate;

    public static String undoKey(Object projectId) {
        return EVENT_UNDO_KEY_PREFIX + projectId;
    }

    public static String redoKey(Object projectId) {
        return EVENT_REDO_KEY_PREFIX + projectId;
    }

    public static String lastActiveKey(Object projectId) {
        return RedisKeyUtils.PROJECT_LAST_ACTIVE + projectId;
    }

    // ------------------------------------------------------------ 撤销栈

    /** 压入一条撤销快照（JSON 字符串）。 */
    public void pushUndo(Object projectId, String json) {
        redisTemplate.opsForList().leftPush(undoKey(projectId), json);
    }

    /** 弹出最近一条撤销快照；栈空返回 null。 */
    public String popUndo(Object projectId) {
        return (String) redisTemplate.opsForList().leftPop(undoKey(projectId));
    }

    public void clearUndo(Object projectId) {
        redisTemplate.delete(undoKey(projectId));
    }

    // ------------------------------------------------------------ 重做栈

    public void pushRedo(Object projectId, String json) {
        redisTemplate.opsForList().leftPush(redoKey(projectId), json);
    }

    public String popRedo(Object projectId) {
        return (String) redisTemplate.opsForList().leftPop(redoKey(projectId));
    }

    public void clearRedo(Object projectId) {
        redisTemplate.delete(redoKey(projectId));
    }

    // ------------------------------------------------------------ 项目最近活跃时间

    /** 读取项目最近活跃时间；缓存缺失 / 格式不识别返回 null。 */
    public LocalDateTime getLastActive(Object projectId) {
        Object cached = redisTemplate.opsForValue().get(lastActiveKey(projectId));
        if (cached instanceof LocalDateTime t) {
            return t;
        }
        if (cached instanceof String s && StrUtil.isNotBlank(s)) {
            return LocalDateTime.parse(s.replace(" ", "T"));
        }
        return null;
    }

    public void setLastActive(Object projectId, LocalDateTime time) {
        redisTemplate.opsForValue().set(lastActiveKey(projectId), time);
    }

    public void clearLastActive(Object projectId) {
        redisTemplate.delete(lastActiveKey(projectId));
    }
}

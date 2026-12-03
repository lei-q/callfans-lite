package cn.callfans.mobile.server.impl.notify;


import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;
import cn.callfans.mobile.api.service.notify.ISystemNotifyService;
import com.alibaba.fastjson.JSONObject;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import cn.callfans.mobile.api.entities.SystemNotify;
import cn.callfans.mobile.api.enums.MessageState;
import cn.callfans.mobile.server.impl.notify.mapper.SystemNotifyMapper;
import cn.callfans.mobile.api.service.notify.param.SelectUserMsgParam;
import cn.callfans.framework.cache.RedisUtil;
import jakarta.annotation.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * <p>
 * 云手机消息通知表 服务实现类
 * </p>
 *
 * @author zhuyakang
 * @since 2024-04-22
 */
@Service
@DS(DB.CS)
@Transactional(rollbackFor = Exception.class)
public class SystemNotifyServiceImpl extends ServiceImpl<SystemNotifyMapper, SystemNotify> implements ISystemNotifyService {

    private static final Logger logger = LoggerFactory.getLogger(SystemNotifyServiceImpl.class);

    @Resource
    private RedisUtil redisUtil;

    @Override
    public List<SystemNotify> selectNotifyMsgByUserId(SelectUserMsgParam userMsgParam) {

        logger.info("获取用户：[{}]下信息", userMsgParam.getOperatorUserId());
        Object objects = redisUtil.get(userMsgParam.getOperatorUserId());
        List<SystemNotify> systemNotifies = new ArrayList<>();
        if (Objects.nonNull(objects)) {
            if (!StringUtils.isEmpty(objects)) {
                logger.info("缓存中存在当前用户通知信息");
                systemNotifies.addAll(JSONObject.parseArray(objects.toString(), SystemNotify.class));
            }
        }
        switch (userMsgParam.getState()) {
            case "UNREAD":
                systemNotifies.addAll(this.list(new LambdaQueryWrapper<SystemNotify>().eq(SystemNotify::getMessageState, MessageState.UNREAD).eq(SystemNotify::getNotifyUser, userMsgParam.getOperatorUserId())));
                break;
            case "ALL":
                systemNotifies.addAll(this.list(new LambdaQueryWrapper<SystemNotify>().eq(SystemNotify::getNotifyUser, userMsgParam.getOperatorUserId())));
                break;
            default:
                break;
        }
        return systemNotifies;
    }

    // ==================== 实时消息推送改造（第一步新增方法实现）====================

    @Override
    public boolean acknowledge(String msgId) {
        if (!StringUtils.hasText(msgId)) return true; // 空 msgId 视为无害，抛 true 不打断流程
        try {
            Long id;
            try {
                id = Long.parseLong(msgId);
            } catch (NumberFormatException e) {
                // msg_id 不是纯数字（理论不可能，理论是 notify_id 字符串化），按字符串条件更新 msg_id
                return this.update(new LambdaUpdateWrapper<SystemNotify>()
                        .set(SystemNotify::getDelivered, 1)
                        .eq(SystemNotify::getMsgId, msgId));
            }
            return this.update(new LambdaUpdateWrapper<SystemNotify>()
                    .set(SystemNotify::getDelivered, 1)
                    .and(w -> w.eq(SystemNotify::getNotifyId, id).or().eq(SystemNotify::getMsgId, msgId)));
        } catch (Exception e) {
            logger.warn("ACK 落库失败, msgId={}", msgId, e);
            // 落库失败不影响在线体验：下次上线时 pullUndelivered 会再次拉到该条，但客户端幂等去重。
            return false;
        }
    }

    @Override
    public List<SystemNotify> pullUndelivered(String userId, int limit) {
        if (!StringUtils.hasText(userId) || limit <= 0) return java.util.Collections.emptyList();
        try {
            // 已读、未读全部拉取：前端每次连接/刷新都能拿到最近的完整消息列表。
            // 按 push_time DESC 取最近 N 条（最新的在前），推送方反转后按时间升序逐条推送；
            // 客户端靠 msgId 幂等去重，避免重复展示。
            List<SystemNotify> rows = this.list(new LambdaQueryWrapper<SystemNotify>()
                    .eq(SystemNotify::getNotifyUser, userId)
                    .orderByDesc(SystemNotify::getPushTime)
                    .last("LIMIT " + limit));
            logger.info("拉取最近消息（全量补偿推送）, userId={}, 期望={}, 实际={}", userId, limit, rows.size());
            return rows == null ? java.util.Collections.emptyList() : rows;
        } catch (Exception e) {
            logger.warn("pullUndelivered 查询异常, userId={}", userId, e);
            return java.util.Collections.emptyList();
        }
    }

    @Override
    public boolean markAsRead(String userId, String msgId) {
        if (!StringUtils.hasText(userId) || !StringUtils.hasText(msgId)) {
            logger.warn("markAsRead 参数非法, userId={}, msgId={}", userId, msgId);
            return false;
        }
        try {
            // msgId 可能是 notify_id（纯数字）或 msg_id 字段，两种都兼容
            boolean updated;
            try {
                Long id = Long.parseLong(msgId);
                updated = this.update(new LambdaUpdateWrapper<SystemNotify>()
                        .set(SystemNotify::getMessageState, MessageState.READ)
                        .eq(SystemNotify::getNotifyId, id)
                        .eq(SystemNotify::getNotifyUser, userId));
            } catch (NumberFormatException e) {
                updated = this.update(new LambdaUpdateWrapper<SystemNotify>()
                        .set(SystemNotify::getMessageState, MessageState.READ)
                        .eq(SystemNotify::getMsgId, msgId)
                        .eq(SystemNotify::getNotifyUser, userId));
            }
            if (updated) {
                logger.info("标记已读成功, userId={}, msgId={}", userId, msgId);
            } else {
                logger.debug("标记已读未命中（消息不存在或不属于该用户）, userId={}, msgId={}", userId, msgId);
            }
            return updated;
        } catch (Exception e) {
            logger.error("markAsRead 异常, userId={}, msgId={}", userId, msgId, e);
            return false;
        }
    }

    @Override
    public int markAllAsRead(String userId) {
        if (!StringUtils.hasText(userId)) {
            logger.warn("markAllAsRead userId 为空");
            return 0;
        }
        try {
            // 用 update 影响行数作为标记条数；先 count 再 update 也行，但一次 update 更高效
            int count = this.baseMapper.update(null, new LambdaUpdateWrapper<SystemNotify>()
                    .set(SystemNotify::getMessageState, MessageState.READ)
                    .eq(SystemNotify::getNotifyUser, userId)
                    .eq(SystemNotify::getMessageState, MessageState.UNREAD));
            logger.info("标记全部已读, userId={}, 条数={}", userId, count);
            return count;
        } catch (Exception e) {
            logger.error("markAllAsRead 异常, userId={}", userId, e);
            return 0;
        }
    }

    @Override
    public int clearAll(String userId) {
        if (!StringUtils.hasText(userId)) {
            logger.warn("clearAll userId 为空");
            return 0;
        }
        try {
            // 物理删除（自定义 DELETE SQL，绕过 @TableLogic 逻辑删除）
            int count = this.baseMapper.physicalDeleteByUser(userId);
            // 同步清理列表接口的 Redis 缓存（selectNotifyMsgByUserId 的缓存 key 就是 userId 字符串），
            // 否则已删消息还会从缓存里返回
            try {
                redisUtil.del(userId);
            } catch (Exception cacheEx) {
                logger.warn("clearAll 清理 Redis 缓存异常（不影响 DB 删除结果）, userId={}", userId, cacheEx);
            }
            logger.info("一键清除通知消息, userId={}, 删除条数={}", userId, count);
            return count;
        } catch (Exception e) {
            logger.error("clearAll 异常, userId={}", userId, e);
            return 0;
        }
    }

}

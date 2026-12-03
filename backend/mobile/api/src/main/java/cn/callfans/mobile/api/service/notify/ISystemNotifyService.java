package cn.callfans.mobile.api.service.notify;

import com.baomidou.mybatisplus.extension.service.IService;
import cn.callfans.mobile.api.entities.SystemNotify;
import cn.callfans.mobile.api.service.notify.param.SelectUserMsgParam;
import cn.callfans.commons.core.domain.AjaxResult;

import java.io.Serializable;
import java.util.List;

/**
 * <p>
 * 云手机消息通知表 服务类
 * </p>
 *
 * @author zhuyakang
 * @since 2024-04-22
 */
public interface ISystemNotifyService extends IService<SystemNotify> {


    List<SystemNotify> selectNotifyMsgByUserId(SelectUserMsgParam userMsgParam);

    // ==================== 实时消息推送改造（第一步新增方法）====================

    /**
     * 客户端 ACK 确认送达：把单条通知的 delivered 置 1。
     *
     * @param msgId 幂等 ID（对应 SystemNotify.msg_id / notify_id 字符串化）
     * @return true=落库成功（首次 ack / 已 ack 都返回 true，只有 DB 异常返回 false）
     */
    boolean acknowledge(String msgId);

    /**
     * 拉取某用户「最近 N 条」通知（上线/刷新页面全量推送补偿用，不区分已读/未读）。
     * 查询条件：notify_user = userId
     *          ORDER BY push_time DESC LIMIT limit
     * <p>
     * 设计说明：已读、未读全部拉取——前端每次连接/刷新都能拿到最近的完整消息列表；
     * 客户端靠 msgId 幂等去重避免重复展示。Service 按 DESC 取最近 N 条，
     * 推送方负责反转后按时间升序逐条推送。
     *
     * @param userId 被通知人（与 SystemNotify.notifyUser 对齐，字符串类型）
     * @param limit  单次最大拉取条数（建议 50~200，避免一次推送过多撑爆 WS 缓冲区）
     * @return 最近的通知列表，按推送时间倒序（最新的在前）
     */
    List<SystemNotify> pullUndelivered(String userId, int limit);

    /**
     * 标记单条消息为已读（WebSocket / REST 通用入口）。
     * <p>
     * 安全校验：只允许标记「自己的」消息为已读（notify_user = userId），
     * 防止越权修改他人消息状态。
     *
     * @param userId  操作人 userId（与 notify_user 比对）
     * @param msgId   消息幂等ID（msg_id 或 notify_id 字符串）
     * @return true=标记成功（含已是 READ 的幂等场景）；false=消息不存在或不属于该用户
     */
    boolean markAsRead(String userId, String msgId);

    /**
     * 标记某用户全部未读消息为已读。
     *
     * @param userId 操作人 userId
     * @return 标记成功的条数
     */
    int markAllAsRead(String userId);

    /**
     * 一键清除：物理删除某用户的全部通知消息（DELETE FROM，非逻辑删除）。
     * <p>
     * 同时清理通知列表用的 Redis 缓存。清除后刷新页面/重连不再推送历史消息。
     *
     * @param userId 操作人 userId
     * @return 实际删除条数；参数非法或异常返回 0
     */
    int clearAll(String userId);

}

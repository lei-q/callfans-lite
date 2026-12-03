package cn.callfans.mobile.server.impl.notify;

import cn.callfans.mobile.api.enums.NotifyScene;
import cn.callfans.mobile.api.service.notify.event.SystemNotifyBatchEvent;
import cn.callfans.mobile.api.service.notify.event.SystemNotifyEvent;
import jakarta.annotation.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 通知门面（业务侧唯一入口）。
 * <p>
 * 业务方调用 {@code notifyFacade.notify(scene, userId, title, desc, content, payload)}
 * 即可发出一条通知；调用 {@link #notifyBatch(NotifyScene, List, String, String, String, Map)}
 * 批量通知多用户。
 * <p>
 * 职责边界（单一职责原则）：
 * <ul>
 *   <li>本类只做事件发布，不做落库、不做广播；</li>
 *   <li>落库（saveBatch）和广播（broadcast）由 {@link SystemNotifyEventListener} 在
 *       {@code @TransactionalEventListener(AFTER_COMMIT)} 阶段统一处理。</li>
 * </ul>
 * <p>
 * 设计原则：
 * <ul>
 *   <li>OCP：新增场景只需 {@link NotifyScene} 加一行，本门面 0 修改；</li>
 *   <li>DIP：业务依赖本门面抽象，不直接依赖 NotifyPublisher / ISystemNotifyService；</li>
 *   <li>ISP：只暴露 notify / notifyBatch，不暴露 save / broadcast 内部实现。</li>
 * </ul>
 * <p>
 * 阿里巴巴规范：方法 ≤ 80 行；类名 UpperCamelCase + Facade 后缀；异常必须有日志。
 *
 * @author lay
 * @since 2026-08-23
 */
@Component
public class NotifyFacade {

    private static final Logger log = LoggerFactory.getLogger(NotifyFacade.class);

    @Resource
    private ApplicationEventPublisher applicationEventPublisher;

    // ==================== 单条通知 ====================

    /**
     * 单条通知：一次操作影响 1 个用户。
     *
     * @param scene     通知场景（不能为 null）
     * @param userId    被通知人 userId（不能为空）
     * @param title     消息标题
     * @param desc      消息简介
     * @param content   消息正文
     * @param payload   业务附带结构化数据，可为 null
     */
    public void notify(NotifyScene scene, String userId,
                      String title, String desc, String content,
                      Map<String, Object> payload) {
        if (scene == null || userId == null || userId.isEmpty()) {
            log.warn("notify 参数非法，跳过: scene={}, userId={}", scene, userId);
            return;
        }
        try {
            applicationEventPublisher.publishEvent(
                    new SystemNotifyEvent(this, scene, userId, title, desc, content, payload));
        } catch (Exception e) {
            // 发布事件本身几乎不会失败，但异常必须打日志，不向上抛
            log.error("notify 发布事件失败, scene={}, userId={}", scene, userId, e);
        }
    }

    /**
     * 单条通知（无 payload 简化重载）。
     */
    public void notify(NotifyScene scene, String userId, String title, String desc) {
        notify(scene, userId, title, desc, null, null);
    }

    // ==================== 批量通知 ====================

    /**
     * 批量通知：一次操作影响多用户（每人一条，便于 ACK 和已读管理）。
     *
     * @param scene     通知场景（不能为 null）
     * @param userIds   被通知人 userId 列表（空列表直接跳过）
     * @param title     消息标题
     * @param desc      消息简介
     * @param content   消息正文
     * @param payload   业务附带结构化数据，可为 null
     */
    public void notifyBatch(NotifyScene scene, List<String> userIds,
                            String title, String desc, String content,
                            Map<String, Object> payload) {
        if (scene == null || userIds == null || userIds.isEmpty()) {
            log.warn("notifyBatch 参数非法，跳过: scene={}, userIds.size={}",
                    scene, userIds == null ? 0 : userIds.size());
            return;
        }
        try {
            applicationEventPublisher.publishEvent(
                    new SystemNotifyBatchEvent(this, scene, userIds, title, desc, content, payload));
        } catch (Exception e) {
            log.error("notifyBatch 发布事件失败, scene={}, userCount={}", scene, userIds.size(), e);
        }
    }

    /**
     * 批量通知（无 payload 简化重载）。
     */
    public void notifyBatch(NotifyScene scene, List<String> userIds, String title, String desc) {
        notifyBatch(scene, userIds, title, desc, null, null);
    }
}

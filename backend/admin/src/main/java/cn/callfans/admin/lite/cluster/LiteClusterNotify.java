package cn.callfans.admin.lite.cluster;

import cn.callfans.mobile.api.enums.NotifyScene;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * 集群事件站内通知：复用统一通知中心（/ws/notify 推送 + 未读补偿）。
 * Lite 本机只有一个管理员用户（id=1），关键事件统一通知给它。
 */
@Service
public class LiteClusterNotify {
    private static final Logger log = LoggerFactory.getLogger(LiteClusterNotify.class);

    @Autowired(required = false)
    private cn.callfans.mobile.server.impl.notify.NotifyFacade notifyFacade;

    public void notify(NotifyScene scene, String title, String desc, Map<String, Object> payload) {
        if (notifyFacade == null || scene == null) return;
        try {
            notifyFacade.notify(scene, "1", title, desc, desc, payload);
        } catch (Exception e) {
            log.debug("集群通知发送失败：{}", e.toString());
        }
    }
}

package cn.callfans.social.api.config.server.comfyui.mq.product;

import cn.callfans.social.api.config.server.comfyui.mq.envet.ComfyuiStartEvent;
import cn.callfans.social.api.config.server.comfyui.mq.envet.ComfyuiSyncEvent;
import jakarta.annotation.Resource;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Component;

/**
 * @描述：Comfyui消息生产者
 * @創建人： Harman/Kardon
 * @創建時間：2025年05月14日 15:30
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Component
public class ComfyuiTaskProduct {

    @Resource
    private ApplicationContext applicationContext;

    public void sendComfyuiStartMessage(ComfyuiStartEvent event) {
        applicationContext.publishEvent(event);
    }

    public void sendComfyuiSyncMessage(ComfyuiSyncEvent event) {
        applicationContext.publishEvent(event);
    }
}

package cn.callfans.social.api.config.server.comfyui.mq.envet;

import cn.callfans.social.api.config.api.comfyui.dto.PromptBody;
import cn.callfans.social.api.config.server.comfyui.websocket.event.AbstractEvent;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2025年05月14日 15:33
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class ComfyuiStartEvent implements Serializable {

    private static final long serialVersionUID = 1L;

    private String clientId;

    private AbstractEvent event;

    private PromptBody promptBody;
}

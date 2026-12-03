package cn.callfans.social.api.config.server.comfyui.websocket.event.param;

import cn.callfans.social.api.config.api.enums.ComfyuiTask;
import lombok.Builder;
import lombok.Data;

/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2025年05月19日 13:46
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@Builder
public class EventParam {

    private ComfyuiTask comfyuiTask;

    private String topic;

    private String mainTextRef;

    private String titleRef;

    private String taskRef;

    private String textId;

    private String minIoAddress;

    private boolean keepRunning;
}

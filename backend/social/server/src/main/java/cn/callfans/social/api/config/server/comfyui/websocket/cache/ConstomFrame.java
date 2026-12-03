package cn.callfans.social.api.config.server.comfyui.websocket.cache;

import io.netty.handler.codec.http.websocketx.WebSocketFrame;
import lombok.Builder;
import lombok.Data;


@Data
@Builder
public class ConstomFrame {

    @Builder.Default
    private Boolean forEnd = Boolean.FALSE;
    private WebSocketFrame webSocketFrame;
}

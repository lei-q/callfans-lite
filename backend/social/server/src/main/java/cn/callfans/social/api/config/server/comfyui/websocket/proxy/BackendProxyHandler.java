package cn.callfans.social.api.config.server.comfyui.websocket.proxy;

import cn.callfans.social.api.config.server.comfyui.websocket.cache.WebSocketCache;
import cn.callfans.social.api.config.server.comfyui.websocket.event.AbstractEvent;
import cn.hutool.core.util.StrUtil;
import cn.hutool.extra.spring.SpringUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.github.benmanes.caffeine.cache.Cache;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufInputStream;
import io.netty.channel.*;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.websocketx.*;
import io.netty.util.CharsetUtil;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;

import javax.imageio.ImageIO;
import java.io.IOException;
import java.util.Objects;

/**
 * 后端代理处理类
 */
@Data
@Slf4j
public class BackendProxyHandler extends SimpleChannelInboundHandler<Object> {

    WebSocketClientHandshaker handshaker;
    ChannelPromise handshakeFuture;
    private String clientId;

    @Override
    public void handlerAdded(ChannelHandlerContext ctx) {
        this.handshakeFuture = ctx.newPromise();
        log.info("{} handler加入", ctx.channel().id().asShortText());
    }

    @Override
    public void channelActive(ChannelHandlerContext ctx) throws Exception {
        super.channelActive(ctx);
        log.info("{} handler激活", ctx.channel().id().asShortText());
    }

    @Override
    public void channelInactive(ChannelHandlerContext ctx) throws Exception {
        super.channelInactive(ctx);
        log.info("{} 连接comfyui的客户端通道失效了", ctx.channel().id().asShortText());
    }

    @Override
    public void handlerRemoved(ChannelHandlerContext ctx) throws Exception {
        super.handlerRemoved(ctx);
        log.info("{} 连接comfyui的客户端通道被移除了", ctx.channel().id().asShortText());
    }

    public ChannelFuture handshakeFuture() {
        return this.handshakeFuture;
    }

    protected void channelRead0(ChannelHandlerContext ctx, Object msg) throws IOException {
//        log.info("channelRead0  " + this.handshaker.isHandshakeComplete());
        Channel ch = ctx.channel();
        FullHttpResponse response;
        if (!this.handshaker.isHandshakeComplete()) {
            try {
                response = (FullHttpResponse) msg;
                //握手协议返回，设置结束握手
                this.handshaker.finishHandshake(ch, response);
                //设置成功
                this.handshakeFuture.setSuccess();
                System.out.println("WebSocket Client connected! response headers[sec-websocket-extensions]:{}" + response.headers());
            } catch (WebSocketHandshakeException var7) {
                FullHttpResponse res = (FullHttpResponse) msg;
                String errorMsg = String.format("WebSocket Client failed to connect,status:%s,reason:%s",
                        res.status(), res.content().toString(CharsetUtil.UTF_8));
                this.handshakeFuture.setFailure(new Exception(errorMsg));
            }
        } else if (msg instanceof FullHttpResponse) {
            response = (FullHttpResponse) msg;
            throw new IllegalStateException("Unexpected FullHttpResponse (getStatus=" +
                    response.status() + ", content=" + response.content().toString(CharsetUtil.UTF_8) + ')');
        } else {
            WebSocketFrame frame = (WebSocketFrame) msg;
            if (frame instanceof TextWebSocketFrame textFrame) {
                String text = textFrame.text();
                if (isEndNode(text)) {
                    log.info("结束节点");

                    JSONObject finished = JSONUtil.parseObj(text);
                    String promptId = finished.getByPath("data.prompt_id", String.class);
                    Cache<String, AbstractEvent> comfyEvent = SpringUtil.getBean("comfyEvent");
                    AbstractEvent event = comfyEvent.getIfPresent(promptId);
                    if (Objects.nonNull(event)) {
                        try {
                            finished = event.callback(finished);
                        } catch (Exception e) {
                            throw new RuntimeException(e);
                        }
                    }

                    Channel channel = WebSocketCache.channelMap.get(clientId);

                    channel.writeAndFlush(new TextWebSocketFrame(finished.toJSONString(0)));
                } else if (!text.contains("monitor")) {

                    log.info("收到comfyui消息并转发：{}", text);

                    Channel channel = WebSocketCache.channelMap.get(clientId);
                    channel.writeAndFlush(textFrame.retain());

                }

            } else if (frame instanceof BinaryWebSocketFrame) {
                BinaryWebSocketFrame binFrame = (BinaryWebSocketFrame) frame;
//
//                // 获取二进制数据
                ByteBuf content = binFrame.content();
//
                ImageIO.read(new ByteBufInputStream(content));

                Channel channel = WebSocketCache.channelMap.get(clientId);
                channel.writeAndFlush(frame.retain());


            } else if (frame instanceof PongWebSocketFrame) {
                log.info("WebSocket Client received pong");
            } else if (frame instanceof CloseWebSocketFrame) {
                log.info("receive close frame");
                ch.close();
            }
        }
    }

//    public static void main(String[] args) {
//        String json = "[{\"filename\":\"ComfyUI_temp_zagth_00007_.png\",\"subfolder\":\"\",\"type\":\"temp\"},{\"filename\":\"ComfyUI_temp_zagth_00008_.png\",\"subfolder\":\"\",\"type\":\"temp\"}]";
//        List<HashMap> images = JSONUtil.toList(json, HashMap.class);
//        if(CollUtil.isNotEmpty(images)){
//            List<String> links = images.stream().map(image -> {
//                Object fileName = image.get("filename");
//                Object type = image.get("type");
//                Object subfolder = image.get("subfolder");
//                return StrUtil.format("https://10.0.2.100:9090/comfyui/view?filename={}&type={}&subfolder={}",
//                        fileName, type, subfolder);
//            }).toList();
//            System.out.println("links = " + links);
//        }
//    }

    private boolean isEndNode(String text) {
        if (JSONUtil.isTypeJSON(text)) {
            JSONObject message = JSONUtil.parseObj(text);

            String type = message.getStr("type");
            String node = message.getByPath("data.node", String.class);
            if (StrUtil.equals(type, "executing") && StrUtil.isBlank(node)) {
                return true;
            }
        }

        return false;

    }
}

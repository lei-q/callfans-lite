package cn.callfans.social.api.config.server.comfyui.websocket.server;

import cn.callfans.social.api.config.server.comfyui.websocket.cache.WebSocketCache;
import cn.callfans.social.api.config.server.comfyui.websocket.cglib.EventInvoke;
import cn.callfans.social.api.config.server.comfyui.websocket.proxy.BackendWebsocketProxyServer;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.channel.group.ChannelGroup;
import io.netty.handler.codec.http.websocketx.TextWebSocketFrame;
import io.netty.handler.codec.http.websocketx.WebSocketServerProtocolHandler;
import io.netty.handler.timeout.IdleStateEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Configurable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;


/**
 * 绘画消息处理器
 */
@Slf4j
@ChannelHandler.Sharable
@Component
@Configurable
public class DrawWebSocketHandler extends SimpleChannelInboundHandler<TextWebSocketFrame> {


    @Value("${comfy.websocket}")
    private String wsUrl;

    private ChannelGroup channelGroup;

    public DrawWebSocketHandler() {
    }

    private ThreadPoolExecutor executor = new ThreadPoolExecutor(4, 10,
            0L, TimeUnit.MILLISECONDS,
            new LinkedBlockingQueue<Runnable>(1024));

    public DrawWebSocketHandler(ChannelGroup channelGroup) {
        this.channelGroup = channelGroup;
    }

    public void setChannelGroup(ChannelGroup channelGroup) {
        this.channelGroup = channelGroup;
    }

    /**
     * x
     * key 是用户ID，value 是对应的 channel
     * 通道 map，存储 channel，用于群发消息，统计客户端的在线数量，集群下使用 redis 的 hash 数据类型
     */
//    @Getter
//    private static Map<String, Channel> channelMap = new ConcurrentHashMap<>();
    @Override
    public void channelActive(ChannelHandlerContext ctx) throws Exception {
        super.channelActive(ctx);

        // 当绘画客户端通道激活时，开启后台的外部websocket 代理服务
        executor.execute(() -> {
            BackendWebsocketProxyServer backendWebsocketProxyServer = new BackendWebsocketProxyServer(wsUrl);
            try {
                backendWebsocketProxyServer.run(ctx.channel().id().asShortText());
            } catch (Exception e) {
                throw new RuntimeException(e);
            }

        });
    }


    /**
     * 客户端和服务器建立连接
     *
     * @param ctx
     * @throws Exception
     */
    @Override
    public void handlerAdded(ChannelHandlerContext ctx) throws Exception {

        String channelId = ctx.channel().id().asShortText();
        // 保存channel 和用户之间的关系
        log.info("绘画客户端上线：{}", channelId);
        ctx.channel().writeAndFlush(new TextWebSocketFrame("上线啦"));
        channelGroup.add(ctx.channel());
        WebSocketCache.channelMap.put(channelId, ctx.channel());
    }

    @Override
    public void channelInactive(ChannelHandlerContext ctx) throws Exception {
        super.channelInactive(ctx);

        // 并且在客户端通道失效时，优雅退出后台 websocket 代理服务事件组
        WebSocketCache.bossGroupMap.get(ctx.channel().id().asShortText()).shutdownGracefully().sync();
        WebSocketCache.bossGroupMap.remove(ctx.channel().id().asShortText());

    }

    @Override
    public void userEventTriggered(ChannelHandlerContext ctx, Object evt) throws Exception {
        // 检测事件，如果是握手成功事件，做点业务处理
        if (evt == WebSocketServerProtocolHandler.ServerHandshakeStateEvent.HANDSHAKE_COMPLETE) {
            log.info("绘画客户端握手成功: {}", ctx.channel().id().asShortText());
            // 根据 channel 获得对应的 token，拿到当前用户ID
            // 将新的 WebSocket Channel 添加到 ChannelGroup 中
            String channelId = ctx.channel().id().asShortText();

            super.userEventTriggered(ctx, evt);

        } else if (evt == IdleStateEvent.FIRST_READER_IDLE_STATE_EVENT || evt == IdleStateEvent.READER_IDLE_STATE_EVENT) {
            log.info("绘画客户端读机空闲状态事件: {}", ctx.channel().id().asShortText());
            super.userEventTriggered(ctx, evt);
        } else if (evt instanceof WebSocketServerProtocolHandler.HandshakeComplete) {
            log.info("绘画客户端握手成功事件: {}", ctx.channel().id().asShortText());
            super.userEventTriggered(ctx, evt);
        } else {
            super.userEventTriggered(ctx, evt);
        }
    }

    /**
     * 客户端向服务器发送消息
     *
     * @param ctx
     * @param msg
     */
    @Override
    protected void channelRead0(ChannelHandlerContext ctx, TextWebSocketFrame msg) {

        // 每个 channel 都有 id，asShortText 是全局 channel 唯一 id
        String key = ctx.channel().id().asShortText();

        // 接受客户端发送的消息
        String text = msg.text();

        log.info("接受客户端的消息......-参数: {}", StrUtil.subWithLength(text, 0, 1024));

        sendPropmt(ctx, text, key);

    }

    private void sendPropmt(ChannelHandlerContext ctx, String text, String key) {
        try {
            JSONObject json = JSONUtil.parseObj(text);
            executor.execute(() -> {
                try {
                    log.info("1 开始执行");
                    EventInvoke.invokeNow(
                            json, key,
                            (onSuccess) -> {
                                log.info("成功回调");

                            },
                            (onFailed) -> {
                                log.info("失败回调");
                                ctx.channel().writeAndFlush(new TextWebSocketFrame(JSONUtil.toJsonStr(onFailed)));
                            });
                } catch (ClassNotFoundException e) {
                    log.error("执行失败了", e);
                    throw new RuntimeException(e);
                } catch (NoSuchMethodException e) {
                    throw new RuntimeException(e);
                }
            });

        } catch (Exception e) {
            log.error("执行失败了", e);
            e.printStackTrace();
        }
    }


}
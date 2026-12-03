package cn.callfans.social.api.config.server.comfyui.websocket.proxy;

import cn.callfans.social.api.config.server.comfyui.websocket.cache.WebSocketCache;
import cn.hutool.core.util.StrUtil;
import io.netty.bootstrap.Bootstrap;
import io.netty.channel.*;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioSocketChannel;
import io.netty.handler.codec.http.DefaultHttpHeaders;
import io.netty.handler.codec.http.HttpClientCodec;
import io.netty.handler.codec.http.HttpObjectAggregator;
import io.netty.handler.codec.http.websocketx.WebSocketClientHandshaker;
import io.netty.handler.codec.http.websocketx.WebSocketClientHandshakerFactory;
import io.netty.handler.codec.http.websocketx.WebSocketVersion;
import io.netty.handler.logging.LogLevel;
import io.netty.handler.logging.LoggingHandler;
import io.netty.handler.ssl.SslHandler;
import lombok.extern.slf4j.Slf4j;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import java.net.URI;

/**
 * 后台 websocket 代理服务
 */
@Slf4j
public class BackendWebsocketProxyServer {

    private Channel serverChannel;

    private String wsUrl;

    public BackendWebsocketProxyServer(String wsUrl){
        this.wsUrl = wsUrl;
    }

    /**
     * 启动nettyWebsocket服务
     *
     * @throws Exception
     */
    public void run(String clientId) throws Exception {
        EventLoopGroup bossGroup = new NioEventLoopGroup();
        Bootstrap boot = new Bootstrap();
        WebSocketCache.bossGroupMap.put(clientId, bossGroup);

        boot.option(ChannelOption.SO_KEEPALIVE, true)
                .option(ChannelOption.TCP_NODELAY, true)
                .option(ChannelOption.SO_BACKLOG, 1024 * 1024 * 10)
                .group(bossGroup).handler(new LoggingHandler(LogLevel.INFO))
                .channel(NioSocketChannel.class)
                .handler(new ChannelInitializer<SocketChannel>() {
                    protected void initChannel(SocketChannel socketChannel) throws Exception {
                        ChannelPipeline p = socketChannel.pipeline();
                        if (wsUrl.startsWith("wss")) {
                            SSLEngine sslEngine = SSLContext.getDefault().createSSLEngine();
                            sslEngine.setUseClientMode(true);
                            p.addLast("ssl", new SslHandler(sslEngine));
                        }
                        p.addLast(new ChannelHandler[]{new HttpClientCodec(),
                                new HttpObjectAggregator(1024 * 1024 * 10)});
                        p.addLast("websocketHandler", new BackendProxyHandler());
                    }
                });
        try {
            wsUrl = StrUtil.format("{}?clientId={}", wsUrl, clientId);
            log.info("进行握手");
            log.info("握手地址：{}", wsUrl);
            URI websocketURI = new URI(wsUrl);
            WebSocketClientHandshaker handshaker = WebSocketClientHandshakerFactory.newHandshaker(
                    websocketURI, WebSocketVersion.V13, null, true, new DefaultHttpHeaders(), (65536 * 100));
            String scheme = websocketURI.getScheme(), host = websocketURI.getHost();
            int port = websocketURI.getPort();
            port = port != -1 ? port : scheme.startsWith("wss") ? 443 : 80;
            serverChannel = boot.connect(host, port).sync().channel();
            BackendProxyHandler handler = (BackendProxyHandler) serverChannel.pipeline().get("websocketHandler");
            handler.setHandshaker(handshaker);
            handler.setClientId(clientId);
            handshaker.handshake(serverChannel);
            handler.handshakeFuture().sync();
            serverChannel.closeFuture().sync();
        } finally {
            bossGroup.shutdownGracefully().sync();
        }

    }

    public static void main(String[] args) {
        BackendWebsocketProxyServer backendWebsocketProxyServer = new BackendWebsocketProxyServer("ws://10.0.2.100:8188/ws");
        try {
            backendWebsocketProxyServer.run("a449a58919b34cb2bec85d4d48e99a05");
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

}

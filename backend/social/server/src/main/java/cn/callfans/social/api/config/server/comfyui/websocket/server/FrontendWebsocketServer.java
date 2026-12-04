package cn.callfans.social.api.config.server.comfyui.websocket.server;

import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelOption;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.group.ChannelGroup;
import io.netty.channel.group.DefaultChannelGroup;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.handler.codec.http.HttpObjectAggregator;
import io.netty.handler.codec.http.HttpServerCodec;
import io.netty.handler.codec.http.websocketx.WebSocketServerProtocolHandler;
import io.netty.handler.logging.LogLevel;
import io.netty.handler.logging.LoggingHandler;
import io.netty.handler.ssl.SslContext;
import io.netty.handler.stream.ChunkedWriteHandler;
import io.netty.handler.timeout.IdleStateHandler;
import io.netty.util.concurrent.Future;
import io.netty.util.concurrent.ImmediateEventExecutor;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;

/**
 * 前台 websocket 服务
 */
@Configuration
@Slf4j
public class FrontendWebsocketServer {

    /** 端口可配置；Lite 桌面版里 8090/8091 可能被本机其它程序占用，绑定失败只告警，不能让整个后端起不来 */
    @Value("${callfans.ws.port:8090}")
    private int wsPort;
    @Value("${callfans.ws.wss-port:8091}")
    private int wssPort;

    @Resource
    private DrawWebSocketHandler drawWebSocketHandler;

    @Resource
    private SslContextFactory sslContextFactory;

    /**
     * 创建 DefaultChannelGroup，用来保存所有已经连接的 WebSocket Channel，群发和一对一功能可以用上
     */
    private final static ChannelGroup channelGroup =
            new DefaultChannelGroup(ImmediateEventExecutor.INSTANCE);


    //bossGroup 连接线程组，主要负责接受客户端连接
    EventLoopGroup bossGroup = new NioEventLoopGroup(1);
    //workerGroup 工作线程组，主要负责网络IO读写
    EventLoopGroup workerGroup = new NioEventLoopGroup(8);

    @PostConstruct
    public void start() throws InterruptedException {
        run();
    }

    /**
     * 销毁
     */
    @PreDestroy
    public void destroy() {
        Future<?> future = bossGroup.shutdownGracefully();
        Future<?> future1 = workerGroup.shutdownGracefully();
        future.syncUninterruptibly();
        future1.syncUninterruptibly();
        log.info("关闭 ws server 成功");
    }

    public void run() throws InterruptedException {
        // 服务器启动引导对象
        ServerBootstrap serverBootstrap = new ServerBootstrap();
        serverBootstrap.group(bossGroup, workerGroup)
                .channel(NioServerSocketChannel.class)
                .option(ChannelOption.SO_BACKLOG, 1024)
                .option(ChannelOption.SO_KEEPALIVE, true)
                // 为 bossGroup 添加 日志处理器
                .handler(new LoggingHandler(LogLevel.INFO))
                .childHandler(new ChannelInitializer<SocketChannel>() {
                    @Override
                    protected void initChannel(SocketChannel socketChannel) throws Exception {
                        ChannelPipeline pipeline = socketChannel.pipeline();

                        if (socketChannel.remoteAddress().getPort() == wssPort || socketChannel.localAddress().getPort() == wssPort) {
                            // 如果连接是通过 8091 端口进来的，认为是 wss 连接，如果是本地连接，不支持 wws
                            SslContext sslContext = sslContextFactory.createSslContext();
                            pipeline.addLast(sslContext.newHandler(socketChannel.alloc()));
                        }


                        // 因为使用http协议，所以需要使用http的编码器，解码器
                        pipeline.addLast(new HttpServerCodec());
                        // 30秒客户端没有向服务器发送心跳则关闭连接
                        pipeline.addLast(new IdleStateHandler(30, 0, 0));
                        // 以块方式写，添加 chunkedWriter 处理器
                        pipeline.addLast(new ChunkedWriteHandler());
                        /**
                         * 说明：
                         *  1. http数据在传输过程中是分段的，HttpObjectAggregator可以把多个段聚合起来；
                         *  2. 这就是为什么当浏览器发送大量数据时，就会发出多次 http请求的原因
                         */

                        pipeline.addLast(new HttpObjectAggregator(65536));

                        // 保存用户ip
//                        pipeline.addLast(new HttpHeadersHandler());

                        pipeline.addLast(new WebSocketServerProtocolHandler("/ws", null, false, 1554244));
                        // 自定义handler ，处理业务逻辑
                        drawWebSocketHandler.setChannelGroup(channelGroup);
                        pipeline.addLast(drawWebSocketHandler);
                    }
                });
        // 启动服务器，监听端口，阻塞直到启动成功
        bindQuietly(serverBootstrap, wsPort);
        // 启动 wss 服务
        bindQuietly(serverBootstrap, wssPort);

        // closeFuture.sync() 会阻塞服务
//        wsChannel.closeFuture().sync();
//        wssChannel.closeFuture().sync();
    }

    private void bindQuietly(ServerBootstrap b, int port) {
        try {
            b.bind("127.0.0.1", port).sync();
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            log.warn("ws 端口 {} 绑定失败（可能被其它程序占用），相关实时推送不可用：{}", port, e.toString());
        }
    }

}

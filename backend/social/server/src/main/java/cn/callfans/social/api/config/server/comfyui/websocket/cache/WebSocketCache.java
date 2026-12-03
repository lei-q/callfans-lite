package cn.callfans.social.api.config.server.comfyui.websocket.cache;

import io.netty.channel.Channel;
import io.netty.channel.EventLoopGroup;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

public class WebSocketCache {
    public static Map<String, Channel> channelMap = new ConcurrentHashMap<>();
    public static ConcurrentHashMap<String, EventLoopGroup> bossGroupMap = new ConcurrentHashMap<>(8);
    public static ConcurrentHashMap<String, Consumer<ConstomFrame>> singularityMap = new ConcurrentHashMap<>(8);
}

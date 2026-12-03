package cn.callfans.admin.websocket;

import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.social.api.config.api.dto.workstation.ProxySpeedMessageVO;
import cn.callfans.social.api.config.api.entities.MobileNetwork;
import cn.callfans.social.api.config.api.entities.MobileNetworkAssociation;
import cn.callfans.social.api.config.api.repository.MobileNetworkAssRepository;
import cn.callfans.social.api.config.api.repository.MobileNetworkRepository;
import cn.callfans.social.api.config.server.service.network.ProxySpeedBroadcaster;
import cn.callfans.social.api.config.server.service.network.ProxySpeedMeasuredEvent;
import cn.callfans.social.api.config.server.service.network.ProxySpeedService;
import cn.hutool.core.collection.CollUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

/**
 * 代理速率 WebSocket 推送处理器(矩阵总览设备卡 · 网络速率实时刷新)。
 * <p>端点 {@code /ws/workstation/proxy-speed},注册见 {@link WebSocketConfig#registerWebSocketHandlers}。
 * <p>客户端连上后:
 * <ol>
 *   <li>handler 主动查全库所有 enabled 代理 + 绑定设备;</li>
 *   <li>逐个调 {@link ProxySpeedService#measureAndPublish} 同步测速(无缓存,每次都真实测);</li>
 *   <li>测完 publish {@link ProxySpeedMeasuredEvent},本类 {@link #onProxySpeedMeasured} 收到后
 *       {@link #broadcast(ProxySpeedMessageVO)} 推 JSON 给所有 session。</li>
 * </ol>
 * <p>哪台设备测完就推哪条 —— 不是全量等齐。前端按 deviceId 匹配卡片就地刷新。
 *
 * @author lja
 * @since 2026-09-07
 */
@Slf4j
@Component
public class ProxySpeedWebSocketHandler extends TextWebSocketHandler implements ProxySpeedBroadcaster {

    @Resource
    private ObjectMapper objectMapper;

    @Resource
    private MobileNetworkRepository mobileNetworkRepository;

    @Resource
    private MobileNetworkAssRepository mobileNetworkAssRepository;

    @Resource
    private IMobileDeviceService mobileDeviceService;

    @Resource
    private ProxySpeedService proxySpeedService;

    private final List<WebSocketSession> sessions = new CopyOnWriteArrayList<>();

    @PostConstruct
    public void init() {
        log.info("ProxySpeedWebSocketHandler initialized, 端点 /ws/workstation/proxy-speed");
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        sessions.add(session);
        log.info("代理速率 WS 建立, sessionId={}, 立即触发全量主动测速", session.getId());
        // 异步触发,不阻塞握手
        new Thread(this::measureAllAndPublish, "proxy-speed-initial-trigger").start();
    }

/**
     * 主动查所有已绑定代理的设备 + 对应网络,逐个同步测速并发事件。
     * <p>与 {@code /matrix/page} 1Hz 轮询用的 60s 缓存路径独立,每次都真实测一次。
     */
    private void measureAllAndPublish() {
        try {
            // 1) 查所有 enabled 代理(social_mobile_network.operation_status = 'true',deleted=0)
            List<MobileNetwork> networks = mobileNetworkRepository.list(
                    new LambdaQueryWrapper<MobileNetwork>()
                            .eq(MobileNetwork::getDeleted, 0)
                            .eq(MobileNetwork::getOperationStatus, "true")
            );
            log.info("主动测速 step1 查 enabled 代理, count={}", networks == null ? 0 : networks.size());
            if (CollUtil.isEmpty(networks)) {
                log.info("没有 enabled 代理,跳过主动测速");
                return;
            }
            // 2) 查所有 network 的 association
            List<Long> networkIds = networks.stream()
                    .map(MobileNetwork::getId).filter(java.util.Objects::nonNull).toList();
            List<MobileNetworkAssociation> allAss = mobileNetworkAssRepository.list(
                    new LambdaQueryWrapper<MobileNetworkAssociation>()
                            .in(MobileNetworkAssociation::getNetworkId, networkIds)
            );
            log.info("主动测速 step2 查 association, count={}", allAss == null ? 0 : allAss.size());
            if (CollUtil.isEmpty(allAss)) {
                log.info("enabled 代理没有关联设备,跳过");
                return;
            }
            // 3) 过滤存在且未删除的设备(deleted=0)
            List<String> phoneIdStrs = allAss.stream()
                    .map(MobileNetworkAssociation::getPhoneId)
                    .filter(java.util.Objects::nonNull)
                    .distinct()
                    .toList();
            List<Long> phoneIds = phoneIdStrs.stream()
                    .map(s -> {
                        try { return Long.parseLong(s); } catch (NumberFormatException e) { return null; }
                    })
                    .filter(java.util.Objects::nonNull)
                    .toList();
            if (phoneIds.isEmpty()) return;
            List<MobileDevice> validDevices = mobileDeviceService.listByIds(phoneIds);
            log.info("主动测速 step3 查设备, phoneIds={} validDevices={}",
                    phoneIds.size(), validDevices == null ? 0 : validDevices.size());
            if (validDevices != null && !validDevices.isEmpty()) {
                log.info("device ids in validDevices: {}", validDevices.stream().map(MobileDevice::getId).toList());
            }
            log.info("phoneIdStrs(first 10): {}", phoneIdStrs.size() > 10 ? phoneIdStrs.subList(0, 10) : phoneIdStrs);
            // 字符串 key 用于在 for 循环里用 association.phone_id(String)做匹配
            Map<String, MobileDevice> devByIdStr = validDevices.stream()
                    .filter(d -> d != null && d.getId() != null)
                    .collect(Collectors.toMap(d -> String.valueOf(d.getId()), d -> d, (a, b) -> a));
            // 4) networkId → MobileNetwork
            Map<Long, MobileNetwork> netById = networks.stream()
                    .filter(n -> n.getId() != null)
                    .collect(Collectors.toMap(MobileNetwork::getId, n -> n, (a, b) -> a));
            // 5) 逐 association 测速
            int pushed = 0;
            int skippedNoLinkIp = 0, skippedNoPort = 0, skippedNoDevice = 0, skippedNoNet = 0;
            for (MobileNetworkAssociation ass : allAss) {
                if (ass == null || ass.getNetworkId() == null || ass.getPhoneId() == null) continue;
                // 用字符串 key 匹配(association.phone_id 是 String,mobile_device.id 序列化成 String)
                MobileDevice dev = devByIdStr.get(ass.getPhoneId());
                if (dev == null) { skippedNoDevice++; continue; }
                MobileNetwork n = netById.get(ass.getNetworkId());
                if (n == null) { skippedNoNet++; continue; }
                String proxyIp = n.getProxyLinkIp();
                String portStr = n.getProxyLinkPort();
                if (proxyIp == null || proxyIp.isBlank()) { skippedNoLinkIp++; continue; }
                if (portStr == null || portStr.isBlank()) { skippedNoPort++; continue; }
                int port;
                try { port = Integer.parseInt(portStr.trim()); } catch (NumberFormatException e) { continue; }
                String speed = proxySpeedService.measureAndPublish(
                        ass.getPhoneId(), proxyIp, port, n.getUsername(), n.getPassword(), n.getArea());
                if (speed != null) pushed++;
            }
            log.info("主动测速完成, pushed={}, skippedNoLinkIp={}, skippedNoPort={}, skippedNoDevice={}, skippedNoNet={}",
                    pushed, skippedNoLinkIp, skippedNoPort, skippedNoDevice, skippedNoNet);
        } catch (Exception e) {
            log.error("主动测速失败: {}", e.toString(), e);
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        sessions.remove(session);
        log.info("代理速率 WS 断开, sessionId={}, status={}", session.getId(), status);
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        sessions.remove(session);
        log.error("代理速率 WS 异常, sessionId={}", session.getId(), exception);
    }

    /**
     * 接收测速完成事件:拆分 proxyKey 拿 ip/port,组装消息广播给所有 session。
     */
    @EventListener
    public void onProxySpeedMeasured(ProxySpeedMeasuredEvent event) {
        String deviceId = event.getDeviceId();
        String proxyKey = event.getProxyKey();
        String speed = event.getSpeed();
        String region = event.getRegion();
        if (proxyKey == null || speed == null) return;
        int colonIdx = proxyKey.lastIndexOf(':');
        if (colonIdx <= 0 || colonIdx >= proxyKey.length() - 1) return;
        String proxyIp = proxyKey.substring(0, colonIdx);
        int proxyPort;
        try {
            proxyPort = Integer.parseInt(proxyKey.substring(colonIdx + 1));
        } catch (NumberFormatException e) {
            return;
        }
        broadcast(new ProxySpeedMessageVO(deviceId, proxyIp, proxyPort, speed, region));
    }

    /**
     * 广播一条代理速率消息给所有订阅者。
     */
    public void broadcast(ProxySpeedMessageVO msg) {
        if (msg == null) return;
        String json;
        try {
            json = objectMapper.writeValueAsString(msg);
        } catch (Exception e) {
            log.error("序列化 ProxySpeedMessageVO 失败: {}", e.toString());
            return;
        }
        TextMessage textMessage = new TextMessage(json);
        for (WebSocketSession session : sessions) {
            if (!session.isOpen()) {
                sessions.remove(session);
                continue;
            }
            try {
                synchronized (session) {
                    session.sendMessage(textMessage);
                }
            } catch (Exception e) {
                log.error("代理速率 WS 发送失败, sessionId={}, err={}", session.getId(), e.toString());
                sessions.remove(session);
            }
        }
    }
}
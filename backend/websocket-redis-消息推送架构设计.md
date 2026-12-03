# 实时消息推送系统架构设计

> **技术栈**：Spring Boot + Redis（单机） + WebSocket
> **核心需求**：前端 WebSocket 监听、携带 userId，服务端按 userId 定向推送，消息不能丢，需鉴权
> **文档定位**：架构设计 + 可落地实现

---

## 目录

- [一、需求与选型](#一需求与选型)
- [二、整体架构](#二整体架构)
- [三、鉴权设计](#三鉴权设计)
- [四、核心实现（完整代码）](#四核心实现完整代码)
- [五、可靠性兜底（不丢消息）](#五可靠性兜底不丢消息)
- [六、部署与监控](#六部署与监控)
- [七、单机到多实例的演进](#七单机到多实例的演进)
- [八、总结](#八总结)

---

## 一、需求与选型

### 1.1 需求概述

| 维度 | 要求 |
|---|---|
| 场景 | 实时通知 / 推送 |
| 可靠性 | 不能丢消息，需可靠投递 |
| 交互方式 | 前端 WebSocket 长连接，携带 userId |
| 部署 | Spring Boot + Redis 单机 |

### 1.2 为什么不能用 Redis Pub/Sub

需求要求「不能丢消息」，而 Pub/Sub 是**即发即弃（fire-and-forget）**模型：

| 可靠性要求 | Pub/Sub | Redis Streams |
|---|---|---|
| 消息持久化（Redis 重启不丢） | ❌ | ✅（配合 AOF） |
| 消费确认 ACK | ❌ | ✅ `XACK` |
| 消费失败重试 | ❌ | ✅ `XPENDING` + `XCLAIM` |
| 离线消息补偿（订阅者宕机不丢） | ❌ | ✅ 消费组 + `lastConsumed` |
| 消息回溯 | ❌ | ✅ 从任意 offset 读 |

### 1.3 选型结论

> **采用 Redis Streams（Redis 5.0+ 内置消息队列），不用 Pub/Sub。** 单机即可用，是「单机 + 可靠投递 + 实时推送」组合下成本最低、最匹配的方案，无需引入 Kafka/RocketMQ。

同时，先澄清两个关键认知：

> **认知 1**：前端**不能直接读 Redis**。Redis 在服务端，前端只能通过 WebSocket 这条长连接管道，接收服务端主动 push 的数据。所谓「向 userId 对应的 Redis 推送」，本质是：业务侧把消息写入 Redis → 服务端把消息路由到该 userId 的 WebSocket 连接 → 推给前端。

> **认知 2**：userId 的在线路由（哪个连接属于谁）存在**服务端内存**里，不是 Redis 里。Redis 扮演「消息总线 + 离线暂存 + 鉴权黑名单」，真正的 `userId → 连接` 映射是一个本地 `Map`。

---

## 二、整体架构

### 2.1 架构图

```mermaid
flowchart LR
    subgraph Client["前端（多端）"]
        FE1[网页]
        FE2[App]
    end

    subgraph Server["Spring Boot 服务"]
        PUSH[业务推送入口<br/>NotificationPublisher]
        AUTH[鉴权<br/>TokenService]
        WS[WebSocket 处理器<br/>NotificationWebSocketHandler]
        SM[会话管理<br/>SessionManager]
        CONSUME[消息消费<br/>NotificationConsumer]
        OFFLINE[离线补偿<br/>OfflineMessageStore]
    end

    subgraph Redis["Redis（单机）"]
        STREAM[(Stream<br/>stream:ws)]
        LIST[(离线队列<br/>offline:msg:userId)]
        BL[(黑名单<br/>blacklist:token:jti)]
    end

    FE1 <-->|"WebSocket 连接"| WS
    FE2 <-->|"WebSocket 连接"| WS

    PUSH -->|"XADD"| STREAM
    CONSUME -->|"XREADGROUP"| STREAM
    CONSUME --> SM
    SM --> WS
    CONSUME -->|"离线写入"| LIST
    OFFLINE -->|"上线拉取"| LIST
    WS --> AUTH
    AUTH --> BL
    WS --> OFFLINE
```

### 2.2 核心组件职责

| 组件 | 职责 |
|---|---|
| `NotificationPublisher` | 业务侧推送入口，统一 `XADD` 到 Stream |
| `NotificationConsumer` | 消费 Stream，按 userId 路由：在线推 / 离线转存 |
| `SessionManager` | 维护 `userId → Set<WebSocketSession>` 在线映射 |
| `NotificationWebSocketHandler` | 连接建立 / 鉴权 / 心跳 / ACK / 断开清理 |
| `OfflineMessageStore` | 离线消息的 Redis List 读写 |
| `TokenService` | JWT 签发、校验、登出撤销（黑名单） |

### 2.3 完整链路时序

```mermaid
sequenceDiagram
    participant FE as 前端
    participant WS as WebSocket服务
    participant R as Redis
    participant BIZ as 业务侧

    FE->>WS: ① 建立连接 ws://host/ws
    FE->>WS: ② 首条消息 {type:auth, token}
    WS->>R: ③ 校验 JWT + 查黑名单
    WS-->>FE: ④ auth_ok（鉴权通过）
    WS->>R: ⑤ 拉取离线消息 offline:msg:userId
    WS-->>FE: ⑥ 推送离线消息

    BIZ->>R: ⑦ XADD stream:ws {userId, msgId, payload}
    WS->>R: ⑧ XREADGROUP 消费
    alt 用户在线
        WS-->>FE: ⑨ 定向推送
    else 用户离线
        WS->>R: ⑨ 转存 offline:msg:userId
    end
```

---

## 三、鉴权设计

### 3.1 难点

原生 WebSocket 握手时**不能自定义 Header**（`new WebSocket(url)` 无法加 `Authorization` 头），token 塞 URL 会泄露到访问日志、浏览器历史、代理日志里。

### 3.2 四种方式对比

| 方式 | 做法 | 安全性 | 结论 |
|---|---|---|---|
| query 参数带 token | `ws://host/ws?token=xxx` | ❌ token 进 URL | 不推荐 |
| Cookie | 握手自动带 Cookie | ⚠️ 跨域坑多 | 同域可用 |
| **首条消息鉴权** | 连接后先发 `{type:"auth", token}` | ✅ token 不进 URL | **推荐** |
| 一次性 ticket | HTTP 先换短时效 ticket 再连接 | ✅✅ 隔离真实凭证 | 高安全场景 |

### 3.3 推荐方案：JWT + 首条消息鉴权

```
① 前端正常登录（HTTP）→ 拿到 JWT token
② 建立 WebSocket（URL 不带敏感信息）
③ 连接建立后，前端立即发首条鉴权消息 {type:"auth", token}
④ 服务端校验：JWT 签名合法 && 未过期 && 不在黑名单
   ├─ 失败 → 断开连接（POLICY_VIOLATION）
   ├─ 超时未鉴权（10 秒）→ 断开（防未认证连接占资源）
   └─ 成功 → 绑定 userId + 拉离线消息 + 回 auth_ok
```

> **重要原则**：身份以 token 解析出的 userId 为准，**不信任前端 URL 里传的 userId**。

---

## 四、核心实现（完整代码）

### 4.1 依赖与配置

**pom.xml**

```xml
<parent>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-parent</artifactId>
    <version>3.2.0</version>
</parent>

<dependencies>
    <dependency>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-web</artifactId>
    </dependency>
    <dependency>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-websocket</artifactId>
    </dependency>
    <dependency>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-data-redis</artifactId>
    </dependency>
    <dependency>
        <groupId>io.jsonwebtoken</groupId>
        <artifactId>jjwt</artifactId>
        <version>0.9.1</version>
    </dependency>
</dependencies>
```

**application.yml**

```yaml
spring:
  data:
    redis:
      host: localhost
      port: 6379
```

**redis.conf（可靠性的根本保障）**

```conf
appendonly yes
appendfsync everysec   # 每秒落盘，性能与可靠性的平衡点
```

### 4.2 消息实体

```java
public class NotificationMessage {
    private String msgId;      // 全局唯一 ID，幂等/对账/ACK 的锚点
    private String eventType;  // 事件类型
    private String payload;    // 业务数据 JSON
    private long timestamp;    // 时间戳

    // 构造器、getter/setter 省略
}
```

### 4.3 鉴权：TokenService

```java
@Service
public class TokenService {

    private static final String SECRET = "your-secret-key";  // 生产放配置中心/密钥管理
    private static final long EXPIRE_MS = 7 * 24 * 3600_000L;  // 7 天

    private final StringRedisTemplate redisTemplate;

    /** 登录时签发 token，subject 存 userId，jti 用于撤销 */
    public String issue(String userId) {
        return Jwts.builder()
                .setSubject(userId)
                .setId(UUID.randomUUID().toString())   // jti
                .setIssuedAt(new Date())
                .setExpiration(new Date(System.currentTimeMillis() + EXPIRE_MS))
                .signWith(SignatureAlgorithm.HS256, SECRET)
                .compact();
    }

    /** 校验 token，合法返回 userId，否则返回 null */
    public String verify(String token) {
        try {
            Claims claims = Jwts.parser()
                    .setSigningKey(SECRET)
                    .parseClaimsJws(token)
                    .getBody();
            // 校验黑名单（登出撤销）
            if (isBlacklisted(claims.getId())) {
                return null;
            }
            return claims.getSubject();
        } catch (Exception e) {
            return null;  // 签名错误 / 过期 / 格式错误
        }
    }

    /** 登出：把 jti 加入黑名单，有效期 = token 剩余寿命 */
    public void revoke(String token) {
        try {
            Claims claims = Jwts.parser().setSigningKey(SECRET).parseClaimsJws(token).getBody();
            long remainMs = claims.getExpiration().getTime() - System.currentTimeMillis();
            redisTemplate.opsForValue().set(
                    "blacklist:token:" + claims.getId(), "1",
                    Duration.ofMillis(Math.max(remainMs, 0)));
        } catch (Exception ignored) { }
    }

    private boolean isBlacklisted(String jti) {
        return Boolean.TRUE.equals(redisTemplate.hasKey("blacklist:token:" + jti));
    }
}
```

### 4.4 会话管理：SessionManager

```java
@Component
public class SessionManager {

    // userId -> 该用户所有在线连接（支持多端登录）
    private final ConcurrentHashMap<String, Set<WebSocketSession>> onlineSessions
            = new ConcurrentHashMap<>();

    public void add(String userId, WebSocketSession session) {
        onlineSessions.computeIfAbsent(userId, k -> ConcurrentHashMap.newKeySet())
                      .add(session);
    }

    public void remove(String userId, WebSocketSession session) {
        Set<WebSocketSession> sessions = onlineSessions.get(userId);
        if (sessions != null) {
            sessions.remove(session);
            if (sessions.isEmpty()) {
                onlineSessions.remove(userId);
            }
        }
    }

    public Set<WebSocketSession> get(String userId) {
        return onlineSessions.getOrDefault(userId, Collections.emptySet());
    }

    public boolean isOnline(String userId) {
        return onlineSessions.containsKey(userId);
    }
}
```

### 4.5 发布端：NotificationPublisher

```java
@Service
public class NotificationPublisher {

    private static final String STREAM = "stream:ws";

    private final StringRedisTemplate redisTemplate;

    /** 向某个用户推送消息，统一写入 Stream */
    public String push(String userId, NotificationMessage msg) {
        Map<String, String> fields = new HashMap<>();
        fields.put("userId", userId);
        fields.put("msgId", msg.getMsgId());
        fields.put("eventType", msg.getEventType());
        fields.put("payload", msg.getPayload());
        fields.put("timestamp", String.valueOf(System.currentTimeMillis()));

        // XADD stream:ws * userId ... msgId ... payload ...
        RecordId id = redisTemplate.opsForStream().add(
                StreamRecords.newRecord()
                        .ofMap(fields)
                        .withStreamKey(STREAM));
        return id.getValue();
    }
}
```

### 4.6 消费端：NotificationConsumer

```java
@Component
public class NotificationConsumer {

    private static final String STREAM = "stream:ws";
    private static final String GROUP = "group-ws";
    private static final String CONSUMER = "consumer-1";

    private final StringRedisTemplate redisTemplate;
    private final SessionManager sessionManager;
    private final OfflineMessageStore offlineStore;

    @PostConstruct
    public void initGroup() {
        try {
            redisTemplate.opsForStream().createGroup(STREAM, GROUP);
        } catch (RedisSystemException e) {
            // BUSYGROUP：消费组已存在，忽略
        }
    }

    /** 主消费循环：读新消息，按 userId 路由 */
    @Scheduled(fixedDelay = 200)
    public void consume() {
        List<MapRecord<String, String, String>> records = redisTemplate.opsForStream().read(
                Consumer.from(GROUP, CONSUMER),
                StreamReadOptions.empty().count(20).block(Duration.ofSeconds(1)),
                StreamOffset.create(STREAM, ReadOffset.lastConsumed()));

        for (MapRecord<String, String, String> record : records) {
            String userId = record.getValue().get("userId");
            String payload = record.getValue().get("payload");
            String msgId = record.getValue().get("msgId");

            Set<WebSocketSession> sessions = sessionManager.get(userId);
            if (!sessions.isEmpty()) {
                // 在线：定向推送
                for (WebSocketSession session : sessions) {
                    send(session, payload);
                }
            } else {
                // 离线：转存离线队列，等上线补偿
                offlineStore.save(userId, payload);
            }
            // 已分发（在线已推 / 离线已入库），ACK Stream
            redisTemplate.opsForStream().acknowledge(STREAM, GROUP, record.getId());
        }
    }

    private void send(WebSocketSession session, String payload) {
        try {
            if (session.isOpen()) {
                session.sendMessage(new TextMessage(payload));
            }
        } catch (Exception e) {
            log.error("推送失败 userId={}", session.getAttributes().get("userId"), e);
        }
    }
}
```

### 4.7 离线补偿：OfflineMessageStore

```java
@Component
public class OfflineMessageStore {

    private static final String OFFLINE_KEY_PREFIX = "offline:msg:";

    private final StringRedisTemplate redisTemplate;

    /** 离线时保存 */
    public void save(String userId, String payload) {
        redisTemplate.opsForList().rightPush(OFFLINE_KEY_PREFIX + userId, payload);
    }

    /** 用户上线时调用：拉取全部离线消息并推送，然后清空 */
    public void pullAndPush(String userId, WebSocketSession session) {
        String key = OFFLINE_KEY_PREFIX + userId;
        List<String> offlineMsgs = redisTemplate.opsForList().range(key, 0, -1);

        if (offlineMsgs != null && !offlineMsgs.isEmpty()) {
            for (String msg : offlineMsgs) {
                try {
                    session.sendMessage(new TextMessage(msg));
                } catch (Exception e) {
                    log.error("离线消息推送失败 userId={}", userId, e);
                }
            }
            redisTemplate.delete(key);  // 推送完清空
        }
    }
}
```

### 4.8 WebSocket 处理器（鉴权状态机）

```java
@Component
public class NotificationWebSocketHandler extends TextWebSocketHandler {

    private static final long AUTH_TIMEOUT_MS = 10_000;  // 10 秒内必须完成鉴权

    private final TokenService tokenService;
    private final SessionManager sessionManager;
    private final OfflineMessageStore offlineStore;
    private final ObjectMapper objectMapper;

    private static class AuthState {
        volatile boolean authenticated = false;
        String userId;
    }

    private final Map<WebSocketSession, AuthState> authStates = new ConcurrentHashMap<>();
    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(1);

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        AuthState state = new AuthState();
        authStates.put(session, state);

        // 鉴权超时保护：10 秒内未完成鉴权则强制断开
        scheduler.schedule(() -> {
            AuthState s = authStates.get(session);
            if (s != null && !s.authenticated) {
                try {
                    session.close(CloseStatus.POLICY_VIOLATION.withReason("auth timeout"));
                } catch (Exception ignored) { }
                authStates.remove(session);
            }
        }, AUTH_TIMEOUT_MS, TimeUnit.MILLISECONDS);
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        AuthState state = authStates.get(session);

        // 已认证：处理业务消息（心跳 / ACK）
        if (state != null && state.authenticated) {
            handleBusinessMessage(session, message);
            return;
        }

        // 未认证：只允许鉴权消息
        JsonNode node = objectMapper.readTree(message.getPayload());
        if (!"auth".equals(node.path("type").asText())) {
            session.close(CloseStatus.POLICY_VIOLATION.withReason("auth required"));
            return;
        }

        String token = node.path("token").asText();
        String userId = tokenService.verify(token);

        if (userId == null) {
            session.sendMessage(new TextMessage("{\"type\":\"auth_fail\",\"reason\":\"invalid token\"}"));
            session.close(CloseStatus.POLICY_VIOLATION.withReason("invalid token"));
            authStates.remove(session);
            return;
        }

        // 鉴权成功：绑定会话 + 上线补偿
        state.authenticated = true;
        state.userId = userId;
        session.getAttributes().put("userId", userId);

        sessionManager.add(userId, session);
        offlineStore.pullAndPush(userId, session);  // 拉离线消息

        session.sendMessage(new TextMessage("{\"type\":\"auth_ok\"}"));
    }

    private void handleBusinessMessage(WebSocketSession session, TextMessage message) throws Exception {
        JsonNode node = objectMapper.readTree(message.getPayload());
        String type = node.path("type").asText();
        if ("ping".equals(type)) {
            session.sendMessage(new TextMessage("{\"type\":\"pong\"}"));
        }
        // "ack" 消息见「五、可靠性兜底」
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        AuthState state = authStates.remove(session);
        if (state != null && state.authenticated) {
            sessionManager.remove(state.userId, session);
        }
    }
}
```

### 4.9 WebSocket 配置

```java
@Configuration
@EnableWebSocket
public class WebSocketConfig implements WebSocketConfigurer {

    private final NotificationWebSocketHandler handler;

    public WebSocketConfig(NotificationWebSocketHandler handler) {
        this.handler = handler;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(handler, "/ws")
                .setAllowedOrigins("*");  // 生产按需收紧
    }
}
```

### 4.10 前端

```javascript
function connect() {
  // URL 不带 token，token 走首条消息鉴权
  const ws = new WebSocket('ws://localhost:8080/ws');
  const receivedIds = new Set();  // 幂等去重

  ws.onopen = () => {
    // 连接建立后立即鉴权
    ws.send(JSON.stringify({
      type: 'auth',
      token: localStorage.getItem('token')
    }));
  };

  ws.onmessage = (event) => {
    const msg = JSON.parse(event.data);

    // 鉴权结果
    if (msg.type === 'auth_ok') { console.log('鉴权通过'); return; }
    if (msg.type === 'auth_fail') { ws.close(); return; }

    // 心跳响应
    if (msg.type === 'pong') { return; }

    // 业务消息：幂等去重
    if (receivedIds.has(msg.msgId)) return;
    receivedIds.add(msg.msgId);

    // 处理推送 + 回 ACK
    handleMessage(msg);
    ws.send(JSON.stringify({ type: 'ack', msgId: msg.msgId }));
  };

  ws.onclose = () => setTimeout(connect, 3000);  // 断线重连
}

// 心跳保活：每 25 秒发一次
setInterval(() => {
  if (ws && ws.readyState === WebSocket.OPEN) {
    ws.send(JSON.stringify({ type: 'ping' }));
  }
}, 25000);

connect();
```

---

## 五、可靠性兜底（不丢消息）

WebSocket 是「尽力投递」的传输层，服务端 `sendMessage` 成功 ≠ 用户一定看到（可能刚好断网、浏览器崩溃）。真正「不丢」需要**三层兜底**：

### 第 1 层：服务端离线队列（已实现）

用户不在线 → 消息进 `offline:msg:{userId}` → 上线时 `pullAndPush` 补偿。

### 第 2 层：客户端 ACK 确认（端到端确认）

解决「服务端推了但客户端没收到」。核心：**推给客户端后不立即认为送达，等客户端 ACK**。

```java
// 服务端：待确认消息表 msgId -> (userId, payload)
private final Map<String, PendingMsg> pendingAcks = new ConcurrentHashMap<>();

// 推送时记录待确认
private void sendAndTrack(WebSocketSession session, String userId, String payload) {
    String msgId = parseMsgId(payload);
    pendingAcks.put(msgId, new PendingMsg(userId, payload));
    session.sendMessage(new TextMessage(payload));
}

// 客户端 ACK 时移除
private void handleBusinessMessage(WebSocketSession session, TextMessage message) {
    JsonNode node = objectMapper.readTree(message.getPayload());
    if ("ack".equals(node.path("type").asText())) {
        pendingAcks.remove(node.path("msgId").asText());
    }
}

// 连接断开时：未 ACK 的消息转存离线队列，防止丢
@Override
public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
    String userId = (String) session.getAttributes().get("userId");
    // 该 userId 所有待确认消息转离线
    pendingAcks.forEach((msgId, pm) -> {
        if (pm.userId.equals(userId)) {
            offlineStore.save(userId, pm.payload);
        }
    });
    sessionManager.remove(userId, session);
}
```

### 第 3 层：幂等去重

离线补偿 + ACK 重试会引入**重复消息**。靠全局唯一 `msgId` 在客户端去重（见 4.10 前端代码的 `receivedIds`）。

> **`msgId` 是三套机制（离线补偿 / ACK / 幂等）的共同锚点，必须全局唯一。**

---

## 六、部署与监控

### 6.1 Redis 持久化（单机的可靠性底线）

```conf
appendonly yes
appendfsync everysec   # 最多丢 1 秒消息，单机最优平衡
```

> **明确边界**：单机方案在 Redis 进程崩溃时最多丢 1 秒消息；要「零丢失」需上主从/哨兵，这是单机的物理上限。

### 6.2 监控指标

| 指标 | 用途 |
|---|---|
| Stream 长度 `XLEN stream:ws` | 监控积压，及时告警 |
| Pending 数量 `XPENDING` | 消费能力是否跟上 |
| 离线队列长度 | 补偿是否堆积 |
| 在线连接数 | 会话健康度 |
| 端到端推送延迟 | 投递时效 |

---

## 七、单机到多实例的演进

当前单机方案的隐含前提，以及多实例时的失效点：

| 前提 | 单机成立原因 | 多实例会怎样 |
|---|---|---|
| 在线状态 | 本地 `Map` 就是权威 | ❌ 用户连在实例 A，业务在实例 B push，B 查不到 A 的 Map |
| 消息路由 | 同进程直接消费 Stream | ⚠️ 需要每个实例都消费同一 Stream，本地过滤 |

**多实例演进方案**（现在不用做，但留好口子）：

1. **在线状态上 Redis**：`online:{userId}` = 1（带 TTL + 心跳续期）
2. **消息广播消费**：所有实例消费同一 `stream:ws`，`userId` 命中的实例才推
3. **精确路由**：用 `userId hash → 固定实例` 的一致性哈希分片

因为当前已用 Redis Stream 做统一入口，将来拆服务/扩实例时，发布端代码无需改动，只需调整消费端的在线判断逻辑，演进成本低。

---

## 八、总结

实现逻辑一句话：

> **前端 WebSocket 连接 + 首条消息 JWT 鉴权 → 服务端把 userId 和连接绑定在内存 Map → 业务侧 XADD 写 Redis Stream → 消费端按 userId 路由：在线直推 / 离线写 List → 上线补偿 + 客户端 ACK + msgId 幂等** 三层兜底保证不丢。

关键决策回顾：

1. **弃用 Pub/Sub，用 Redis Streams** —— 满足「不能丢」的唯一前提
2. **Redis 扮演三角色**：消息总线（Stream）+ 离线暂存（List）+ 鉴权黑名单（String）
3. **鉴权用「首条消息 + JWT」**，token 不进 URL，配合黑名单支持登出撤销
4. **可靠性靠三层兜底**：离线队列 + 客户端 ACK + 幂等去重
5. **单机有物理边界**（崩溃最多丢 1 秒），零丢失需上主从/哨兵

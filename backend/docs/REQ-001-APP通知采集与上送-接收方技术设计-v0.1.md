# REQ-001 APP 通知采集与上送 — 接收方技术设计（草案）

## 文档信息

| 项目 | 内容 |
|---|---|
| 文档编号 | REQ-001-RX-TD |
| 版本 | v0.2 |
| 状态 | 草案（待架构评审，**未进入编码阶段**） |
| 创建日期 | 2026-10-27 |
| 适用系统 | 通知接收平台（服务端） |
| 上游输入 | [接收方需求分析 v0.1](./REQ-001-APP通知采集与上送-接收方需求分析-v0.1.md)（REQ-001-RX）、[HTTP 接口契约 v0.1](./REQ-001-APP通知采集与上送-HTTP接口契约-v0.1.md)、[数据字典 v0.1](./REQ-001-APP通知采集与上送-数据字典-v0.1.md)、[可行性分析](./REQ-001-APP通知采集与上送-可行性分析.md)、[测试计划 v0.1](./REQ-001-APP通知采集与上送-测试计划-v0.1.md) |
| 下游产出 | 编码实现（Role 2）、代码审查（Role 3）——**待本文评审通过后启动** |
| 工程基线 | `callfans-standard` 1.0.0-SNAPSHOT，JDK 17，Spring Boot 3.5.9 |

> **本文档只做设计，不产出业务代码。** 所有类名、包名、表名、参数名均为设计契约，评审通过后由编码阶段落地。

---

## 0. 关键决策速览（评审先看这一页）

| # | 决策点 | 结论 | 备选 | 影响面 |
|---|---|---|---|---|
| D-01 | 部署形态 | 新增 `callfans-ingest` 模块（api + server），由 `admin` 打包部署（M1），按可独立拆分设计 | M2 admin 内置包 / M3 独立服务 | 全局 |
| D-02 | 鉴权方案 | **全部 `/v1/**` 免 token 校验**（v0.2 变更）。设备身份仅取 `X-Device-Id` 头，做格式校验 + 注册表存在性/状态校验；`register` 仍按契约签发 token，但服务端不校验（保留开关 `rx.auth.token-verify-enabled=false`） | 不透明 token / JWT 自包含（均登记为演进方案） | 注册+鉴权 |
| D-03 | 安全链 | 新增 `@Order(1)` + `securityMatcher("/v1/**")` 的第二条 `SecurityFilterChain`，`permitAll()` 全部 `/v1/**`，不改动既有链 | 扩白名单 | 与现有后台隔离 |
| D-04 | 响应体 | 新建 `RxResponse`，**不复用** `R` / `AjaxResult` | 改造 `R` | 契约一致性 |
| D-05 | 异常处理 | 新建 `IngestExceptionHandler`，`basePackages` 限定 + `HIGHEST_PRECEDENCE` | 改 `GlobalExceptionHandler` | 契约一致性 |
| D-06 | 去重实现（一期） | `SELECT event_id IN (...)` 预查 + 批量插入 + 唯一键兜底重算 | `ON DUPLICATE KEY` 推导计数 | 计数准确性 |
| D-07 | 落库模式（一期） | 同步落库后应答（单事务） | 先入 MQ 再应答 | 延迟/可靠性 |
| D-08 | 数据源 | 新增独立数据源 `rx`（独立 Druid 池，30 连接），不挤占 `callfans-standard` 的 20 连接 | 复用主数据源 | 稳定性 |
| D-09 | 分区策略（一期） | 不分区 + `event_id` 唯一键 + 限速批量 DELETE | RANGE 分区 + 去重表 | 存储演进 |
| D-10 | 敏感拦截 | DFA 多模式匹配（Hutool `WordTree`），规则随 `configVersion` 缓存 | 逐条正则 | p95 延迟 |
| D-11 | 服务端加密 | 字段级 AES-256-GCM（随机 IV，密文 `ver‖iv‖ct‖tag`），仅加密正文列 | 磁盘级 TDE | 合规 |
| D-12 | 入站 JSON 解析 | Jackson + `StreamReadConstraints`（嵌套 8 / 单串 32KB），**不使用 FastJSON2 解析不可信输入** | FastJSON2 | 安全 |
| D-13 | 限流 | 自研 Lua 令牌桶，返回 `429 + Retry-After + retryAfterMs` | 复用 `@RateLimiter`（返回 HTTP 200，不可用） | 契约 |
| D-14 | 请求级审计 | 请求级不落库，只落日志 + SkyWalking；`rx_audit_log` 仅记录状态变更类操作 | 每请求落库 | 写放大（修正上游 §4） |
| D-15 | 异步化边界 | 主链路全同步；只有审计/指标/规则刷新走独立线程池 | 全异步 | 延迟与一致性 |

> D-14 是对需求分析 §4 的一处**主动修正**：1 万设备档峰值约 104 QPS，全量请求审计落库约 900 万行/天，写放大比业务数据还大，且无查询价值。改为「日志文件 + 链路追踪」承载请求级审计，`rx_audit_log` 只记状态变更（注册/禁用/恢复/删除/配置发布）。

> **D-02（v0.2 变更）**：按评审意见，设备上送类接口（`/v1/notify/events`、`/v1/device/heartbeat`、`/v1/config`、`/v1/diagnostics/samples`、`/v1/device/delete`）以及 `register` **一律不做 token 校验，无 `Authorization` 直接放行**。设备身份仅由 `X-Device-Id` 头提供，服务端做三步轻校验：① 32 位小写 hex 格式；② `rx_device` 中存在且 `status=ACTIVE`；③ 头与 body 内 `deviceId` 一致。**安全边界随之下降**：任何持有合法格式 deviceId 的调用方均可上送数据，因此补偿措施为「注册表存在性校验 + 设备级/IP 级/全局三级限流 + 全量审计日志 + 可随时把设备置为 DISABLED」，详见 §10 R-17。`register` 仍按契约返回 token，仅客户端留存，服务端 `rx.auth.token-verify-enabled=false` 时不读不验，二期可零改造打开。

---

## 1. 设计目标与约束

### 1.1 目标（可度量）

| 维度 | 目标 | 来源 |
|---|---|---|
| 受理延迟 | 服务端处理 p95 ≤ 200ms（网关到应答） | REQ-001-RX §3.1 / §7.3 |
| 可用性 | 受理接口月可用性 ≥ 99.9% | §10 |
| 数据不丢 | 已返回 `202` 的数据丢失为 0（含重启、发布、主从切换） | §10 |
| 计数正确 | `accepted + duplicates + rejected.length == events.length` 100% 成立 | §10 / 契约 §4.3 |
| 重复入库 | 0，且 `duplicates` 计数准确 | §10 |
| 隔离性 | 新链路故障（慢 SQL、GC、线程池耗尽）不得影响现有后台接口 | 本文新增 |

### 1.2 硬约束（来自现有工程，不可绕过）

| # | 事实 | 出处 | 设计应对 |
|---|---|---|---|
| C-01 | 全局只有一条 `SecurityFilterChain`，末尾 `anyRequest().authenticated()` | [SecurityConfig.java](file:///d:/workspace-open/callfans-standard/framework/src/main/java/cn/callfans/framework/config/SecurityConfig.java#L92-L131) | 新增 `@Order(1)` 的 `/v1/**` 独立链 |
| C-02 | `GlobalExceptionHandler` 是 `@RestControllerAdvice`（无 `basePackages`、无 `@Order`），统一返回 `AjaxResult` | [GlobalExceptionHandler.java](file:///d:/workspace-open/callfans-standard/framework/src/main/java/cn/callfans/framework/web/exception/GlobalExceptionHandler.java) | 新增高优先级、限定包的 advice |
| C-03 | `@MapperScan` 只扫 `cn.callfans.mobile.server.impl.**.mapper` | [AdminApplication.java](file:///d:/workspace-open/callfans-standard/admin/src/main/java/cn/callfans/admin/AdminApplication.java#L16) | 追加扫描包（`@MapperScan` 可重复标注） |
| C-04 | `XssFilter` 对非 GET/DELETE 请求包装 `XssHttpServletRequestWrapper`，会 HTML 转义 | [XssFilter.java](file:///d:/workspace-open/callfans-standard/commons/src/main/java/cn/callfans/commons/filter/XssFilter.java) | `/v1/**` 必须加入 `xss.excludes` |
| C-05 | `RepeatableFilter` 注册在 `/*`（`LOWEST_PRECEDENCE`），会缓存整个请求体 | [FilterConfig.java](file:///d:/workspace-open/callfans-standard/framework/src/main/java/cn/callfans/framework/config/FilterConfig.java) | 体积/压缩校验过滤器前置到 `HIGHEST_PRECEDENCE + n` |
| C-06 | `R` 结构为 `{int code, String msg, T data}`，与契约 `{code:String, message, serverTime, retryable, retryAfterMs}` 不兼容 | [R.java](file:///d:/workspace-open/callfans-standard/commons/src/main/java/cn/callfans/commons/core/domain/R.java) | 新建 `RxResponse` |
| C-07 | dynamic-datasource `primary: gy_gateway`，每源 `max-active: 20` | [application-mobile.yaml](file:///d:/workspace-open/callfans-standard/admin/src/main/resources/application-mobile.yaml) | 新增 `rx` 数据源，独立池 |
| C-08 | `@RateLimiter` 超限抛 `ServiceException` → 被全局处理成 HTTP 200 | [RateLimiterAspect.java](file:///d:/workspace-open/callfans-standard/framework/src/main/java/cn/callfans/framework/aspectj/RateLimiterAspect.java) | 自研 Lua 令牌桶，直接写 429 |
| C-09 | `AESSupport` 为 AES/ECB 且 `System.out.println` 明文 | [AESSupport.java](file:///d:/workspace-open/callfans-standard/commons/src/main/java/cn/callfans/commons/utils/encryption/AESSupport.java) | 新建 `AesGcmCipher`，不复用 |
| C-10 | RocketMQ 接入不完整（producer 代码被整体注释） | `DeviceMQProducer` / `SyncTaskProducer` | 一期不依赖 MQ |
| C-11 | 全仓 `@RestController` 只在 `admin` 模块 | — | 控制器随 `admin` 部署（M1） |
| C-12 | JDK 17 | 根 `pom.xml` | 不可用虚拟线程（需 JDK 21） |

### 1.3 设计假设（随 RQ 冻结而收敛）

- A-01 规模按 **1 万设备起步、架构预留 10 万**（RQ-01）。当 RQ-01 定为 10 万时，D-09/去重方案切换为二期形态，见 §11。
- A-02 单设备日事件 300 条、单条 1.5KB、峰值系数 3×（RQ-02）。
- A-03 去重窗口取 `max(历史 ttlDays, 7)` 且**单调不减**（RQ-04）。
- A-04 本期只落库 + 内部查询，不做数仓分发（RQ-09）。
- A-05 部署在单机房、MySQL 单主 + 从库、Redis 主从。

---

## 2. 总体架构

### 2.1 逻辑架构

```mermaid
flowchart TB
    APP["Android 采集端"]

    subgraph EDGE["接入层"]
        LB["Nginx / SLB<br/>TLS1.2+ / HTTP2 / 不做 3xx 跳转"]
    end

    subgraph APP_LAYER["应用层 callfans-ingest（部署于 admin 进程）"]
        direction TB
        FILTER["过滤器链<br/>XssFilter(excl) → RequestIdMdc → ContentLengthGuard → GzipLimit<br/>（不校验 token，身份取 X-Device-Id）"]
        CTRL["Controller 层<br/>register / notify / config / heartbeat / diagnostics"]
        SVC["Service 层<br/>DeviceAuthService / IngestService / ConfigService<br/>HeartbeatService / DiagService / CleanupService"]
        DAO["DAO 层<br/>MyBatis-Plus Mapper + 手写批量 SQL"]
        INFRA["基础设施<br/>AesGcmCipher / TokenBucketLimiter / SensitiveFilter<br/>IngestExceptionHandler / RxResponse"]
    end

    subgraph MIDDLE["中间件"]
        MYSQL[("MySQL 8.0<br/>callfans-rx（独立数据源 rx）")]
        REDIS[("Redis<br/>限流 / 配置 / 心跳频控 / 设备状态缓存")]
    end

    OBS["可观测<br/>Actuator + Micrometer + SkyWalking + 日志文件"]

    APP -->|HTTPS| LB
    LB --> FILTER --> CTRL --> SVC --> DAO --> MYSQL
    SVC --> REDIS
    INFRA -.被调用.-> SVC
    APP_LAYER --> OBS
```

**分层职责边界**

| 层 | 职责 | 禁止 |
|---|---|---|
| Filter | 请求标识、体积/压缩防护、`X-Device-Id` 格式校验与 MDC 注入 | 不做业务校验、不查业务表、**不做 token 校验** |
| Controller | 协议适配、请求头校验、调用 Service、组装 `RxResponse` | 不写业务分支、不直接调 Mapper |
| Service | 编排、事务边界、幂等、去重、计数 | 不感知 HTTP |
| DAO | SQL 与批量写入 | 不写业务判断 |
| Infra | 加密、限流、敏感匹配、异常映射、响应封装 | 不含业务状态 |

### 2.2 请求处理链路（过滤器精确顺序）

```mermaid
flowchart LR
    A["Tomcat<br/>maxThreads=200<br/>connectionTimeout=5s<br/>maxSwallowSize=256KB"] --> B["XssFilter<br/>HIGHEST_PRECEDENCE<br/>（/v1/** 已排除）"]
    B --> C["RequestIdMdcFilter<br/>HIGHEST+10"]
    C --> D["ContentLengthGuardFilter<br/>HIGHEST+20"]
    D --> E["GzipLimitFilter<br/>HIGHEST+30"]
    E --> F["SecurityFilterChain@Order(1)<br/>securityMatcher(/v1/**)<br/>permitAll() 全部放行"]
    F --> G["DeviceIdHeaderFilter<br/>仅校验 X-Device-Id 格式，不验 token"]
    G --> H["DispatcherServlet"]
    H --> I["RepeatableFilter<br/>LOWEST_PRECEDENCE"]
```

要点：

1. `XssFilter` 已占 `HIGHEST_PRECEDENCE`，新增过滤器必须用 `+10/+20/+30`，否则顺序不确定（同 order 时按注册顺序，不可依赖）。
2. `ContentLengthGuardFilter` 必须在 `GzipLimitFilter` 之前：先看 `Content-Length` 直接拒绝 >256KB，避免读流。
3. `GzipLimitFilter` 用「限额 `InputStream` 包装」实现：解压后累计 >1MB、或 `解压字节/压缩字节 > 50` 立即中断并返回 413，**不把解压结果读进内存**。
4. `RepeatableFilter` 位于链尾，此时 body 已被限流校验，最多缓存 256KB，风险可控，无需改造（C-05 已消解）。
5. **不设 `DeviceTokenAuthFilter`**（v0.2 变更）：`/v1/**` 全部 `permitAll()`，`Authorization` 头一律忽略。`DeviceIdHeaderFilter` 只做 `X-Device-Id` 的 32 位小写 hex 格式校验并写入 MDC，**不查库、不验签、不校验 token**；设备存在性与状态由 Service 层（`DeviceAuthService.requireActive(deviceId)`）判断，属业务校验而非鉴权。

### 2.3 部署形态：三方案对比

| 方案 | 说明 | 优势 | 劣势 | 适用场景 |
|---|---|---|---|---|
| **M1 新增模块（推荐）** | 新增 `callfans-ingest/api` + `callfans-ingest/server`，由 `admin` 依赖并打包进 `callfans-standard.jar` | 复用现有 Boot 基建、数据源、Job、监控、日志、发布流水线；零新增运维单元；包边界清晰、可用 ArchUnit 约束「ingest 不得反向依赖 admin」；拆分成本最低 | 与后台业务共享 JVM/容器，Full GC 或后台慢接口会挤占资源；无法按受理流量独立扩缩容；发布相互牵制 | ≤10 万设备；团队小；上线时间紧；**本设计采用** |
| M2 admin 内置包 | 直接在 `cn.callfans.admin.ingest` 下建包 | 改动最小，最快跑通 | MVC 配置、Security、XSS、异常 advice 全部混布，冲突面最大；分层污染；后续拆分需重构 | POC / 联调 / 内部演示，**不可上生产** |
| M3 独立服务 | 独立 Spring Boot 应用、独立端口与独立进程 | 资源、发布、扩缩容、故障域完全隔离；可独立安全策略与日志策略；合规数据面隔离 | 新增部署单元与运维成本；需独立接入网关/注册/监控；公共代码需下沉 commons | ≥10 万设备；合规要求数据面隔离；有独立 SRE |

**结论**：一期选 M1，但按 M3 的可拆性设计——`ingest` 不依赖 `admin`、独立数据源、独立线程池、独立安全链、独立异常 advice、独立日志 logger 名。二期只需新增一个 `@SpringBootApplication` 主类 + 独立 `application-ingest.yaml` 即可平移，无需改业务代码。

### 2.4 模块依赖

```mermaid
flowchart LR
    ADMIN["admin（唯一可部署 jar）"] --> ING_S["callfans-ingest-server"]
    ADMIN --> MOB_S["callfans-mobile-server"]
    ADMIN --> SOC_S["callfans-social-server"]
    ING_S --> ING_A["callfans-ingest-api"]
    ING_S --> COM["callfans-commons"]
    ING_S --> FW["callfans-framework"]
    MOB_S --> COM
    SOC_S --> COM
```

- `callfans-ingest-api`：DTO、枚举、错误码常量、Service 接口（供未来其他模块调用）。
- `callfans-ingest-server`：Controller、Service 实现、Mapper、配置、Job。
- `admin/pom.xml` 增加 `callfans-ingest-server` 依赖；`pom.xml` `<modules>` 增加 `ingest` 聚合模块（`ingest/pom.xml` + `ingest/api` + `ingest/server`）。

---

## 3. 模块划分与包结构

### 3.1 包结构

```text
cn.callfans.ingest
├── api
│   ├── dto
│   │   ├── req   RegisterRequest / NotifyEventsRequest / NotifyEventDTO
│   │   │         / HeartbeatRequest / DiagSamplesRequest
│   │   ├── resp  RxResponse / RegisterResponse / IngestResponse
│   │   │         / RejectedItem / ConfigResponse
│   │   └── enums BodyQuality / RejectReason / ErrorCode / DeviceStatus
│   └── constant  IngestConstants（上限、头名、路径）
└── server
    ├── controller  DeviceRegisterController / NotifyEventController
    │                ConfigController / HeartbeatController / DiagnosticsController
    ├── service     DeviceAuthService / IngestService / ConfigService
    │                HeartbeatService / DiagService / RetentionService
    ├── service.impl
    ├── dao.mapper  RxDeviceMapper / RxDeviceTokenMapper / RxEventMapper
    │                RxBatchMapper / RxConfigMapper / RxHeartbeatMapper / RxDiagMapper
    ├── dao.entity  RxDevice / RxDeviceToken / RxEvent / RxBatch / RxConfigVersion
    │                RxHeartbeatDaily / RxDiagSample
    ├── config      IngestSecurityConfig / IngestWebConfig / IngestAsyncConfig
    │                IngestProperties / JacksonConfig / DataSourceRxConfig
    ├── filter      RequestIdMdcFilter / ContentLengthGuardFilter / GzipLimitFilter
    ├── security    DeviceIdHeaderFilter / DeviceContext（**无 token 校验**）
    ├── advice      IngestExceptionHandler
    ├── infra       AesGcmCipher / TokenBucketLimiter / SensitiveMatcher
    │                EtagSupport / IdHash
    ├── job         RxRetentionJob / RxHeartbeatRollupJob
    └── metrics     IngestMetrics
```

### 3.2 对现有工程的改造点（6 处，必须与编码同步提交）

| # | 文件 | 改造内容 | 风险 |
|---|---|---|---|
| M-01 | [AdminApplication.java](file:///d:/workspace-open/callfans-standard/admin/src/main/java/cn/callfans/admin/AdminApplication.java#L16) | `@MapperScan` 追加 `cn.callfans.ingest.server.dao.mapper`（`@MapperScan` 可重复标注，也可并入现有 `basePackages` 数组） | 漏配 → `NoSuchBeanDefinitionException`，启动即失败，属可及时发现 |
| M-02 | `application-mobile.yaml` 或新增 `application-ingest.yaml` | 新增 `spring.datasource.dynamic.datasource.rx`（url `jdbc:mysql://172.25.1.217:3306/callfans-standard?...&rewriteBatchedStatements=true`，`max-active: 30`，`connectionInitSqls: SET SESSION innodb_lock_wait_timeout=5`）；`xss.excludes` 追加 `/v1/**` | `rewriteBatchedStatements` 漏配 → 批量插入退化为 N 次往返，p95 恶化 15–30ms |
| M-03 | [SecurityConfig.java](file:///d:/workspace-open/callfans-standard/framework/src/main/java/cn/callfans/framework/config/SecurityConfig.java) | **不改原文件**，新增 `IngestSecurityConfig` 定义 `@Order(1)` 的 `SecurityFilterChain`，`securityMatcher("/v1/**")`，`authorizeHttpRequests(a -> a.anyRequest().permitAll())`，`csrf.disable()`、`SessionCreationPolicy.STATELESS`，**不注册任何 AuthenticationFilter** | ① 若忘记 `securityMatcher`，新链会吞掉全部请求，导致后台接口 401；② 若误加 `authenticationEntryPoint` 或 token filter，会在无 token 时返回 401，违反 v0.2 的免鉴权要求 |
| M-04 | 新增 `IngestExceptionHandler` | `@RestControllerAdvice(basePackages = "cn.callfans.ingest.server.controller")` + `@Order(Ordered.HIGHEST_PRECEDENCE)` | 若不限定包，会拦截全站异常 |
| M-05 | [FilterConfig.java](file:///d:/workspace-open/callfans-standard/framework/src/main/java/cn/callfans/framework/config/FilterConfig.java) | 不改；新过滤器通过 `@Bean FilterRegistrationBean` 与显式 order 注册 | 与 `XssFilter` 同为 `HIGHEST_PRECEDENCE` 会顺序不确定 |
| M-06 | `pom.xml` / `admin/pom.xml` | 新增 `ingest` 聚合模块与 `callfans-ingest-server` 依赖 | 模块顺序错误导致编译失败 |

> 说明：`xss.excludes` 必须显式配置。`XssFilter` 对 POST body 做 HTML 转义，而通知正文天然含 `<b>`、`&`、emoji 等字符，转义会**静默污染业务数据**，且事后无法还原。这是本次集成中风险最高的一个点，需在编码阶段加断言测试：POST `/v1/notify/events` 携带含 `<script>` 的正文，落库值必须与原文**逐字节一致**。

---

## 4. 技术选型

### 4.1 选型总表

| 领域 | 选型 | 版本/来源 | 关键理由 |
|---|---|---|---|
| Web/容器 | Spring Boot 3.5.9 内置 Tomcat | 现有 | 复用，不引入 WebFlux |
| 持久层 | MyBatis-Plus 3.5.5 + 手写批量 SQL | 现有 | 批量 insert 需手写 `INSERT ... VALUES (...),(...)`，MP 的 `saveBatch` 逐条拼 SQL 不够 |
| 连接池 | Druid 1.2.21（独立 `rx` 源） | 现有 | 连接隔离 |
| 缓存 | Caffeine 2.9.3（本地）+ Redis（分布式） | 现有 | 两级缓存，本地挡 99% 读 |
| 分布式锁 | Redisson 3.26.1 | 现有 | 仅用于注册串行化与配置发布 |
| 限流 | 自研 Lua 令牌桶 | 新增 | 需返回 429 + Retry-After |
| JSON（入站） | Jackson + `StreamReadConstraints` | 现有 | 深度/长度硬限制内置于解析器 |
| JSON（出站/内部） | FastJSON2 2.0.53 | 现有 | 仅用于可信对象序列化 |
| 加解密 | JDK `AES/GCM/NoPadding` | JDK 17 | 免依赖，AEAD 自带完整性 |
| 敏感匹配 | Hutool `WordTree`（DFA） | 现有 5.8.27 | O(n) 多模式匹配 |
| 任务调度 | callfans-job 2.4.1 / XXL-Job 2.4.0 | 现有 | 清理与日汇总，避免 `@Scheduled` 多实例重复执行 |
| 链路追踪 | SkyWalking 8.12.0 | 现有 | 已集成 apm-toolkit |
| 指标 | Micrometer + Actuator | 现有 | `management.endpoints.web.exposure.include=*` |
| MQ | **一期不引入** | — | C-10：现有 RocketMQ 接入不完整；且同步落库已满足 200ms 预算 |

### 4.2 逐项论证

#### 选型 1：设备身份识别 — 本期免 token（`X-Device-Id` 弱标识）

> **v0.2 决策变更**：设备侧全部接口不做 token 校验。原「不透明 token vs JWT」的方案对比保留在下方，作为二期可选加固的备选清单，**本期均不启用**。

| 方案 | 优势 | 劣势 | 适用场景 |
|---|---|---|---|
| **A. 免 token，`X-Device-Id` 弱标识（本期采用）** | 客户端零鉴权状态机，无 token 过期/续期/宽限期问题；服务端少一次缓存读（省 0.5ms）与一张热表的读写；重装、清数据、刷机后仍能立即上送，可用性最高；调试与联调成本最低 | **无调用方身份保证**：知晓或枚举 deviceId 即可伪造上送；无法区分「本人设备」与「他人伪造」；依赖限流与注册表状态做唯一约束 | **本期采用**：内网/受控分发、设备 ID 由服务端下发或强随机、可接受伪造风险 |
| B. 不透明随机 token | 可即时吊销；契约已定义双 token 宽限 24h；泄露影响面可控 | 每请求一次缓存读；客户端需处理 401/续签；重注册与宽限期逻辑复杂 | 二期若开放公网上送、或合规要求「调用方可认证」时启用 |
| C. JWT 自包含 | 完全无状态；水平扩容无感 | 吊销需黑名单；宽限期需双密钥或双 `kid` | 设备规模极大且几乎不吊销 |

**本期落地细节（方案 A）**

1. **身份来源**：只认 `X-Device-Id`（32 位小写 hex）。缺失或格式非法 → `400 INVALID_PAYLOAD`。
2. **`Authorization` 头**：即使客户端携带也**一律忽略**，不解析、不校验、不打日志内容，避免误以为鉴权生效。
3. **三步轻校验**（Service 层，非鉴权）：
   - `rx_device` 中存在该 `device_id`；不存在 → `403 DEVICE_NOT_REGISTERED`（建议补契约 G-N06）。
   - `status = ACTIVE`；否则 → `403 DEVICE_DISABLED`。
   - 头与 body 内 `deviceId` 一致；否则 → `400 INVALID_PAYLOAD`。
4. **设备状态缓存**：Caffeine `deviceId → {status}`，`expireAfterWrite=10s`，`maximumSize=100_000`；禁用/恢复时通过 Redisson `RTopic` 广播清除，秒级收敛。这一层只为省 DB 读，**不承担身份认证职责**。
5. **`register` 仍签发 token**：按契约返回，写 `rx_device_token`（只存 `sha256`），但服务端不校验。开关 `rx.auth.token-verify-enabled=false`（默认关闭）；二期置 `true` 并挂上 `DeviceTokenAuthFilter` 即可启用，无需改客户端（客户端本来就在带）。
6. **补偿性防护**（因免鉴权而必须具备）：
   - 限流：设备 20 条/s（突发 60）+ IP 120 条/s + 全局 5000 条/s，超限 `429`。
   - 设备注册来源校验：`register` 记录首次来源 IP 与 UA，异常 deviceId 批量出现时告警。
   - 全量审计：请求级日志保留 `deviceId` 前 8 位、IP、`batchId`，保留 180 天（§9.1）。
   - 一键止损：`rx:cfg:killswitch` 支持按 deviceId 黑名单即时拒收（§5.4）。

#### 选型 2：请求级幂等实现

| 方案 | 优势 | 劣势 | 适用场景 |
|---|---|---|---|
| **A. `rx_batch` 唯一键抢占 + 结果快照重放（推荐）** | 语义最完整：同指纹重放首次结果、异指纹 409；结果快照让重放零计算；与「先落库后应答」天然契合 | 需要一张批次表；结果 JSON 占空间（单批 ≤50 条，约 2–6KB） | **本设计采用** |
| B. Redis `SETNX batchId` | 极快，无 DB 压力 | Redis 不是持久化真相源，主从切换/过期会丢；结果快照需另存；与 DB 事务不在一个原子域 | 仅作前置快速失败，不作为唯一依据 |
| C. 不做请求级幂等，只靠 `eventId` | 最简单 | 客户端网络重试会重复走完整流水线；无法识别「同 batchId 不同内容」的 409 场景 | 契约不满足 |

**落地细节（并发同 `batchId` 的处理）**

1. 快路径：`SELECT batch_id, fingerprint, status, result_json FROM rx_batch WHERE batch_id = ?`。
2. 命中且 `fingerprint` 相同 → 直接以存储的 `result_json` 回放（**不重新计数**，`duplicates` 保持首次值）。
3. 命中且 `fingerprint` 不同 → `409 IDEMPOTENCY_CONFLICT`。
4. 未命中 → 在业务事务内 `INSERT rx_batch(status=PROCESSING)`。并发下第二个事务会在唯一键上等待，待第一个事务提交后抛 `DuplicateKeyException` → 捕获后重查并走步骤 2/3。
5. 若等待超时（`innodb_lock_wait_timeout=5`）→ 返回 `202 {retryable:true, retryAfterMs:100}`，**不返回 409**（客户端会复用同 `batchId` 重试，安全）。

> 为什么不返回 409：契约 §4.1 只把 409 定义为「同 batchId 不同内容」，并发同内容重试若返回 409 会诱导客户端丢弃批次，造成数据丢失。此项需回写契约（G-05）。

#### 选型 3：记录级去重计数

| 方案 | 优势 | 劣势 | 适用场景 |
|---|---|---|---|
| **A. `IN` 预查 + 批量插入 + 唯一键兜底（推荐，一期）** | 计数**可直接推导**，不依赖驱动/存储返回值语义；一次 `IN` 查询走覆盖索引 ≤2ms | 两次往返（1 查 + 1 写）；极端并发下仍需兜底重算 | **本设计采用** |
| B. `INSERT ... ON DUPLICATE KEY UPDATE` 用 affectedRows 推导 | 一次往返 | Connector/J 默认 `useAffectedRows=false`（即开启 `CLIENT_FOUND_ROWS`），「更新但未变更」返回 0 而非 2，`accepted/duplicates` **无法可靠区分**；且 `ON DUPLICATE` 会触发行锁放大 | 不适合需要精确计数的场景 |
| C. `INSERT IGNORE` + `ROW_COUNT()` | 一次往返 | 会吞掉非唯一键类错误（数据被静默丢弃），且分不清「重复」与「其他警告」 | 不推荐 |
| D. Redis `SADD` 前移 + DB 唯一键兜底（二期） | 一次 Pipeline 完成 50 条判重，DB 只写新数据；10 万档把 DB 判重压力降 80% | Redis 与 DB 存在一致性窗口；需处理 Redis 丢数据后的重放 | ≥10 万设备时启用 |

**计数口径（必须以代码保证，压测用例覆盖）**

```
accepted   = 成功插入数据库的条数
duplicates = 批内重复 + 已存在于 rx_event 的条数
rejected   = 字段非法 / 过期 / 敏感命中 / 体积超限 的条数
恒等式     = accepted + duplicates + rejected.length == events.length
```

单条事件的判定优先级（与需求分析 §3.3 一致）：`结构非法(400整批)` > `批内重复` > `字段非法` > `过期` > `敏感` > `已存在(计入 duplicates)` > `入库成功`。

#### 选型 4：限流

| 方案 | 优势 | 劣势 | 适用场景 |
|---|---|---|---|
| **A. 自研 Lua 令牌桶（推荐）** | 精确返回 `429` + `Retry-After`（秒）+ body `retryAfterMs`；桶容量/速率可热更新；一次 `EVAL` 完成 降速+取令牌 | 需自行维护 Lua 脚本与测试 | **本设计采用** |
| B. 复用 `@RateLimiter` + `RateLimiterAspect` | 零开发 | 超限抛 `ServiceException` → 被全局 advice 转成 **HTTP 200 + AjaxResult**，客户端无法识别；无 `Retry-After` | 不可用（C-08） |
| C. Sentinel | 功能强、有控制台 | 新增中间件与运维成本，当前仅需设备级/IP 级两个维度 | 未来若需熔断降级再引入 |

**限流维度**

| 维度 | 配额（默认值） | Key | 说明 |
|---|---|---|---|
| 设备上送 | 20 条/秒，突发 60 | `rx:rl:ev:{deviceId}` | RQ-05 默认值 |
| 注册 | 10 次/分钟/设备 + 30 次/分钟/IP | `rx:rl:reg:{deviceId}` / `rx:rl:reg:ip:{ip}` | 防刷 hashing 耗尽 |
| 全局入口 | 单实例 600 QPS | `rx:rl:global` | 保护性上限，非业务配额 |
| 心跳 | 最小间隔 5min（`SET NX EX 300`） | `rx:hb:{deviceId}` | 超频**静默丢弃 + 计数**，仍返回 204（契约要求 204，返回 429 会让客户端进入退避状态机，收益为负） |

#### 选型 5：敏感内容二次拦截

| 方案 | 优势 | 劣势 | 适用场景 |
|---|---|---|---|
| **A. DFA 多模式匹配（推荐）** | 一次扫描覆盖全部关键词，50 条 × 1.5KB 约 3ms；规则热更新；无误报放大 | 只支持字面量关键词，复杂语义规则需叠加少量正则 | **本设计采用**，字面量为主 + 正则白名单（≤10 条） |
| B. 逐条正则 | 表达能力强 | 50 条 × 每条 N 个正则，p95 极易突破 200ms；灾难性回溯风险 | 规则数 <5 且可保证无回溯时可用 |
| C. 外调内容安全服务 | 识别能力强 | 同步外呼 50–200ms，直接击穿延迟预算 | 异步旁路，不可在主链路 |

**规则来源与更新**：规则集随 `configVersion` 一起发布（RQ-06），存储在 `rx_config_version` 的 `sensitiveRuleset` 节点；服务端持有 `SensitiveMatcher` 单例，配置发布后通过 `RTopic` 触发重建，重建失败则沿用上一版本（**规则更新失败不能导致主链路不可用**）。

#### 选型 6：服务端存储加密

| 方案 | 优势 | 劣势 | 适用场景 |
|---|---|---|---|
| **A. 字段级 AES-256-GCM（推荐）** | 直接防「DBA 直连看库」与备份泄露；密钥与数据分离；可按字段差异化 | 加解密开销（50 条 × 3 字段 ≈ 1–2ms）；加密列无法做模糊检索（本期不需要） | **本设计采用** |
| B. 磁盘 / TDE | 零代码改动、无性能损耗 | 只防介质丢失，不防内部人；云厂商之外的 TDE 部署复杂 | 作为兜底同时开启 |
| C. 应用层信封加密 + KMS | 密钥轮换最规范 | 需 KMS 服务，本期基础设施不具备 | 三期 |

**落地细节**

- 密文格式：`[1B 版本][12B IV][N B 密文][16B Tag]`，存 `VARBINARY`。
- 仅加密 `title` / `text` / `big_text` / `messages` 四列；`package_name`、`app_category`、时间、`seq`、`body_quality` 保持明文以支持索引与统计。
- 密钥来源：环境变量 `RX_AES_KEY_B64`（32 字节 Base64），由部署平台注入；**禁止写入 yaml 与代码**。版本字节用于平滑轮换（新增 `RX_AES_KEY_B64_V2` 后，读时按版本选密钥，写时用最新版）。
- 禁止复用 [AESSupport.java](file:///d:/workspace-open/callfans-standard/commons/src/main/java/cn/callfans/commons/utils/encryption/AESSupport.java)：ECB 模式 + 明文 `System.out`，两项均违反安全规约。

#### 选型 7：入站 JSON 解析

| 方案 | 优势 | 劣势 | 适用场景 |
|---|---|---|---|
| **A. Jackson + `StreamReadConstraints`（推荐）** | 嵌套深度 8、单字符串 32KB 由解析器**硬限制**，超限抛 `StreamConstraintsException`，天然防深嵌套炸弹；Spring MVC 默认集成 | 需自定义 `JsonMapper` Bean；FastJSON2 的注解不生效 | **本设计采用** |
| B. FastJSON2 | 性能好、注解生态已在仓库使用 | 历史上多次因 `autoType` 出现反序列化漏洞；深度限制需手写预扫描 | 只用于**可信对象**的出站序列化 |

配置要点：

```text
StreamReadConstraints.builder()
    .maxNestingDepth(8)
    .maxStringLength(32768)
    .maxNumberLength(32)
    .maxNameLength(256)
```

同时关闭 `FAIL_ON_UNKNOWN_PROPERTIES` 的反面——**保留严格模式**：未知字段直接判 `INVALID_PAYLOAD`，防止客户端误传正文类字段到心跳/诊断端点（隐私要求）。

#### 选型 8：落库模式

| 方案 | 优势 | 劣势 | 适用场景 |
|---|---|---|---|
| **A. 同步落库后应答（推荐，一期）** | 语义最简：`202` = 已持久化，无丢失风险；单批 50 行一次往返 ≈ 8ms，预算充裕 | 应答延迟 = DB 延迟；DB 抖动直接传导到客户端 | **本设计采用**（1 万–10 万档） |
| B. 先写 MQ 再应答 | 削峰、解耦、DB 故障时仍可接收 | 需保证 MQ 不丢（同步刷盘）；「已应答未落库」窗口存在；仓库 MQ 接入不完整（C-10） | ≥10 万档且写峰值超 DB 能力时 |
| C. 本地磁盘 WAL 兜底 | 极端可靠 | 实现复杂，与容器化部署冲突（本地盘非持久） | 不采用 |

DB 不可用时的行为（关键）：返回 `503` + `{retryable:true, retryAfterMs:5000}`，**绝不返回 202**。客户端会复用同 `batchId` 重试，幂等语义保证不重复。

---

## 5. 核心链路设计

### 5.1 设备注册 `POST /v1/device/register`

```mermaid
sequenceDiagram
    autonumber
    participant C as 客户端
    participant F as 过滤器链
    participant Ctl as DeviceRegisterController
    participant S as DeviceAuthService
    participant R as Redisson 锁
    participant DB as MySQL(rx)

    C->>F: POST /v1/device/register (X-Device-Id, 无 Authorization)
    F->>F: 体积/压缩校验 + MDC
    F->>Ctl: 放行（/v1/device/register 免 token）
    Ctl->>Ctl: 校验 deviceId 32 位小写 hex / clientVersion / schemaVersion
    Ctl->>S: register(req)
    S->>R: tryLock("rx:lock:reg:{deviceId}", 3s)
    R-->>S: 获取成功
    S->>DB: SELECT status FROM rx_device WHERE device_id=?
    alt 设备不存在
        S->>DB: INSERT rx_device(status=ACTIVE)
    else 已存在且 DISABLED
        S-->>Ctl: 403 DEVICE_DISABLED（不签发）
    else 已存在
        S->>DB: UPDATE last_seen_at / client_version / schema_version
    end
    S->>DB: 旧 token 置 grace_until = now + 24h
    S->>DB: INSERT rx_device_token(token_hash, expire_at = now + 30d)
    S->>S: 写 Redis rx:tok:{hash} + 广播失效
    S-->>Ctl: token + expiresIn + configVersion
    Ctl-->>C: 200 RxResponse
```

设计要点：

1. **注册免 token 但不免 `X-Device-Id`**（G-03），且头与 body 必须一致，否则 400。**所有设备侧接口同此规则**（v0.2：`/v1/**` 均不校验 token）。
2. 串行化用 Redisson `tryLock(3s, 10s)`，拿不到锁返回 `409`？不——返回 `202 retryable=true, retryAfterMs=200` 更符合客户端重试语义。**本设计采用 429 + retryAfterMs=200**，因为这是「暂时拿不到资源」而非「请求冲突」。
3. 注册接口限流：设备 10 次/分 + IP 30 次/分，超限 429。
4. `configVersion` 从缓存读，不在注册链路查配置表。
5. **token 仅签发、不校验**（v0.2）：`rx_device_token` 的写入与 `grace_until` 逻辑保留，保证契约响应字段不变；`rx.auth.token-verify-enabled=false` 时，上送链路完全不读该表。二期打开开关即可启用，客户端无需改动。

### 5.2 事件上送受理流水线 `POST /v1/notify/events`

这是全系统唯一的性能敏感链路，严格执行以下顺序（顺序不可调换，否则破坏客户端状态机）：

```mermaid
flowchart LR
    A["1 设备标识<br/>filter 已校验 X-Device-Id 格式"] --> B["2 设备状态"]
    B --> C["3 反序列化<br/>Jackson 限深"]
    C --> D["4 结构校验<br/>batchId/条数/deviceId一致"]
    D --> E["5 批指纹 + batch 抢占"]
    E --> F["6 逐条字段校验"]
    F --> G["7 批内去重"]
    G --> H["8 敏感二次拦截"]
    H --> I["9 记录级去重预查"]
    I --> J["10 加密 + 批量落库"]
    J --> K["11 回写 batch 结果"]
    K --> L["12 202 + 计数"]
```

| 步骤 | 关键判断 | 失败返回 |
|---|---|---|
| 1 设备标识 | `DeviceIdHeaderFilter` 已校验 `X-Device-Id` 格式并写入 MDC；**不校验 token** | 400 `INVALID_PAYLOAD`（由 filter 直接写 body） |
| 2 设备状态 | 设备存在且 `status == ACTIVE`（Caffeine 10s 缓存，未命中查 `rx_device`） | 403 `DEVICE_NOT_REGISTERED` / `DEVICE_DISABLED` |
| 3 反序列化 | 嵌套 ≤8、单串 ≤32KB、严格未知字段 | 400 `INVALID_PAYLOAD` / `SCHEMA_UNSUPPORTED` |
| 4 结构校验 | `batchId` UUIDv4 格式；`events` 1–50；批内 `deviceId` 全一致且 == 头 | 400 `INVALID_PAYLOAD` |
| 5 批指纹 | `sha256(join(sorted(eventIds), ","))` 取 64 位 hex | 409 `IDEMPOTENCY_CONFLICT` |
| 6 逐条校验 | 必填、长度、枚举、时间格式、单条序列化 ≤32KB | 逐条 `INVALID_FIELD` |
| 7 批内去重 | `HashSet<eventId>` | 后者 `DUPLICATE_IN_BATCH` |
| 8 敏感拦截 | DFA 命中 → 拒收；`sensitive=true` 且未命中 → 标记隔离 | `SENSITIVE_REJECTED` |
| 9 去重预查 | `WHERE event_id IN (...)` | 计入 `duplicates` |
| 10 落库 | 加密 → 批量 insert，单事务 | 整批 `503 retryable` |
| 11 回写 | `UPDATE rx_batch SET status=DONE, result_json=?` | 与 10 同事务 |
| 12 应答 | 组装计数，断言恒等式 | — |

**步骤 10 的事务边界**

```text
BEGIN
  INSERT INTO rx_batch (batch_id, device_id, fingerprint, status, request_id, created_at, expire_at)
  INSERT INTO rx_event (...) VALUES (...),(...),...   -- 仅新事件，≤50 行
  UPDATE rx_batch SET status=1, accepted=?, duplicates=?, rejected_cnt=?, result_json=? WHERE batch_id=?
COMMIT
```

- 只做**一次** DB 往返（`rewriteBatchedStatements=true` 时驱动会合并为一条多值 INSERT）。
- 事务内不做任何外呼、不做规则计算、不写审计表。
- 事务超时显式设置 `@Transactional(timeout = 3)`，防止慢 SQL 长时间持锁。

**批内乱序（G-06）**：不拒绝，只打 `WARN` 并计数 `rx.ingest.seq.disorder`。理由：客户端补传与网络乱序都会造成 `seq` 非单调，强校验等于用可用性换一个非必要约束。

**过期判定（G-07）**：以 `capturedAt` 为基准，`now - capturedAt > ttlDays` 判过期，额外容忍 10min 时钟偏移；命中返回逐条 `EVENT_EXPIRED`，不整批 400。

### 5.3 事件写入与去重的并发语义

- 同一 `deviceId` 的并发批次：客户端「单飞上传」（§4.6）保证同一设备同时只有 1 个请求在途，因此**设备内并发冲突概率极低**；跨设备不存在共享 `eventId`。
- 唯一键兜底：即便预查未命中，插入仍可能因并发撞上 `DuplicateKeyException`。捕获后按 `eventIds` 重查已存在集合，重新计算 `accepted/duplicates` 后提交，**不整批失败**。
- 若重查仍无法收敛（理论上不会发生）→ 整批 `503 retryable`，交由客户端重试，保持「不丢不重」。

### 5.4 配置发布与条件请求 `GET /v1/config`

```mermaid
flowchart LR
    A["发布请求（管理端）"] --> B["校验配置 JSON Schema"]
    B --> C["version = current + 1"]
    C --> D["INSERT rx_config_version（不可变）"]
    D --> E["写 Redis rx:cfg:current"]
    E --> F["RTopic 广播 config-changed"]
    F --> G["各实例清本地缓存并重建敏感规则"]
```

- `ETag` 取值 `"v{version}"`；`If-None-Match` 命中 → `304` 无 body、无 `serverTime`（HTTP 规范允许，客户端按本地时间处理）。
- 同一 `version` 内容不可变：任何修改必须递增版本。DB 层用 `version BIGINT AUTO_INCREMENT` + 只允许 INSERT，**不提供 UPDATE 语句**。
- 本地缓存 Caffeine `expireAfterWrite=5s`：即使广播丢失，5s 内也会自然收敛，远优于「≤1 个拉取周期（12h）」的要求。
- 紧急开关独立于版本：Redis `rx:cfg:killswitch` = `{enabled:false, deviceBlacklist:[...]}`，`ConfigService` 每次读配置时先判该键（本地缓存 1s），用于「全量关闭采集」的秒级生效。

### 5.5 心跳 `POST /v1/device/heartbeat`

- 校验：数值字段非负、`queueDepth ≤ 5000`、`oldestPendingAgeMs ≤ 6h`，超阈值**不拒绝**，只打 `WARN` + 计数 `rx.heartbeat.anomaly{type}`（这是客户端健康状况信号，拒收等于掩盖问题）。
- 频控：`SET rx:hb:{deviceId} 1 EX 300 NX`；已存在 → 直接 `204` + `rx.heartbeat.suppressed` 计数。
- 聚合：`INSERT INTO rx_heartbeat_daily ... ON DUPLICATE KEY UPDATE`，主键 `(device_id, stat_date)`。该表按天 1 行/设备，写入量 = 设备数 × 1，无热点问题。
- 拒绝任何正文类字段：DTO 采用严格模式（未知字段即 400），从协议层杜绝隐私数据混入。

### 5.6 诊断样本 `POST /v1/diagnostics/samples`

- `extrasKeys` 白名单：`android.*` 前缀 + 已知模板键集合（随配置下发）；命中白名单之外的 key → **丢弃该样本**（不整批失败），计入 `rx.diag.dropped`。
- 出现 `title`/`text`/`messages` 任一字段 → 400 `INVALID_PAYLOAD`（协议违规，说明客户端版本错误，需要显式暴露）。
- 返回 `202` 且不返回 `rejected` 数组（契约 §7）。

### 5.7 留存清理与删除 `RxRetentionJob`

| 项 | 设计 |
|---|---|
| 调度 | callfans-job（XXL-Job），每日 03:00，`分片广播`，按 `deviceId` 哈希取模分片 |
| 策略 | 分批 `DELETE ... WHERE captured_at < ? LIMIT 5000`，批间 sleep 50ms，单次运行上限 200 批（防拖垮 DB） |
| 监控 | `rx.cleanup.deleted`、`rx.cleanup.lag_days`（最早未清理日期距今），`lag > 1` 告警 |
| 表膨胀 | 清理后由运维周任务 `OPTIMIZE TABLE`（一期手动），二期改分区 DROP 后不再需要 |
| 删除请求 | `POST /v1/device/delete`（需新增，G-10）：写 `rx_deletion_task`（异步），24h 内完成，完成后写 `rx_audit_log` 并返回可审计凭据（任务号 + 完成时间 + 影响行数） |
| 幂等 | 清理任务本身幂等（按时间条件删除），重复执行无副作用 |

### 5.8 异常与错误码映射（契约对齐）

| 场景 | HTTP | `code` | `retryable` |
|---|---|---|---|
| 请求体不可解析 / 缺公共头 / 头体 deviceId 不一致 | 400 | `INVALID_PAYLOAD` | false |
| `schemaVersion` 不在支持矩阵 | 400 | `SCHEMA_UNSUPPORTED` | false |
| 设备从未注册 | 403 | `DEVICE_NOT_REGISTERED`（**待补契约 G-N06**） | false |
| 设备被禁用 | 403 | `DEVICE_DISABLED` | false |
| `batchId` 同键异指纹 | 409 | `IDEMPOTENCY_CONFLICT` | false |
| 整批 >256KB / 解压 >1MB / 压缩比 >50 | 413 | `BATCH_TOO_LARGE` | false |
| 触发限流 | 429 | `RATE_LIMITED` | true |
| DB / Redis 不可用 | 503 | `SERVICE_UNAVAILABLE` | true |

> **v0.2 说明**：`401 TOKEN_INVALID`、`401 TOKEN_EXPIRED`、`403 TOKEN_DEVICE_MISMATCH` 三个错误码**本期不产生**（服务端不读 `Authorization`）。客户端若收到 401/403 以外的鉴权类响应，应视为网关层问题。错误码定义保留在契约中，供二期启用 token 校验后复用。

**实现约束**：`DeviceIdHeaderFilter` 与 `GzipLimitFilter` 中的错误**不能抛异常**——它们位于 `@RestControllerAdvice` 之外，必须用 `ObjectMapper` 直接写响应（`Content-Type: application/json;charset=UTF-8`，显式 `flushBuffer`）。这是编码阶段最容易踩的坑。

---

## 6. 数据模型设计

### 6.1 表清单

| 表 | 主键 | 预估行数（1 万设备 / 10 万设备） | 留存 |
|---|---|---|---|
| `rx_device` | `id` + `uk_device_id` | 1 万 / 10 万 | 永久 |
| `rx_device_token` | `id` + `uk_token_hash` | 2–3 万 / 20–30 万 | 过期后 30 天清理（**v0.2：只签发不校验，表保留作二期启用**） |
| `rx_event` | `id` + `uk_event_id` | 2100 万 / 2.1 亿 | 7 天 + 1 天缓冲 |
| `rx_batch` | `batch_id` | 42 万 / 420 万 | 8 天 |
| `rx_config_version` | `version` | 数百 | 永久（只增） |
| `rx_heartbeat_daily` | `(device_id, stat_date)` | 90 万 / 900 万 | 90 天 |
| `rx_diag_sample` | `sample_id` | 少量 | 7 天 |
| `rx_audit_log` | `id` | 万级（仅状态变更） | 180 天 |
| `rx_deletion_task` | `task_id` | 极少量 | 永久（合规凭据） |

### 6.2 关键 DDL（一期）

```sql
-- 设备
CREATE TABLE rx_device (
  id             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  device_id      CHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '32位小写hex',
  android_sdk    SMALLINT UNSIGNED NOT NULL DEFAULT 0,
  client_version VARCHAR(32)  NOT NULL DEFAULT '',
  schema_version VARCHAR(16)  NOT NULL DEFAULT '',
  status         TINYINT      NOT NULL DEFAULT 1 COMMENT '1=ACTIVE 2=DISABLED',
  disable_reason VARCHAR(64)  DEFAULT NULL,
  first_seen_at  DATETIME(3)  NOT NULL,
  last_seen_at   DATETIME(3)  NOT NULL,
  created_at     DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at     DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_device_id (device_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Token（只存 hash）
CREATE TABLE rx_device_token (
  id         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  token_hash BINARY(32)      NOT NULL,
  device_id  CHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  issued_at  DATETIME(3)     NOT NULL,
  expire_at  DATETIME(3)     NOT NULL,
  grace_until DATETIME(3)    DEFAULT NULL COMMENT '旧 token 宽限截止',
  revoked_at DATETIME(3)     DEFAULT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_token_hash (token_hash),
  KEY idx_device (device_id, expire_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 事件（一期不分区）
CREATE TABLE rx_event (
  id           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  event_id     BINARY(32)     NOT NULL COMMENT '客户端 eventId 的 UNHEX',
  device_id    CHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  package_name VARCHAR(128)   NOT NULL,
  app_category VARCHAR(32)    NOT NULL DEFAULT 'UNKNOWN',
  post_time    DATETIME(3)    NOT NULL,
  captured_at  DATETIME(3)    NOT NULL,
  seq          BIGINT         NOT NULL DEFAULT 0,
  body_quality TINYINT        NOT NULL DEFAULT 0 COMMENT '0=NONE 1=PARTIAL 2=FULL',
  sensitive    TINYINT        NOT NULL DEFAULT 0,
  title_enc    VARBINARY(2048)  DEFAULT NULL,
  text_enc     VARBINARY(8192)  DEFAULT NULL,
  big_text_enc VARBINARY(16384) DEFAULT NULL,
  messages_enc VARBINARY(32768) DEFAULT NULL,
  meta         JSON           DEFAULT NULL COMMENT '非正文元数据',
  received_at  DATETIME(3)    NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_event_id (event_id),
  KEY idx_dev_captured (device_id, captured_at),
  KEY idx_captured (captured_at),
  KEY idx_pkg_captured (package_name, captured_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
```

设计说明（每条都对应一个上游约束）：

1. `device_id` 用 `CHAR(32) CHARACTER SET ascii COLLATE ascii_bin`：utf8mb4 下 `CHAR(32)` 占 128 字节，ascii 只占 32 字节，2100 万行的二级索引可省约 2GB。
2. `event_id` 存 `BINARY(32)` 而非 64 字符 hex：10 万档可省约 3–4 倍索引空间（上游 §4 要点 1）。
3. `(device_id, seq)` **不加唯一约束**（上游 §4 要点 2，P0 级风险：客户端 seq 异常会导致正常事件被拒）。
4. `idx_captured` 服务于清理任务；`idx_pkg_captured` 服务于「按 App 类别抽样审计」。
5. 正文四列拆开存（上游 §4 要点 4），便于未来按类别做差异化访问控制与脱敏展示。

```sql
-- 批次幂等
CREATE TABLE rx_batch (
  batch_id     CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  device_id    CHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  fingerprint  CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  status       TINYINT      NOT NULL DEFAULT 0 COMMENT '0=PROCESSING 1=DONE',
  accepted     INT          NOT NULL DEFAULT 0,
  duplicates   INT          NOT NULL DEFAULT 0,
  rejected_cnt INT          NOT NULL DEFAULT 0,
  result_json  JSON         DEFAULT NULL,
  request_id   VARCHAR(64)  DEFAULT NULL,
  created_at   DATETIME(3)  NOT NULL,
  expire_at    DATETIME(3)  NOT NULL,
  PRIMARY KEY (batch_id),
  KEY idx_expire (expire_at),
  KEY idx_device_created (device_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
```

其余表（`rx_config_version`、`rx_heartbeat_daily`、`rx_diag_sample`、`rx_audit_log`、`rx_deletion_task`）结构见编码阶段的 `V1__rx_schema.sql`，字段与需求分析 §4 一致，此处不重复。

### 6.3 存储演进（与 RQ-01 强绑定）

| 档位 | `rx_event` 形态 | 去重实现 | 清理方式 | 单表规模 |
|---|---|---|---|---|
| **1 万（一期）** | 不分区 + `uk_event_id` | `IN` 预查 + 唯一键兜底 | 分批 DELETE | 2100 万行 / ≈31GB |
| 10 万（二期） | `PARTITION BY RANGE (TO_DAYS(captured_at))` 按天，保留 8 个分区 | 独立去重表 `rx_event_dedup(event_id BINARY(32) PK, expire_at)`，先写去重表再写主表 | `ALTER TABLE ... DROP PARTITION`（秒级） | 2.1 亿行 / ≈315GB |
| 100 万（三期） | 按 `device_id` 哈希分 16 库 64 表 | Redis `SADD` Pipeline 前移 + Bloom 过滤 + DB 兜底 | 分片内 DROP PARTITION + 冷数据转对象存储 | 3 亿行/天 |

**为什么二期必须引入去重表**：MySQL 分区表的**每一个唯一索引都必须包含分区键**。按 `captured_at` 分区后，`event_id` 无法再作为全局唯一键。两种解法——(a) 独立去重表；(b) 按 `event_id` 哈希分区（可保留唯一键，但按时间删除需扫全部分区）。本设计选 (a)，因为「按时间删除」是每天都要做的事，而「按 eventId 查询」是低频排障。

**替换成本评估**：二期改造只涉及 `RxEventMapper`（新增去重表读写）与 DDL，Service 层计数逻辑不变——这是选型 3 中「`IN` 预查」方案的额外收益：它在两种存储形态下语义一致。

---

## 7. 性能与容量

### 7.1 200ms 预算分解（单批 50 条）

| 环节 | 预算 | 依据 |
|---|---|---|
| TLS 终止 + 网关转发 | 15ms | 同机房 SLB |
| 过滤器链（MDC + 体积 + gzip 解压 256KB） | 5ms | 解压吞吐约 200MB/s |
| 设备标识解析（头格式校验，无 IO） | 0.1ms | v0.2：不校验 token |
| Jackson 反序列化 50 × 1.5KB | 8ms | ≈9MB/s 保守估计 |
| `batchId` 快路径 SELECT | 2ms | 主键点查 |
| 逐条字段校验 + 批内去重 | 3ms | 纯内存 |
| DFA 敏感匹配 75KB | 3ms | O(n) |
| 去重预查 `IN (50)` | 2ms | 覆盖索引 |
| AES-GCM 加密（150 次） | 2ms | AES-NI |
| 批量 INSERT 50 行（`rewriteBatchedStatements`） | 8ms | 一次往返 |
| `UPDATE rx_batch` | 2ms | 主键更新 |
| COMMIT（`sync_binlog=1`） | 3ms | 同机房 SSD |
| 响应序列化 | 1ms | ≤6KB |
| **合计** | **≈54ms** | 相对 200ms 有 **3.7× 余量** |

结论：**单批 50 条的同步链路在 1 万–10 万档完全可行**，无需异步化。真正的风险不在均值而在尾巴（DB 慢查询、锁等待、Full GC），对应 §9 的监控项。

### 7.2 容量与实例数

| 规模 | 峰值 QPS | 峰值批次/s | 单实例承载（保守 400 QPS） | 建议实例数 |
|---|---|---|---|---|
| 1 万设备 | 104 | 2.1 | 400 | 2（含容灾） |
| 10 万设备 | 1042 | 20.8 | 400 | 4（3 跑 1 备） |
| 100 万设备 | 10417 | 208 | 400 | 30+（须先做三期改造） |

### 7.3 连接池与线程池

| 资源 | 配置 | 说明 |
|---|---|---|
| Tomcat `max-threads` | 200 | 峰值并发 ≈ QPS × 单请求占用（1042 × 0.05s ≈ 52），余量充足 |
| Tomcat `accept-count` | 200 | 超出直接拒绝，避免雪崩 |
| Tomcat `connection-timeout` | 5s | 防慢速 body 攻击（Slowloris） |
| `rx` Druid 池 `max-active` | 30 | 与 `callfans-standard`（20）、`gy_gateway`（20）**物理隔离** |
| `rx` Druid `initial-size` | 5 | 预热点 |
| `rx` Druid `max-wait` | 1000ms | 拿不到连接快速失败，返回 503 retryable |
| `ingest-async-` 线程池 | 4/16/queue 2000，`CallerRunsPolicy` | 仅承载审计、指标、规则刷新，不承载主链路 |

> 不复用 [ThreadPoolConfig.java](file:///d:/workspace-open/callfans-standard/framework/src/main/java/cn/callfans/framework/config/ThreadPoolConfig.java) 中已有的池：现有池全部共享且大量使用 `CallerRunsPolicy`，受理链路的任务一旦排到队尾会直接阻塞 Tomcat 线程，进而拖垮整站。**故障域隔离优先于复用**。

### 7.4 JDBC URL 参数（易漏，直接影响 p95）

```text
jdbc:mysql://172.25.1.217:3306/callfans-standard
  ?useUnicode=true
  &characterEncoding=utf8
  &useSSL=false
  &serverTimezone=Asia/Shanghai
  &rewriteBatchedStatements=true      -- 批量 INSERT 合并为单条多值，必开
  &cachePrepStmts=true
  &prepStmtCacheSize=500
  &prepStmtCacheSqlLimit=2048
  &useServerPrepStmts=true
  &allowMultiQueries=false
```

### 7.5 压测方案

| 场景 | 期望 |
|---|---|
| 稳态 100 QPS × 30min | p95 ≤ 120ms，无错误 |
| 峰值 1000 QPS × 10min | p95 ≤ 200ms，5xx = 0 |
| gzip bomb（1KB 解压 100MB） | 413，内存增长 <50MB，不影响并发请求 |
| 深嵌套 JSON（深度 200） | 400，解析器直接拒绝 |
| 50 条 × 32KB 正文 | 413 `BATCH_TOO_LARGE` |
| 同批次重放 1000 次 | 全部返回首次结果，DB 行数不增 |
| 同 `batchId` 异内容 | 409 |
| DB 主从切换 | 已 `202` 数据 0 丢失，客户端重试成功 |
| Redis 宕机 | 限流降级为「放行 + 告警」，心跳频控降级为「全收」，主链路可用（v0.2：无 token 鉴权，不涉及鉴权降级） |

---

## 8. 高可用与容灾

| 组件 | 方案 | 故障表现 | 降级策略 |
|---|---|---|---|
| 应用 | 多实例 + SLB 健康检查 `/actuator/health` | 单实例挂 → 流量摘除 | 滚动发布，`maxUnavailable=0` |
| MySQL | 主从 + 半同步（或云 RDS 高可用） | 主库挂 → 30s 内切换 | 切换期间返回 503 retryable |
| Redis | 主从 + 哨兵 | 缓存不可用 | ① 设备状态缓存降级为直查 `rx_device`（单实例 50 QPS 本地 `Semaphore` 保护 DB）；② 限流降级为「放行 + 告警」；③ 心跳频控降级为「全收」 |
| 配置 | DB 为真相源，Redis 为缓存 | Redis 挂 | 读 DB + 本地缓存兜底 |
| 发布 | 先扩容新版本 → 摘流量 → 发布 → 灰度 10% → 全量 | 新版本异常 | 秒级回滚（jar 回滚即可） |

**「已 202 不丢」的保证机制**：`202` 在 `COMMIT` 成功之后才发出（流程图步骤 12 在 11 之后）。因此只要客户端收到 202，数据必然已落盘。若进程在 COMMIT 后、应答前崩溃，客户端收不到 202 → 用同 `batchId` 重试 → 幂等命中重放，不重复写入。

**多实例下的幂等一致性**：`rx_batch` 的唯一键在 DB 层，跨实例天然有效，不依赖本地内存。

---

## 9. 可观测性

### 9.1 日志规范（按「日志全量打印」偏好设计，但正文强制脱敏）

| 项 | 规定 |
|---|---|
| logger 名 | `cn.callfans.ingest`（独立 appender，便于单独采集与限流） |
| MDC 字段 | `requestId`、`deviceId`（前 8 位）、`clientIp`、`batchId`、`eventCnt`、`configVersion` |
| 必打日志点 | 请求进入、`X-Device-Id` 格式校验结果、设备状态校验结果、批次幂等判定、每一条 `rejected`、落库耗时、响应码与耗时 |
| 禁止打印 | `Authorization` 头内容（本期虽不校验，仍一律不落日志）、token 明文、token hash 全量、`title`/`text`/`bigText`/`messages` 的任何内容 |
| 脱敏规则 | `eventId` 只打前 8 位；`packageName` 全打（非敏感）；正文打 `[len=1234, sha256=ab12cd34]` |
| 级别 | INFO：请求摘要 + 拒绝原因；DEBUG：逐条事件元数据（不含正文）；WARN：乱序、心跳异常、规则重建失败；ERROR：DB/Redis 异常、恒等式断言失败 |
| 禁止 | `System.out.println`、字符串拼接（用占位符）、在循环内逐条打 INFO 日志 |

示例（INFO，单请求一行）：

```text
2026-10-27 10:12:33.451 INFO  [cn.callfans.ingest] [rid=9f3c1a2b][dev=3c9d1a7f] path=/v1/notify/events batchId=7b2e...c41 events=50 accepted=47 duplicates=2 rejected=1 cfg=1207 dbCost=9ms totalCost=46ms code=202
2026-10-27 10:12:33.451 INFO  [cn.callfans.ingest] [rid=9f3c1a2b][dev=3c9d1a7f] rejected eventId=ab12cd34 reason=INVALID_FIELD field=title.length=513 retryable=false
```

### 9.2 指标（Micrometer，标签基数受控）

| 指标 | 类型 | 标签 | 告警阈值 |
|---|---|---|---|
| `rx_ingest_requests_total` | Counter | `endpoint`、`code` | 5xx 率 >0.1% 持续 5min |
| `rx_ingest_latency_seconds` | Timer | `endpoint` | p95 >200ms 持续 5min |
| `rx_ingest_events_total` | Counter | `result=accepted/duplicate/rejected`、`reason` | `INVALID_FIELD` 占比 >1% 立即告警 |
| `rx_ingest_duplicate_ratio` | Gauge | — | >0.1% |
| `rx_batch_replay_total` | Counter | — | 突增 10× |
| `rx_device_rejected_total` | Counter | `reason=NOT_REGISTERED/DISABLED/HEAD_INVALID` | 任一 reason 突增 10×（提示伪造或客户端异常） |
| `rx_ratelimit_hits_total` | Counter | `dim=device/ip/global` | 设备维度命中率 >5% |
| `rx_db_write_latency_seconds` | Timer | — | p95 >50ms |
| `rx_pool_active_ratio` | Gauge | `pool=rx` | >80% |
| `rx_cleanup_lag_days` | Gauge | — | >1 |
| `rx_config_current_version` | Gauge | — | 24h 无变化（发布异常）或异常突增 |
| `rx_heartbeat_anomaly_total` | Counter | `type` | 日环比 >20% |

**恒等式断言**：每次响应前 `assert accepted + duplicates + rejected.size() == events.size()`，失败时打 ERROR 并上报 `rx_ingest_invariant_violation_total`（该计数器**任何非零值都视为 P0 缺陷**）。

### 9.3 链路追踪

SkyWalking 已集成。在 `NotifyEventController` 入口手动埋点 tag：`deviceId`、`batchId`、`eventCnt`、`accepted`、`duplicates`。DB 慢 SQL（>100ms，`slow-sql-millis: 100`）自动上报。

---

## 10. 风险清单

| # | 风险 | 等级 | 触发条件 | 缓解措施 |
|---|---|---|---|---|
| R-01 | 规模档位未定（RQ-01），存储方案分叉 | **高** | 上线即 10 万设备 | 一期按 1 万实现，但 Mapper 层抽象「去重 + 写入」两个接口，二期替换不改 Service |
| R-02 | `XssFilter` 转义正文导致数据污染（C-04） | **高** | `xss.enabled=true` 且遗漏 `excludes` | 显式配置 + 自动化用例断言「含 `<script>` 的正文逐字节一致」 |
| R-03 | 全局异常 advice 抢先拦截，返回 `AjaxResult`（C-02） | **高** | 未设 `@Order` 或未限包 | 单测：构造 400/401/429/503 场景，断言 body 为 `RxResponse` 结构 |
| R-04 | 新 Security 链吞掉全站请求 | **高** | `securityMatcher` 写错或用 `anyRequest` | 单测覆盖「后台接口仍 401 逻辑不变」+「`/v1/**` 无 token 亦可访问」 |
| R-05 | `@MapperScan` 漏配导致启动失败（C-03） | 中 | — | 启动即失败，CI 首轮暴露 |
| R-06 | 去重计数依赖 affectedRows 导致 `duplicates` 失真 | **高** | 误用 `ON DUPLICATE KEY UPDATE` | 明确禁用该写法，Code Review 检查点 |
| R-07 | `batchId` 并发等待锁超时 | 中 | 客户端违反单飞约定 | 短自旋 + `202 retryable`，不返回 409 |
| R-08 | 去重窗口随 `ttlDays` 缩短而收窄 | **高** | 配置被调小 | 去重窗口取历史最大值，`ttlDays` 单独存 `rx_config_metric.ttlDaysMax`，只增不减 |
| R-09 | `eventId` 由客户端生成，恶意构造可致他人事件被判重 | 低 | 需先获知他人 eventId | 冲突时校验 owner `device_id`，不一致记 `EVENT_ID_CONFLICT` 并告警（建议补入契约） |
| R-10 | 单表膨胀导致清理窗口追不上写入 | 中 | 10 万档 | `rx_cleanup_lag_days` 告警 + 二期分区 |
| R-11 | 日志全量打印导致磁盘 IO 与敏感泄漏 | 中 | INFO 级别循环打印 | 请求级一行摘要；正文只打长度与哈希；日志采样开关 |
| R-12 | 慢速 body / gzip bomb 打满 Tomcat 线程 | 中 | 恶意请求 | `connection-timeout=5s` + 体积前置拒绝 + 解压限额流 |
| R-13 | DB 抖动直接传导为客户端超时 | 中 | 主从切换/慢 SQL | 事务超时 3s + 快速失败 503 retryable + 客户端 8s 总超时 |
| R-14 | 双 token 宽限使 `rx_device_token` 膨胀 | 低 | 频繁重注册 | `revoked_at` 过期 30 天清理；同设备活跃 token 上限 2 |
| R-15 | 加密密钥丢失导致数据不可读 | **高** | 密钥未备份 | 密钥托管到部署平台的 Secret，纳入备份与演练；版本字节支持轮换 |
| R-16 | 与后台业务共享 JVM，后台 Full GC 拖高 p95 | 中 | 后台大批量导出 | 一期接受并监控（`jvm_gc_pause` 与受理 p95 联动告警）；二期平移 M3 |
| R-17 | **免 token 后任意调用方可伪造上送**（v0.2 引入） | **高** | 知晓/枚举 32 位 deviceId；或先调 `register` 自行注册 | ① 注册表存在性 + `status=ACTIVE` 双重校验；② 设备/IP/全局三级限流（20/s、120/s、5000/s）；③ `register` 记录来源 IP 与 UA，单 IP 注册量突增告警；④ `rx:cfg:killswitch` 按 deviceId 黑名单秒级拒收；⑤ `rx_audit_log` + 请求日志保留 180 天；⑥ 二期开关 `rx.auth.token-verify-enabled=true` 即可恢复到 token 校验，无需改客户端 |

---

## 11. 演进路线

| 阶段 | 触发条件 | 关键动作 | 预计改动面 |
|---|---|---|---|
| **一期** | 立项 | M1 模块 + 单库 + 同步落库 + `IN` 预查去重 + 字段级加密 + 5 端点 + 清理 Job + 监控 | 新增模块，改 6 处现有文件 |
| **二期** | 设备 ≥10 万 或 `rx_event` >5000 万行 | ① 平移 M3 独立服务；② `rx_event` RANGE 分区 + `rx_event_dedup`；③ Redis `SADD` 去重前移；④ 引入 RocketMQ 下游分发（需先补齐 producer 范式） | Service 层不变，Mapper + 部署形态变 |
| **三期** | 设备 ≥100 万 | ① 按 `device_id` 分库分表；② 冷数据转对象存储（Parquet）；③ KMS 信封加密；④ JDK 21 + 虚拟线程（需评估） | 存储与路由层重构 |
| **持续** | — | 补齐契约缺口 G-01–G-17、收敛 RQ-01–RQ-10；OpenAPI 契约先行（contract-first） | 文档 |

**架构不变量（三期都不变）**：5 个端点路径与语义、`RxResponse` 结构、幂等三层模型、计数恒等式、`eventId` 作为最终去重键。

---

## 12. 待确认项对设计的影响

| RQ | 事项 | 本设计默认取值 | 若变更，需要改哪里 |
|---|---|---|---|
| RQ-01 | 规模档位 | 1 万起步，预留 10 万 | §6.3 存储形态、§7.2 实例数 |
| RQ-02 | 单设备日事件量 | 300 条 | §7 容量测算与清理窗口 |
| RQ-03 | token 策略 | **本期不校验 token**（`rx.auth.token-verify-enabled=false`）；`register` 仍签发，宽限期逻辑保留不生效 | 若二期开启：恢复 `DeviceTokenAuthFilter` 与 `grace_until` 判定，客户端无需改动 |
| RQ-04 | 去重窗口 | `max(历史 ttlDays, 7)`，单调不减 | 清理任务时间边界 |
| RQ-05 | 限流配额 | 设备 20 条/秒、突发 60 | `IngestProperties` 配置项 |
| RQ-06 | 敏感规则来源 | 随 `configVersion` 下发 | `SensitiveMatcher` 重建逻辑 |
| RQ-07 | 删除请求 SLA | 端点 + 24h 异步任务 | `RxRetentionJob` / `rx_deletion_task` |
| RQ-08 | 服务端留存 | 7 天 + 1 天缓冲 | 清理任务 |
| RQ-09 | 本期范围 | 只落库 + 内部查询，不做分发 | 一期不引入 MQ |
| RQ-10 | 统计口径 | 平台统一发布 | 指标定义与对账脚本 |

**需回写契约的新增项（本设计引入，需评审确认）**

| 编号 | 内容 |
|---|---|
| G-N01 | ~~新增错误码 `TOKEN_DEVICE_MISMATCH`（403）~~ **v0.2 作废**：本期不校验 token，该场景不产生 |
| G-N02 | 新增错误码 `SERVICE_UNAVAILABLE`（503，retryable=true），用于 DB/Redis 不可用 |
| G-N03 | 明确同 `batchId` 同指纹 + 并发冲突时返回 `202 retryable=true, retryAfterMs=100` |
| G-N04 | 心跳超频的行为定为「静默丢弃并返回 204」，不返回 429 |
| G-N05 | 建议新增 `EVENT_ID_CONFLICT` 拒绝原因，用于 `eventId` 已被其他设备占用 |
| G-N06 | 新增错误码 `DEVICE_NOT_REGISTERED`（403），用于设备未调用过 `register` 即上送；与 `DEVICE_DISABLED` 区分 |
| G-N07 | 明确「设备侧所有接口不要求 `Authorization` 头」，契约中 401/403 鉴权类响应标注为「预留，本期不产生」 |

---

## 13. 交付物与实施顺序（评审通过后启动）

| 步 | 交付 | 责任角色 |
|---|---|---|
| 1 | 契约冻结：G-01–G-17 + RQ-01–RQ-10 + G-N01–G-N07 签字，升 v0.2 | 产品 + 架构 |
| 2 | 模块骨架：`ingest/api`、`ingest/server`、pom 改造、包结构与空实现 | Role 2 |
| 3 | 基建改造：`IngestSecurityConfig`、`IngestExceptionHandler`、`rx` 数据源、`xss.excludes`、`@MapperScan` | Role 2 |
| 4 | 设备注册（token 仅签发）+ `DeviceIdHeaderFilter` + 设备状态校验（**无 token 鉴权**） | Role 2 |
| 5 | 上送主链路（幂等 + 去重 + 加密 + 计数 + 恒等式断言） | Role 2 |
| 6 | 配置 / 心跳 / 诊断三端点 | Role 2 |
| 7 | 清理 Job + 删除端点 + 监控指标 + 告警规则 | Role 2 |
| 8 | 单元测试 + 契约测试 + 压测（§7.5 全部场景） | Role 2 + QA |
| 9 | 代码审查（阿里规范 7 维度 + 本文风险清单逐条核对） | Role 3 |

**编码阶段必须遵守的四条红线**

1. 不复用 `R` / `AjaxResult` 响应体，不复用 `@RateLimiter`，不复用 `AESSupport`。
2. 主链路内禁止任何同步外呼、禁止循环内打 INFO 日志、禁止 `System.out`。
3. 每次响应前必须执行计数恒等式断言。
4. **`/v1/**` 不得出现任何 token 校验逻辑**：不解析 `Authorization`、不查 `rx_device_token`、不在无 token 时返回 401。`rx.auth.token-verify-enabled` 默认 `false`，开关为 `true` 时才允许挂 `DeviceTokenAuthFilter`。

---

## 14. 变更记录

| 版本 | 日期 | 变更内容 | 作者 | 状态 |
|---|---|---|---|---|
| v0.1 | 2026-10-27 | 初稿：15 项关键决策、三方案对比、模块与包结构、6 处工程改造点、8 项选型论证（含优势/劣势/适用场景）、8 条核心链路、数据模型与三期存储演进、200ms 预算分解、高可用与降级、日志与指标规范、16 项风险、演进路线、RQ 依赖与 5 项契约补充建议 | — | 草案，待评审 |
| v0.2 | 2026-10-27 | 按评审意见改为**设备侧接口全部免 token 校验**：D-02 重写、过滤器链去掉 `DeviceTokenAuthFilter`、M-03 明确 `permitAll` 且不注册 AuthenticationFilter、新增 `DeviceIdHeaderFilter`（仅格式校验）、`register` 保留签发但服务端不校验（开关 `rx.auth.token-verify-enabled`）、401/403 鉴权错误码标注为本期不产生、新增 `DEVICE_NOT_REGISTERED`（G-N06）与免鉴权声明（G-N07）、新增风险 R-17、日志/指标/压测/降级同步调整 | — | 草案，待评审 |

---

> **本阶段只输出设计，不输出业务代码。** 待本文评审通过、§12 的 RQ 与 §10 的契约补充项确认后，再按 Role 2（资深 Java 开发工程师）进入 Controller → Service → DAO → DTO 的分层编码，并按 Role 3（代码质量审查官）做上线前审查。

# REQ-001 APP 通知采集与上送 — HTTP 接口契约（草案）

## 文档信息

| 项目 | 内容 |
|---|---|
| 文档编号 | REQ-001-API |
| 版本 | v0.2 |
| 状态 | 草案（待平台评审，未冻结） |
| 创建日期 | 2026-10-27 |
| 适用项目 | Android 通知采集上送客户端 |
| 关联文档 | [可行性分析](./REQ-001-APP通知采集与上送-可行性分析.md)、[数据字典](./REQ-001-APP通知采集与上送-数据字典-v0.1.md)、[测试计划](./REQ-001-APP通知采集与上送-测试计划-v0.1.md) |

## 0. 定位与效力

1. 本文是**客户端与平台之间唯一的接口约定来源**；字段含义、长度、枚举以《数据字典》为准，本文只定义传输与交互语义。
2. 与《可行性分析》第 9 章冲突时，以本文为准，并同步回写可行性分析。
3. 标注「待确认」的条目是**建议默认值**，不得硬编码为不可变逻辑，必须由远程配置或编译期常量集中管理，评审通过后转为正式约定。
4. 本版只覆盖客户端需要的接口，不含平台内部接口、管理后台接口。
5. 配套产物：[openapi.yaml](../api/openapi.yaml) 为可执行契约（客户端模型生成、接口评审以此为准）；[mock/app.py](../mock/app.py) 为本地 Mock 实现，含 `/_mock/*` 故障注入控制面，用于 TC-25–TC-38 联调。

## 1. 通用约定

| 项目 | 约定 |
|---|---|
| 协议 | HTTPS，TLS 1.2+，优先 HTTP/2，支持连接复用 |
| 域名 | `https://notify.example.com`（占位，待确认） |
| 路径版本 | `/v1`，破坏性变更升 `/v2` |
| 编码 | UTF-8 JSON，`Content-Type: application/json`（配置接口可为 `application/json; charset=utf-8`） |
| 时间 | 毫秒时间戳，UTC epoch；不使用字符串时间 |
| 压缩 | 请求体 > 4KB 时使用 `Content-Encoding: gzip`；平台必须支持 gzip |
| 请求体上限 | 单请求 ≤ 256KB，超出返回 `413` |
| 超时 | 连接 3s / 读 5s / 写 5s / 总 8s |
| 重定向 | 不跟随，`3xx` 按失败处理并上报样本 |
| 缓存 | 业务接口不缓存；配置接口支持 `ETag` / `304` |
| 字符集 | JSON 必须为合法 UTF-8，禁止 BOM，禁止 `\u0000` |

### 1.1 公共请求头

| Header | 必填 | 说明 |
|---|---|---|
| `Authorization` | 否 | **v0.2：平台不校验 token**。客户端可继续携带 `Bearer <deviceToken>`，服务端一律忽略；缺失不影响任何接口 |
| `X-Device-Id` | 是 | **唯一的设备身份来源**，32 位小写 hex；必须与 body 中 `deviceId` 一致，否则 `400 INVALID_PAYLOAD` |
| `X-Schema-Version` | 是 | 事件协议版本，当前 `1` |
| `X-Client-Version` | 是 | 形如 `1.0.0(1)`，版本名 + 版本号 |
| `X-Request-Id` | 是 | 客户端生成 UUID，用于服务端排障 |
| `User-Agent` | 是 | `NotifyHub/<version> (Android <sdk>)` |

### 1.2 公共响应体

成功与失败统一结构，便于客户端统一处理：

```json
{
  "code": "OK",
  "message": "",
  "serverTime": 1761600000000,
  "retryable": false,
  "retryAfterMs": 0,
  "rejected": []
}
```

| 字段 | 类型 | 说明 |
|---|---|---|
| code | string | 业务码，见 4.5 |
| message | string | 可读说明，禁止包含用户正文 |
| serverTime | long | 服务端时间，用于时钟偏移检测 |
| retryable | bool | 该错误是否值得重试 |
| retryAfterMs | int | 建议下次重试间隔，`429` 时必填 |
| rejected | array | 逐条拒绝明细，仅事件上送返回 |

### 1.3 鉴权策略（v0.2 变更）

> **结论：设备侧全部接口（`/v1/**`）不校验 token，无 `Authorization` 亦放行。**

1. **身份识别**：只依赖 `X-Device-Id`。服务端做三步校验：① 32 位小写 hex 格式；② 该设备已调用过 `register` 且状态为 `ACTIVE`；③ 请求头与 body 的 `deviceId` 一致。
2. **token 现状**：`register` 仍返回 `deviceToken`（字段与有效期不变，客户端协议无需改动），但服务端**不读取、不校验、不因 token 失效返回 401**。客户端收到 `401` 时按网关/代理层异常处理，不必重新注册。
3. **未注册设备**：返回 `403 DEVICE_NOT_REGISTERED`，客户端先调用 `register` 再重发原批次。
4. **被禁用设备**：返回 `403 DEVICE_DISABLED`，停止上送并告警。
5. **补偿性防护**：平台侧实施设备/IP/全局三级限流 + `deviceId` 黑名单 + 全量请求审计。客户端应保证 `deviceId` 为随机生成、不可被规律推导。
6. **二期预留**：平台可通过开关恢复 token 校验，届时复用现有 `Authorization` 头与 401 语义，客户端无需升级。

## 2. 端点总览

| 方法 | 路径 | 用途 | 鉴权（v0.2） | 幂等 | 重试 |
|---|---|---|---|---|---|
| POST | `/v1/device/register` | 注册设备、换取 token（token 仅兼容保留） | 否 | 按 `deviceId` | 是 |
| POST | `/v1/notify/events` | 通知事件微批上送 | 否 | `batchId` + `eventId` | 是 |
| GET | `/v1/config` | 下发过滤/脱敏/分类/上送参数 | 否 | 天然幂等 | 是 |
| POST | `/v1/device/heartbeat` | 运行状态与授权存活上报 | 否 | 覆盖写 | 是 |
| POST | `/v1/diagnostics/samples` | 脱敏异常样本上报 | 否 | 按 `sampleId` | 否 |

## 3. 设备注册

用于登记设备并返回 `deviceToken`。**v0.2 起 token 仅签发、不校验**，注册的真正作用是让平台建立 `deviceId` 档案，从而允许后续上送；未注册的设备上送会被 `403 DEVICE_NOT_REGISTERED` 拒绝。

### 3.1 请求

```http
POST /v1/device/register
Content-Type: application/json
```

```json
{
  "deviceId": "5f2c1d9a8b7e4c3fa1b2c3d4e5f60718",
  "clientVersion": "1.0.0(1)",
  "schemaVersion": 1,
  "androidSdk": 34
}
```

| 字段 | 必填 | 说明 |
|---|---|---|
| deviceId | 是 | 客户端首次启动生成并持久化，32 位小写 hex（UUIDv4 去连字符） |
| clientVersion | 是 | 版本名(版本号) |
| schemaVersion | 是 | 事件协议版本 |
| androidSdk | 是 | 仅用于兼容性统计，不采集机型/IMEI 等设备标识 |

### 3.2 响应 `200`

```json
{
  "code": "OK",
  "deviceToken": "eyJhbGciOi...",
  "expiresIn": 7776000,
  "serverTime": 1761600000000,
  "configVersion": 42
}
```

- `expiresIn` 单位秒，建议 90 天（待确认）。**该值仅用于客户端自管理，服务端不据此拒绝请求。**
- 客户端可将 token 存入 Keystore 加密存储并携带，但**不必因 token 到期而重新注册**；`401` 在本期不会由平台产生。
- 同一 `deviceId` 重复注册视为刷新，旧 token 宽限期逻辑服务端保留但不生效（待确认）。

### 3.3 失败处理

| 场景 | 处理 |
|---|---|
| 网络失败 / 5xx | 指数退避重试，退避期间事件继续入队 |
| 400 | 丢弃本次注册参数并上报样本；不阻塞采集 |
| 403 `DEVICE_DISABLED` | 设备被平台禁用：停止上送，状态页告警，不自动重试 |

## 4. 通知事件上送

### 4.1 请求

```http
POST /v1/notify/events
X-Device-Id: 5f2c1d9a8b7e4c3fa1b2c3d4e5f60718
X-Schema-Version: 1
Content-Encoding: gzip
Content-Type: application/json
```

> v0.2：不再要求 `Authorization`；即使携带也不会被校验。

```json
{
  "batchId": "b1f0c2de-3a4b-4c5d-8e9f-0a1b2c3d4e5f",
  "schemaVersion": 1,
  "deviceId": "5f2c1d9a8b7e4c3fa1b2c3d4e5f60718",
  "events": []
}
```

| 字段 | 必填 | 说明 |
|---|---|---|
| batchId | 是 | 客户端生成的 UUID，**网络重试必须复用同一 batchId** |
| schemaVersion | 是 | 事件协议版本 |
| deviceId | 是 | 与请求头一致 |
| events | 是 | 1–50 条，按 `seq` 升序，不得跨设备混批 |

单条事件结构与字段约束见《数据字典》第 3、4 章。

### 4.2 单条事件示例

```json
{
  "eventId": "9d1c0f8b6a5e4d3c2b1a0f9e8d7c6b5a4f3e2d1c0b9a8f7e6d5c4b3a29180f7e",
  "deviceId": "5f2c1d9a8b7e4c3fa1b2c3d4e5f60718",
  "packageName": "com.example.chat",
  "appName": "示例聊天",
  "appCategory": "im",
  "appCategorySource": "SERVER",
  "notificationKey": "0|com.example.chat|42|chat|10086",
  "channelId": "messages",
  "title": "张三",
  "text": "晚上一起吃饭吗？",
  "bigText": null,
  "conversationTitle": "产品群",
  "messages": [
    {
      "messageKey": "3c1f...e09a",
      "sender": "张三",
      "text": "晚上一起吃饭吗？",
      "timestamp": 1761599998000
    }
  ],
  "bodyQuality": "FULL",
  "source": "NLS",
  "postTime": 1761599999000,
  "capturedAt": 1761600000050,
  "seq": 10241,
  "isGroupSummary": false,
  "isOngoing": false,
  "sensitive": false,
  "networkType": "WIFI",
  "clientVersion": "1.0.0(1)",
  "schemaVersion": 1
}
```

### 4.3 成功响应 `202`

```json
{
  "code": "OK",
  "accepted": 48,
  "duplicates": 1,
  "rejected": [
    { "eventId": "aa11...", "reason": "EVENT_EXPIRED", "retryable": false }
  ],
  "serverTime": 1761600001200,
  "configVersion": 42
}
```

- 恒等式：`accepted + duplicates + rejected.length == events.length`。
- 有 `rejected` 但整批可解析时仍返回 `202`；客户端按条处置，不得整批重试。
- `configVersion` 与服务端不同时，客户端应在本次上送完成后异步拉取配置。

### 4.4 逐条拒绝原因

| reason | 含义 | 客户端动作 |
|---|---|---|
| `INVALID_FIELD` | 字段非法（超长、类型错误） | 丢弃，样本上报 |
| `SCHEMA_UNSUPPORTED` | 该事件的 schemaVersion 不支持 | 丢弃并告警，暂停该类事件上送 |
| `EVENT_EXPIRED` | 超过平台接收时限 | 丢弃 |
| `SENSITIVE_REJECTED` | 命中平台敏感策略 | 丢弃，更新本地敏感规则（下次拉配置） |
| `DUPLICATE_IN_BATCH` | 批内 eventId 重复 | 丢弃 |
| `EVENT_ID_CONFLICT` | `eventId` 已被其他设备占用（v0.2 新增） | 丢弃并告警，重新生成 `eventId` 后重采 |

### 4.5 错误码与客户端动作

| HTTP | code | 含义 | retryable | 客户端动作 |
|---|---|---|---|---|
| 202 | `OK` | 已受理（可含逐条拒绝） | — | 按条更新状态 |
| 400 | `INVALID_PAYLOAD` | 请求体非法 / 缺 `X-Device-Id` / 头体 `deviceId` 不一致 | false | 拆分定位问题事件，丢弃坏数据并上报样本 |
| 400 | `SCHEMA_UNSUPPORTED` | 协议版本不支持 | false | 暂停上送并告警，等待配置/升级 |
| 401 | `TOKEN_INVALID` / `TOKEN_EXPIRED` | **预留，v0.2 平台不产生** | true（先重注册） | 收到时视为网关异常，重注册 1 次；仍失败则暂停 + 告警 |
| 403 | `DEVICE_NOT_REGISTERED` | 设备从未注册（v0.2 新增） | true（先重注册） | 调用 `register` 后重发原 `batchId` |
| 403 | `DEVICE_DISABLED` | 设备被禁用 | false | 停止上送，状态页告警 |
| 404 | `NOT_FOUND` | 端点错误 | false | 停止重试并告警（版本不匹配） |
| 409 | `IDEMPOTENCY_CONFLICT` | 同 `batchId` 内容不一致 | false | 换新 `batchId` 重发该批 |
| 413 | `BATCH_TOO_LARGE` | 超批量或超体积 | false | 拆半重发，单条仍超限则丢弃 |
| 429 | `RATE_LIMITED` | 平台限流 | true | 按 `Retry-After` / `retryAfterMs` 退避 |
| 500/502/504 | `INTERNAL_ERROR` 等 | 平台故障 | true | 指数退避重试 |
| 503 | `SERVICE_UNAVAILABLE` | 平台依赖（DB/Redis）不可用 | true | 指数退避重试 |
| 超时 | — | 无响应 | true | 同 `batchId` 重试 |

> 计数恒等式不因错误码变化：只要返回 `202`，`accepted + duplicates + rejected.length == events.length` 必须成立。

### 4.6 微批与限流

| 项目 | 默认值 | 可配 |
|---|---|---|
| 聚合窗口 | 300ms（范围 200–500ms） | 是 |
| 单批条数 | 50 | 是（上限 50） |
| 单批体积 | 256KB | 是 |
| 触发 flush | 达到 50 条 / 窗口到期 / 命中 `urgentPackages` 单条高优 | 是 |
| 客户端令牌桶 | 容量 100，速率 20 条/秒 | 是 |
| 并发上传 | 单飞，同一时刻只允许一个批次在途 | 否 |

- `urgentPackages` 由配置下发，命中时立即 flush（仍受单批上限约束）。
- 队列积压超过高水位（默认 5000 条）时切换为定时批量模式（每 10s 一批），优先发送最新数据并丢弃过期数据。
- 单飞保证顺序；失败批次重试期间不发送后续批次。

### 4.7 重试与退避

```text
delay(n) = min(500ms × 2^n, 60s) × (1 + random(-0.2, +0.2))
n = 0,1,2,3,4,5；最多重试 6 次（共 7 次尝试）
```

| 情况 | 策略 |
|---|---|
| 网络不可用 | 不重试，转 WorkManager 网络约束任务，恢复后按 `seq` 补传 |
| 5xx / 超时 / 429 | 按上式退避，`429` 优先遵循服务端 `retryAfterMs` |
| 401（预留，本期不产生） | 若出现按网关异常处理，重注册后重试 1 次，不进入指数退避 |
| 403 `DEVICE_NOT_REGISTERED` | 先 `register` 成功，再以同 `batchId` 重试 1 次；仍失败则暂停并告警 |
| 403 `DEVICE_DISABLED` / 404 | 不重试，暂停队列并告警 |
| 400 / 413 | 不重试原批次，按 4.5 降级处理 |
| 重试耗尽 | 记录 `UPLOAD_RETRY_EXHAUSTED`，保留至 TTL，状态页展示积压 |

### 4.8 顺序、TTL 与过期

- 批次内按 `seq` 升序；跨批次按队列顺序发送。
- 平台接收时限（TTL）默认 7 天，客户端 `expireAt = capturedAt + ttlDays`，过期记录标记 `EXPIRED`，不再上送。
- 系统时间回拨不影响顺序：排序只依赖 `seq`，不依赖 `postTime`。

### 4.9 离线与弱网

- 离线时全部入队，保留 `networkType=OFFLINE` 的捕获现场。
- 恢复联网后先探测性发送 1 批，成功再进入正常微批，避免弱网下反复全量重试。
- 追平目标：断网 100 条、恢复后 ≤ 10min 追平（与验收指标一致）。

## 5. 配置下发

### 5.1 请求

```http
GET /v1/config?schemaVersion=1&clientVersion=1.0.0
X-Device-Id: 5f2c1d9a8b7e4c3fa1b2c3d4e5f60718
If-None-Match: "42"
```

- 触发时机：首次注册成功、应用启动、每 12h、收到 `4xx` 后、手动刷新。
- 支持 `304 Not Modified`，无 body。

### 5.2 响应 `200`

```json
{
  "configVersion": 42,
  "effectiveAt": 1761600000000,
  "collection": {
    "enabled": true,
    "grayPercent": 100,
    "excludedPackages": ["com.example.app"],
    "noisePackages": ["com.android.systemui"],
    "systemPackages": ["android", "com.android.settings"]
  },
  "upload": {
    "windowMs": 300,
    "batchSize": 50,
    "maxBatchBytes": 262144,
    "maxRetry": 6,
    "ttlDays": 7,
    "urgentPackages": ["com.example.im"]
  },
  "sensitive": {
    "keywords": ["验证码", "银行卡", "密码"],
    "regex": ["\\b\\d{6}\\b"],
    "categories": ["finance", "medical", "government"],
    "action": "DROP"
  },
  "categoryMap": {
    "com.example.chat": "im",
    "com.example.shop": "ecommerce"
  },
  "categoryDefault": "other",
  "diagnostics": {
    "sampleRate": 0.01,
    "enabled": true
  }
}
```

| 字段 | 说明 |
|---|---|
| collection.enabled | 全局采集开关，false 时停止监听入库（保留服务与授权状态） |
| collection.grayPercent | 灰度百分比，按 `deviceId` 哈希取模，0–100 |
| sensitive.action | `DROP`（默认，直接丢弃）或 `REDACT`（脱敏后上送），法务确认后启用 |
| upload.* | 覆盖 4.6 默认值，非法值忽略并保留本地值 |
| categoryMap | 包名→分类，优先于客户端 `ApplicationInfo.category` |
| diagnostics.sampleRate | 异常样本自动上报采样率，0 表示关闭 |

### 5.3 客户端处理

1. 校验 `configVersion` 单调递增；低于本地缓存则忽略。
2. 字段级校验，单字段非法只回退该字段，不整包丢弃。
3. 校验失败或拉取失败时继续使用本地缓存，状态页展示「配置版本 + 更新时间」。
4. 配置仅影响后续行为，不回改已入队记录。

## 6. 运行状态心跳

```http
POST /v1/device/heartbeat
X-Device-Id: 5f2c1d9a8b7e4c3fa1b2c3d4e5f60718
Content-Type: application/json
```

```json
{
  "deviceId": "5f2c1d9a8b7e4c3fa1b2c3d4e5f60718",
  "clientVersion": "1.0.0(1)",
  "nlsConnected": true,
  "permissionGranted": true,
  "batteryOptimizationIgnored": false,
  "queueDepth": 12,
  "oldestPendingAgeMs": 4200,
  "lastCaptureAt": 1761599999000,
  "lastUploadAt": 1761600001000,
  "captured24h": 1832,
  "bodyQuality24h": { "FULL": 1620, "PARTIAL": 190, "NONE": 22 },
  "networkType": "WIFI"
}
```

- 响应 `204 No Content`。
- 频率：每 6h 一次；状态变化（授权开启/关闭、服务连接/断开）时立即上报，最小间隔 5min。
- 用途：授权流失率、72h 存活率、正文完整率统计。**不包含任何通知正文**。

## 7. 诊断样本上报

仅在用户同意与配置开启时启用，用于定位解析失效与协议错误。

```http
POST /v1/diagnostics/samples
X-Device-Id: 5f2c1d9a8b7e4c3fa1b2c3d4e5f60718
Content-Type: application/json
```

```json
{
  "deviceId": "5f2c1d9a8b7e4c3fa1b2c3d4e5f60718",
  "samples": [
    {
      "sampleId": "7a1b2c3d-0000-4000-8000-000000000001",
      "category": "PARSE_MISS",
      "packageName": "com.example.news",
      "notificationKey": "0|com.example.news|1|news|null",
      "postTime": 1761599990000,
      "bodyQuality": "PARTIAL",
      "extrasKeys": ["android.title", "android.subText", "android.template"],
      "clientVersion": "1.0.0(1)"
    }
  ]
}
```

- 只允许上报**字段名（extras key）与统计信息**，禁止上报 `title` / `text` / `messages` 内容。
- 单批 ≤ 20 条，响应 `202`，失败不重试。

## 8. 关键时序

```mermaid
sequenceDiagram
  participant App as 通知源 App
  participant NLS as 客户端 NLS
  participant Q as Room 队列
  participant W as 微批上传器
  participant API as 平台 API

  App->>NLS: 发通知
  NLS->>NLS: 解析 / 过滤 / 差量 / eventId
  NLS->>Q: 入队 PENDING
  Q->>W: 200–500ms 窗口或满 50 条
  W->>API: POST /v1/notify/events (batchId)
  API-->>W: 202 accepted/duplicates/rejected
  W->>Q: 按条置 SUCCESS / DISCARDED
```

```mermaid
sequenceDiagram
  participant W as 微批上传器
  participant API as 平台 API
  participant Q as Room 队列

  W->>API: POST /v1/notify/events（仅 X-Device-Id，无 token）
  API-->>W: 403 DEVICE_NOT_REGISTERED（设备档案不存在）
  W->>API: POST /v1/device/register
  API-->>W: 200 deviceToken（服务端仅建档案，不校验 token）
  W->>API: 以同 batchId 重发
  API-->>W: 202
  Note over W,Q: 仍注册失败 / 403 DEVICE_DISABLED → 暂停队列 + 状态页告警
```

## 9. 版本兼容

1. 客户端必须忽略响应中未定义的字段，服务端必须忽略请求中未定义的字段。
2. 新增可选字段不升 `schemaVersion`；删除、改语义、改必填升版本。
3. 服务端遇高于自身支持的 `schemaVersion` 返回 `400 SCHEMA_UNSUPPORTED`，客户端暂停上送并告警，不回退降级发送。
4. 端点版本 `/v1` 与 `schemaVersion` 独立演进，二者组合需在平台兼容矩阵登记。

## 10. 安全要求

| 项目 | 要求 |
|---|---|
| 传输 | 仅 HTTPS，禁止明文；禁止在 URL query 中携带正文或 token |
| token | **v0.2 平台不校验 token**；客户端可继续 Keystore 加密存储并携带，日志只打印前 6 位 |
| 正文 | 日志与诊断样本禁止打印正文；服务端日志同样要求 |
| 防重放 | `batchId` + `eventId` 幂等，平台去重窗口 ≥ `ttlDays` |
| 设备身份 | 仅靠 `X-Device-Id`（32 位小写 hex，必须已注册且 ACTIVE）；**存在伪造风险**，平台以「注册来源 IP/UA 审计 + 设备/IP/全局三级限流 + deviceId 黑名单」补偿 |
| 最小化 | 不采集 IMEI/MAC/手机号/机型，`deviceId` 仅客户端随机生成，禁止使用任何硬件标识派生 |

## 11. 待确认清单（Q-06 分解）

| 编号 | 待确认事项 | 建议默认值 | 阻塞 |
|---|---|---|---|
| API-Q1 | 正式域名与网关路径 | `https://notify.example.com` | 接口联调 |
| API-Q2 | 鉴权方式与 token 有效期 | **已确认（v0.2）：设备侧接口一律不校验 token，仅用 `X-Device-Id` 识别设备；`register` 仍签发 token 作二期预留** | 已解除 |
| API-Q10 | 未注册设备的错误码 | `403 DEVICE_NOT_REGISTERED`（v0.2 新增） | 已确认 |
| API-Q11 | `eventId` 被其他设备占用 | 逐条拒绝 `EVENT_ID_CONFLICT`（v0.2 新增） | 已确认 |
| API-Q3 | 单批上限（条数 / 体积） | 50 条 / 256KB | 微批参数 |
| API-Q4 | 响应码语义与逐条拒绝格式 | 见 4.3 / 4.5 | 重试与丢弃逻辑 |
| API-Q5 | 平台去重窗口与 TTL | 7 天 | 补传策略 |
| API-Q6 | 字段映射与是否接受 `messages` 数组 | 见数据字典 | 解析与上送 |
| API-Q7 | 配置下发是否支持 `ETag` / `304` | 支持 | 配置同步 |
| API-Q8 | 心跳与诊断样本是否保留 | 保留，可开关 | 指标与排障 |
| API-Q9 | 敏感动作是否允许 `REDACT` | 仅 `DROP` | 合规评审 |

## 12. 变更记录

| 版本 | 日期 | 变更内容 | 作者 | 状态 |
|---|---|---|---|---|
| v0.1 | 2026-10-27 | 初稿：通用约定、5 个端点、错误码、微批限流、重试、配置、心跳、时序与待确认清单 | — | 草案 |
| v0.2 | 2026-10-27 | **设备侧接口全部免 token 校验**：`Authorization` 改为可选且平台忽略；新增 §1.3 鉴权策略；端点总览鉴权列统一为「否」；401 标注为预留不产生；新增 `403 DEVICE_NOT_REGISTERED`、`503 SERVICE_UNAVAILABLE`、逐条拒绝 `EVENT_ID_CONFLICT`；`register` 说明改为「token 仅签发兼容」；错误码/重试/时序/安全要求/待确认清单同步调整 | — | 草案 |

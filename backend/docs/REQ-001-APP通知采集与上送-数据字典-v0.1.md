# REQ-001 APP 通知采集与上送 — 数据字典（草案）

## 文档信息

| 项目 | 内容 |
|---|---|
| 文档编号 | REQ-001-DD |
| 版本 | v0.3 |
| 状态 | 草案（待接口与合规评审） |
| 创建日期 | 2026-10-27 |
| 适用项目 | Android 通知采集上送客户端 |
| 关联文档 | [可行性分析](./REQ-001-APP通知采集与上送-可行性分析.md)、[HTTP 接口契约](./REQ-001-APP通知采集与上送-HTTP接口契约-v0.1.md)、[测试计划](./REQ-001-APP通知采集与上送-测试计划-v0.1.md) |

## 0. 定位

1. 本文定义**字段级事实**：名称、类型、长度、必填、枚举、取值来源、派生算法、本地存储结构与统计口径。
2. 传输格式与交互语义见《HTTP 接口契约》；本文只描述数据本身。
3. 与《可行性分析》第 9.1 节字段表一致，本版对其做了补全（长度、约束、来源、派生规则），未增删字段。
4. 所有长度限制按 **Unicode code point** 计数，超长直接截断、不追加省略号、不报错。

## 1. 命名与类型约定

| 项目 | 约定 |
|---|---|
| JSON 命名 | lowerCamelCase |
| DB 命名 | snake_case |
| 类型 | string / int / long / bool / array / object |
| 时间 | 毫秒时间戳（long），UTC epoch |
| 空值 | JSON 用 `null`，不上送空字符串；DB 用 `NULL` |
| 枚举 | 全大写下划线（`appCategory` 例外，用小写单词） |
| ID | 小写十六进制，无连字符，长度为 2 倍摘要长度 |
| 编码 | UTF-8；移除 `\u0000` 及其他不可打印控制字符，保留 `\n` |

## 2. 枚举字典

| 枚举 | 取值 | 说明 |
|---|---|---|
| `bodyQuality` | `FULL` / `PARTIAL` / `NONE` | 正文完整度，判定规则见 5.2 |
| `source` | `NLS` / `ACCESSIBILITY` | 首版固定 `NLS`，无障碍增强预留 |
| `appCategorySource` | `SERVER` / `CLIENT` / `OTHER` | 分类来源；服务端映射优先 |
| `networkType` | `WIFI` / `CELLULAR` / `OFFLINE` | 捕获时的网络状态 |
| `queueStatus` | `PENDING` / `UPLOADING` / `SUCCESS` / `DISCARDED` / `EXPIRED` | 本地队列状态机 |
| `appCategory` | `im` / `social` / `news` / `ecommerce` / `finance` / `medical` / `government` / `office` / `tool` / `media` / `travel` / `game` / `system` / `other` | 软件类型；未知归 `other` |

约束：

1. `appCategory` 为唯一使用小写单词的枚举，取值集合为封闭集合，新增需协议评审。
2. 客户端映射顺序：配置 `categoryMap` → 本地 `ApplicationInfo.category` → `other`。
3. `networkType` 无法判定时按 `OFFLINE` 处理，不新增 `UNKNOWN`。

## 3. 通知事件字段

| # | JSON 字段 | DB 列 | 类型 | 必填 | 约束 | 说明 |
|---|---|---|---|---|---|---|
| 1 | eventId | event_id | string | 是 | 64 hex，唯一 | 幂等键，算法见 6.1 |
| 2 | deviceId | device_id | string | 是 | 32 hex | 首次启动生成并持久化 |
| 3 | packageName | package_name | string | 是 | 1–255，`^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+$` | 来源 `sbn.packageName` |
| 4 | appName | app_name | string | 否 | ≤128 | 展示名，可由服务端补全 |
| 5 | appCategory | app_category | string | 否 | 枚举 | 软件类型 |
| 6 | appCategorySource | category_source | string | 否 | 枚举 | 分类来源 |
| 7 | notificationKey | notification_key | string | 是 | 1–512 | 来源 `sbn.key`，通知实例标识 |
| 8 | channelId | channel_id | string | 否 | ≤256 | 来源 `notification.channelId` |
| 9 | title | title | string | 否 | ≤512 | 来源 `EXTRA_TITLE` |
| 10 | text | text | string | 否 | ≤4096 | 正文，来源见 5.1 |
| 11 | bigText | big_text | string | 否 | ≤8192 | 来源 `EXTRA_BIG_TEXT` |
| 12 | conversationTitle | conversation_title | string | 否 | ≤256 | 来源 `EXTRA_CONVERSATION_TITLE` |
| 13 | messages | messages_json | array | 否 | ≤20 条 | 拆条后的消息，见 4 |
| 14 | bodyQuality | body_quality | string | 是 | 枚举 | 正文完整度 |
| 15 | source | source | string | 是 | 枚举 | 采集来源 |
| 16 | postTime | post_time | long | 是 | >0 | 来源 `sbn.postTime` |
| 17 | capturedAt | captured_at | long | 是 | >0 | 客户端捕获时间 |
| 18 | seq | seq | long | 是 | 设备内唯一自增 | 排序主键，见 6.4 |
| 19 | isGroupSummary | is_group_summary | bool | 是 | — | `FLAG_GROUP_SUMMARY` |
| 20 | isOngoing | is_ongoing | bool | 是 | — | `FLAG_ONGOING_EVENT` |
| 21 | sensitive | sensitive | bool | 是 | — | 命中敏感规则（默认丢弃，不入队） |
| 22 | networkType | network_type | string | 否 | 枚举 | 捕获时网络 |
| 23 | clientVersion | client_version | string | 是 | ≤32 | `1.0.0(1)` |
| 24 | schemaVersion | schema_version | int | 是 | =1 | 协议版本 |

单条事件序列化后 ≤ 32KB；超限时按 `bigText` → `messages.text` → `text` 顺序截断至上限（仍保留 `bodyQuality` 原判定结果）。

## 4. 消息对象（messages[]）

| 字段 | 类型 | 必填 | 约束 | 说明 |
|---|---|---|---|---|
| messageKey | string | 是 | 64 hex | 稳定消息标识，算法见 6.3 |
| sender | string | 否 | ≤128 | 发送人，来源 `Person.name`，无则 `null` |
| text | string | 否 | ≤2048 | 消息文本 |
| timestamp | long | 否 | ≥0 | 消息时间，缺失填 `0` |

规则：

1. 单条通知最多保留**最新 20 条**消息，超出按时间倒序截取后按时间正序排列。
2. `timestamp=0` 的消息不参与差量 key 计算之外的时间排序，仍按原始顺序保留。
3. `messages` 为 `null` 与空数组语义不同：`null` 表示该通知不含消息结构；空数组不产生。

## 5. 取值与映射规则

### 5.1 字段来源

| 目标字段 | 优先级来源 |
|---|---|
| title | `EXTRA_TITLE` → `EXTRA_CONVERSATION_TITLE`（无标题时兜底） |
| text | `EXTRA_TEXT` → `EXTRA_SUB_TEXT` → `EXTRA_INFO_TEXT` |
| bigText | `EXTRA_BIG_TEXT` |
| conversationTitle | `EXTRA_CONVERSATION_TITLE` |
| messages | `EXTRA_MESSAGES`（MessagingStyle）→ `EXTRA_TEXT_LINES`（InboxStyle 每行转一条，`sender=null`） |

说明：

1. 契约未定义独立 `subText` / `infoText` 字段，二者仅在 `text` 缺失时兜底并入 `text`；多个来源用 `\n` 拼接。
2. `EXTRA_TITLE_BIG` 不单列，按 `bigText` 规则归入 `title` 之外的兜底，不覆盖 `title`。
3. `EXTRA_PROGRESS_MAX`、`EXTRA_MEDIA_SESSION` 等存在时整条通知按噪音过滤（不进入解析与上送）。
4. 本项目 `minSdk 26`，`EXTRA_TITLE` / `EXTRA_TEXT` 等 API 19+ 字段可直接读取；不使用 `RemoteViews` 反射补正文，缺失正文按 5.2 标记 `PARTIAL` / `NONE`。

### 5.2 正文质量判定

| 等级 | 判定条件 |
|---|---|
| `FULL` | `messages` 非空且至少一条 `text` 非空；或 `title` 非空且（`text` 非空或 `bigText` 非空） |
| `PARTIAL` | 有 `title` 但所有正文来源为空；或仅有 `bigText` / 兜底 `text` 而无 `title` |
| `NONE` | `title`、`text`、`bigText`、`messages` 全为空 |

约束：`PARTIAL` / `NONE` **不阻塞上送**，只做标记；判定在过滤之后、入队之前完成。

### 5.3 过滤与脱敏（入队前）

| 顺序 | 规则 | 结果 |
|---|---|---|
| 1 | 本应用自身包名 | 丢弃，`NOTI_FILTERED(self)` |
| 2 | 配置 `noisePackages` / `systemPackages` | 丢弃 |
| 3 | `isOngoing=true` 且不在 `urgentPackages` | 丢弃 |
| 4 | `isGroupSummary=true` | 不单独上送（子通知已拆条） |
| 5 | 含 `EXTRA_PROGRESS_MAX` / 媒体传输类 | 丢弃 |
| 6 | 命中敏感关键词 / 正则 / 类别 | `sensitive=true`；`action=DROP` 时丢弃不入队，`REDACT` 时脱敏后入队 |
| 7 | 灰度未命中（`grayPercent`） | 不入队，仅统计 |

过滤结果必须写日志（仅包名、key、原因），日志中禁止出现正文。

## 6. 派生字段算法

### 6.1 eventId

```text
eventId = hex(sha256(utf8(deviceId + "|" + packageName + "|" + postTime + "|" + contentHash)))
```

- 单条消息拆条场景（聚合差量）使用该条 `messageKey` 代替 `contentHash`，即：

```text
eventId = hex(sha256(utf8(deviceId + "|" + packageName + "|" + postTime + "|" + messageKey)))
```

- `contentHash` 计算：

```text
contentHash = hex(sha256(utf8(join("\u001F", [title, text, bigText, conversationTitle,
             join("\u001E", messages.map(messageKey))]).map(null -> ""))))
```

- 所有字段按截断后的最终值参与计算；重试、重启、升级后必须复用已持久化的 `eventId`，不得重算。

### 6.2 内容去重

| 层级 | 键 | 说明 |
|---|---|---|
| 记录级 | `eventId` | 全局唯一，平台去重窗口 ≥ TTL |
| 通知级 | `notificationKey` + `messageKey` | 客户端差量二次去重 |
| 请求级 | `batchId` | 网络重试复用，防止重复受理 |

### 6.3 messageKey

```text
messageKey = hex(sha256(utf8(sender_or_empty + "\u001F" + timestamp + "\u001F" + text_or_empty)))
```

- `messageKey` 不依赖消息在列表中的位置，保证聚合通知重发时稳定。
- 同一通知内 `messageKey` 冲突时保留首次出现的消息，后续视为重复。

### 6.4 seq

- 设备级单调自增 `long`，起始 1，持久化于 DB（`seq_counter`），事务内分配。
- 系统时间回拨、时区变化不影响 `seq`；补传、排序一律使用 `seq`。
- 应用升级、覆盖安装保留 `seq_counter`；卸载重装重新开始，`deviceId` 同时重建。

### 6.5 deviceId

- 首次启动生成 UUIDv4，去除连字符，转小写 32 hex。
- 存储于 Keystore 加密的本地文件，DB 中冗余保存供查询；卸载即清除。

## 7. 聚合通知差量算法

1. 以 `notificationKey` 为快照主键，保存上一版 `messageKeys[]`、`linesHash`、`postTime`、`lastSeenAt`。
2. 存在 `EXTRA_MESSAGES`：
   - 计算本次 `messageKey` 集合；
   - 新增集合 = 本次集合 − 快照集合；
   - 若本次集合与快照集合**无交集**且 `postTime` 变化，视为通知被重建，全部按新增处理并重置快照。
3. 存在 `EXTRA_TEXT_LINES`：按行文本 hash 做行级差量，新增行各生成一条事件。
4. 二者都不存在：整条通知生成一条事件，`messages=null`。
5. 差量结果为 0 条新增时，只更新快照 `lastSeenAt`，不入队。
6. 快照清理：`lastSeenAt` 超过 24h，或收到该通知被移除的回调时删除。

## 8. 本地存储结构（Room / SQLite WAL）

### 8.1 notification_queue

| 列 | 类型 | 约束 | 说明 |
|---|---|---|---|
| id | INTEGER | PK AUTOINCREMENT | 本地行号 |
| event_id | TEXT | NOT NULL UNIQUE | 幂等键 |
| device_id | TEXT | NOT NULL | — |
| package_name | TEXT | NOT NULL | — |
| app_name | TEXT | NULL | — |
| app_category | TEXT | NULL | — |
| category_source | TEXT | NULL | — |
| notification_key | TEXT | NOT NULL | — |
| channel_id | TEXT | NULL | — |
| title | TEXT | NULL | — |
| text | TEXT | NULL | — |
| big_text | TEXT | NULL | — |
| conversation_title | TEXT | NULL | — |
| messages_json | TEXT | NULL | 序列化后的消息数组 |
| body_quality | TEXT | NOT NULL | 枚举 |
| source | TEXT | NOT NULL | 枚举 |
| post_time | INTEGER | NOT NULL | — |
| captured_at | INTEGER | NOT NULL | — |
| seq | INTEGER | NOT NULL UNIQUE | 设备内自增 |
| is_group_summary | INTEGER | NOT NULL DEFAULT 0 | 0/1 |
| is_ongoing | INTEGER | NOT NULL DEFAULT 0 | 0/1 |
| sensitive | INTEGER | NOT NULL DEFAULT 0 | 0/1 |
| network_type | TEXT | NULL | 枚举 |
| client_version | TEXT | NOT NULL | — |
| schema_version | INTEGER | NOT NULL | — |
| status | TEXT | NOT NULL | 状态机 |
| retry_count | INTEGER | NOT NULL DEFAULT 0 | — |
| next_retry_at | INTEGER | NULL | 退避到期时间 |
| last_error_code | TEXT | NULL | 平台 `code` 或本地错误码 |
| batch_id | TEXT | NULL | 最近一次所属批次 |
| created_at | INTEGER | NOT NULL | 入队时间 |
| updated_at | INTEGER | NOT NULL | — |
| expire_at | INTEGER | NOT NULL | 到期时间 |

索引：

```sql
CREATE UNIQUE INDEX idx_queue_event ON notification_queue(event_id);
CREATE UNIQUE INDEX idx_queue_seq ON notification_queue(seq);
CREATE INDEX idx_queue_status_retry ON notification_queue(status, next_retry_at);
CREATE INDEX idx_queue_status_seq ON notification_queue(status, seq);
CREATE INDEX idx_queue_pkg_time ON notification_queue(package_name, post_time);
```

### 8.2 notify_snapshot

| 列 | 类型 | 约束 | 说明 |
|---|---|---|---|
| notification_key | TEXT | PK | 通知实例 |
| package_name | TEXT | NOT NULL | — |
| post_time | INTEGER | NOT NULL | 上次 `postTime` |
| message_keys_json | TEXT | NULL | 上版消息 key 集合 |
| lines_hash | TEXT | NULL | 上版 InboxStyle 行 hash 集合 |
| last_seen_at | INTEGER | NOT NULL | 最近一次出现 |
| updated_at | INTEGER | NOT NULL | — |

### 8.3 device_profile

| 列 | 类型 | 约束 | 说明 |
|---|---|---|---|
| device_id | TEXT | PK | 32 hex |
| token_cipher | BLOB | NULL | Keystore 加密后的 deviceToken |
| token_issued_at | INTEGER | NULL | 签发时间 |
| config_version | INTEGER | NOT NULL DEFAULT 0 | 本地配置版本 |
| last_heartbeat_at | INTEGER | NULL | 心跳时间 |
| created_at | INTEGER | NOT NULL | — |

### 8.4 seq_counter

| 列 | 类型 | 约束 | 说明 |
|---|---|---|---|
| id | INTEGER | PK CHECK(id=1) | 单行表 |
| value | INTEGER | NOT NULL | 当前最大 `seq` |

### 8.5 diagnostics_sample

诊断样本，仅用于采集成功率、正文质量等排障统计，**禁止写入正文**，见《HTTP 接口契约》第 7 章。

| 列 | 类型 | 约束 | 说明 |
|---|---|---|---|
| sample_id | TEXT | PK | UUID |
| category | TEXT | NOT NULL | `PARSE_MISS` / `UPLOAD_REJECTED` 等 |
| package_name | TEXT | NOT NULL | — |
| notification_key | TEXT | NOT NULL | — |
| post_time | INTEGER | NOT NULL | 通知原始时间 |
| body_quality | TEXT | NOT NULL | 枚举 FULL/PARTIAL/NONE |
| extras_keys_json | TEXT | NULL | extras 字段名数组，不含字段值 |
| client_version | TEXT | NOT NULL | — |
| created_at | INTEGER | NOT NULL | 入库时间 |
| expire_at | INTEGER | NOT NULL | 到期时间（`created_at` + 3 天） |

索引：

```sql
CREATE INDEX idx_diag_created ON diagnostics_sample(created_at);
CREATE INDEX idx_diag_expire ON diagnostics_sample(expire_at);
```

写入与上报约束：

1. 按远程配置 `diagnostics.enabled` 与 `sampleRate` 采样后入库，单次上报 ≤ 20 条。
2. 上报失败直接丢弃该批，不重试；未上报样本保留至 `expire_at`，由 6h 清理任务删除。
3. 进程重启不丢失未上报样本（与内存方案的区别）。

## 9. 留存与清理

| 数据 | 保留期 | 清理触发 |
|---|---|---|
| `SUCCESS` 记录 | 7 天 | 每 6h 定时任务 |
| `PENDING` 未过期记录 | 7 天（`ttlDays`） | 到期置 `EXPIRED`，再过 1 天物理删除 |
| `DISCARDED` 记录 | 3 天 | 仅用于排障，加密存储，到期即删 |
| `EXPIRED` 记录 | 1 天 | 定时任务 |
| `notify_snapshot` | 24h 未更新 | 定时任务 |
| 诊断样本 | 3 天 | 定时任务 |
| 卸载 | 立即 | 系统删除应用数据目录 |

补充要求：

1. 全库加密：Room 通过 SQLCipher（`net.zetetic:sqlcipher-android`）打开，`notification_queue` 正文、`notify_snapshot`、`diagnostics_sample` 均密文落盘，WAL/SHM 文件同为密文。
2. 数据库口令为 32 字节随机数，经 Android Keystore AES-GCM 加密后存于 `notify_secure` 偏好，不落明文、不参与云备份。
3. 清理必须在事务内完成，避免队列半删。
4. 用户执行「清空数据」时，队列与快照一并清空，`seq` 保留不回退。

## 10. 校验与边界

| 情况 | 处理 |
|---|---|
| 字段超长 | 按 code point 截断，不报错 |
| 非法 UTF-16 代理项 | 替换为 `U+FFFD` |
| 控制字符（除 `\n`） | 移除 |
| `packageName` 非法 | 整条丢弃，写 `NOTI_FILTERED(invalid_pkg)` |
| `postTime <= 0` | 用 `System.currentTimeMillis()` 兜底 |
| `postTime` 明显超前本地时间 > 5min | 保留原值，但顺序只按 `seq` |
| `messages` 超 20 条 | 保留最新 20 条 |
| 序列化后单条 > 32KB | 按 3 章顺序截断 |
| 批量序列化 > 256KB | 拆批，不丢数据 |

## 11. 统计口径

| 指标 | 定义 | 数据来源 |
|---|---|---|
| 捕获率 | 实收事件数 / 测试 App 实际发通知数 | 测试 App 计数 vs 队列 |
| 正文完整率 | `bodyQuality=FULL` 数 / 已上送事件数 | 队列 / 服务端 |
| 上送成功率 | 服务端 `accepted` 数 / 客户端 flush 事件数 | 客户端 + 平台 |
| 重复率 | `duplicates` / (`accepted` + `duplicates`) | 平台响应 |
| 端到端 P95 | `serverTime - capturedAt` 的 95 分位（在线） | 平台 |
| 队列积压 | `status IN (PENDING, UPLOADING)` 条数 | 本地 DB |
| 授权流失率 | 心跳中 `permissionGranted=false` 设备数 / 基线设备数 | 心跳（24h / 7d） |
| 72h 存活率 | 72h 内持续有心跳且 `nlsConnected=true` 的设备占比 | 心跳 |

## 12. 变更记录

| 版本 | 日期 | 变更内容 | 作者 | 状态 |
|---|---|---|---|---|
| v0.1 | 2026-10-27 | 初稿：24 个事件字段、枚举、来源映射、eventId/messageKey/seq 算法、差量规则、Room 表结构、留存与统计口径 | — | 草案 |
| v0.2 | 2026-10-27 | 新增 8.5 `diagnostics_sample` 表；第 9 章补充 SQLCipher 全库加密与数据库口令保管方式 | — | 草案 |
| v0.3 | 2026-10-27 | 对齐外部方案比对结论：明确 `minSdk 26` 下不使用 `RemoteViews` 反射（§5.1）；修正文档信息版本号与变更记录不一致 | — | 草案 |

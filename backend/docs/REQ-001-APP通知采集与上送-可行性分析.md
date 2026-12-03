# REQ-001 APP 通知采集与上送 — 可行性分析

## 文档信息

| 项目 | 内容 |
|---|---|
| 文档编号 | REQ-001-FA |
| 版本 | v0.4 |
| 状态 | 已确认（有条件，待接口与合规评审） |
| 创建日期 | 2026-10-26 |
| 更新日期 | 2026-10-27 |
| 适用项目 | Android 通知采集上送客户端 |
| 关联文档 | 已有：[HTTP 接口契约](./REQ-001-APP通知采集与上送-HTTP接口契约-v0.1.md)、[数据字典](./REQ-001-APP通知采集与上送-数据字典-v0.1.md)、[测试计划](./REQ-001-APP通知采集与上送-测试计划-v0.1.md)；可执行契约：[openapi.yaml](../api/openapi.yaml)；本地 Mock：[mock/app.py](../mock/app.py)；待补：隐私政策、发布与回滚方案 |

## 0. 决策摘要（v0.2）

| 决策项 | 结论 |
|---|---|
| App 范围 | 全量：所有会发系统通知的 App |
| 采集内容 | 必须拿到正文（标题、正文、大文本、子文本、消息列表） |
| 上送协议 | HTTP（HTTPS POST），秒级微批 |
| 设备管理 | 不纳管设备，仅安装 APK |
| 实时性 | 秒级，在线目标 P95 ≤ 1s |
| 总体结论 | 技术可行，但必须接受覆盖缺口、合规成本和授权流失风险 |

**前置条件（不满足不进入正式开发）**：

1. 平台确认 HTTP 端点、鉴权、批量上限、响应码与字段映射；
2. 法务/合规完成个人信息保护影响评估，并确认敏感类别过滤清单；
3. 确认侧载安装与授权引导方案，接受 Android 13+ 受限设置与 Play Protect 的影响；
4. 接受“全量 ≠ 100%”：仅应用内消息、OTP 脱敏、自定义通知正文缺失属于已知边界。

## 1. 文档目的与管理规则

本文档用于需求管理、方案决策记录和后续开发基线，不作为最终实现细节文档。

管理规则：

1. **文档先行**：任何需求、方案变更，先创建或更新文档，评审通过后再进入开发。
2. **单一事实来源**：需求边界、技术选型、接口字段、验收指标以本文档为准；代码与文档冲突时先修文档再改代码。
3. **变更留痕**：所有调整记录在“变更记录”，不允许静默修改结论。
4. **配套文档**：开发阶段必须补充接口契约、数据字典、测试计划、发布与回滚方案。
5. **状态流转**：草稿 → 待评审 → 已确认 → 开发中 → 已上线 → 已归档。

## 2. 需求概述

### 2.1 背景

需要检测手机内 App 的消息提醒，并按软件类型逐条上送到指定平台，用于后续的业务处理与统计分析。

### 2.2 目标

- 捕获手机内所有会发系统通知的 App 的通知；
- 拿到通知正文（标题、正文、大文本、子文本、消息列表）；
- 按软件类型逐条上送，在线秒级到达；
- 支持断网缓存、失败重试、重复去重、限流背压；
- 客户端保持小而美：单 APK、低功耗、可观测、可运维。

### 2.3 非目标

- 不承诺 100% 捕获：仅应用内消息、不发系统通知的 App 不在能力范围；
- 不采集验证码、银行卡、密码等敏感内容；
- 不纳管设备，不做远程控制、远程强制授权；
- 首版不使用 Root、Xposed、无障碍服务；
- 不还原完整会话，不做聊天记录存档。

## 3. 需求边界与已确认决策

| 编号 | 维度 | 已确认决策 | 状态 |
|---|---|---|---|
| B-01 | 采集对象 | 系统通知的标题 + 正文 + 子文本 + 消息列表 | 已确认 |
| B-02 | App 范围 | 全量：所有会发系统通知的 App（排除本应用与系统噪音） | 已确认 |
| B-03 | 上送粒度 | 必须拿到正文；一个通知默认一条，聚合通知按消息差量拆条 | 已确认 |
| B-04 | 实时性 | 秒级；在线目标 P95 ≤ 1s，离线积压补传 | 已确认 |
| B-05 | 平台协议 | HTTP（HTTPS POST），平台按 eventId 幂等去重 | 已确认 |
| B-06 | 设备管理 | 不纳管设备，仅安装 APK；通知使用权由用户手动授予 | 已确认 |
| B-07 | 分发方式 | 不依赖 MDM；侧载/自有渠道，商店可行性待评估 | 待确认 |
| B-08 | 用户控制 | 状态页可见，可按 App 关闭采集 | 建议保留 |
| B-09 | 数据留存 | 成功后保留 7 天，失败按 TTL 清理 | 建议保留 |
| B-10 | 合规 | 首次使用单独告知并取得同意 | 必须保留 |
| B-11 | 能力边界 | OTP 脱敏、自定义通知、无系统通知的 App 允许缺失 | 已确认 |

**决策解读（重要）**：

1. “全量”指**所有会发系统通知的 App**，不是“手机里的所有消息”。仅应用内红点、不发系统通知的消息无法采集。
2. “拿到正文”在标准通知上可做到；Android 15+ 的验证码通知会被系统脱敏，自定义 `RemoteViews` 通知可能只有标题。
3. “秒级 + HTTP”采用**微批即时上送**（约 200–500ms 聚合窗口），不是长连接；弱网时降级为积压补传。
4. “设备不用管”意味着**无法静默授权、无法强制保活、无法远程排障**，只能靠安装引导和客户端自检。

### 3.1 决策记录

| 日期 | 决策 | 影响 |
|---|---|---|
| 2026-10-26 | App 范围改为全量 | 需要通用解析、限流与噪音过滤；覆盖率按“会发通知的 App”衡量 |
| 2026-10-26 | 必须拿正文 | 解析与合规复杂度上升；OTP/自定义通知允许缺失 |
| 2026-10-26 | 协议使用 HTTP | 用微批 + 连接复用实现秒级；不引入 MQTT/WebSocket |
| 2026-10-26 | 不纳管设备 | 依赖用户手动授权与保活设置，授权流失不可控 |
| 2026-10-26 | 实时性秒级 | 端到端目标 P95 ≤ 1s，需平台侧配合低延迟写入 |

## 4. 可行性结论

**总体结论：技术可行，但“全量 + 正文 + 秒级 + 不纳管设备”是最激进组合，必须接受覆盖率、合规和运维上的折衷。**

| 维度 | 评级 | 依据 |
|---|---|---|
| 技术可行性 | 高 | NLS 官方 API，HTTP 微批可做到秒级 |
| 覆盖率 | 中 | 全量目标下只能覆盖“会发系统通知”的 App；正文完整率受系统与 App 实现限制 |
| 工程复杂度 | 中高 | 通用解析、聚合差量、限流背压、秒级上送 |
| 合规可行性 | 中低 | 全量 + 正文 + 设备不纳管，告知同意与目的限定要求更高 |
| 分发可行性 | 低到中 | 无 MDM，侧载受 Android 13+ 受限设置与 Play Protect 影响 |
| 运维可行性 | 中 | 无法远程管理设备，授权流失和 OEM 保活只能靠客户端自检 |

### 4.1 覆盖率经验估计（需 POC 验证）

| App 类型 | 通知捕获 | 正文完整率 | 说明 |
|---|---|---|---|
| 资讯、内容、工具类 | 高 | 高 | 普遍使用标准通知 |
| 社交、IM | 高 | 中高 | 聚合通知需差量；自定义样式可能缺正文 |
| 电商、本地生活 | 高 | 中高 | 营销通知多，需过滤 |
| 金融、系统类 | 中低 | 低到中 | 敏感脱敏、通知权限严格 |
| 仅应用内红点、不发通知 | 无 | 无 | 不在 NLS 能力范围 |

以上为经验判断，不作为验收承诺；必须用目标机型与目标 App 实测。

## 5. 总体方案

```mermaid
flowchart LR
  A[第三方 App] --> B[系统通知栏]
  B --> C[NLS 监听服务]
  C --> D[通用解析 / 正文质量判定]
  D --> E[过滤 / 差量 / 去重]
  E --> F[(Room 本地队列)]
  F --> G[秒级微批 HTTP]
  G --> H[平台 API]
  C --> I[状态自检]
  I --> J[授权引导 / 告警]
```

核心思路：

1. 用 `NotificationListenerService` 捕获全量系统通知；
2. 用通用解析器处理标准 extras，少量重点 App 增加覆盖规则；
3. 正文质量分级为 `FULL / PARTIAL / NONE`，缺失不阻塞上送；
4. 先落 Room 队列，在线按 200–500ms 微批即时上送，离线积压补传；
5. 用 `eventId` 幂等，平台侧二次去重；
6. 用状态页和指标上报解决授权流失与“静默失败”。

## 6. 关键技术可行性

### 6.1 NotificationListenerService 能拿到什么

- `sbn.packageName`、`sbn.postTime`、`sbn.key`、`notification.channelId`
- `extras`：`EXTRA_TITLE`、`EXTRA_TEXT`、`EXTRA_BIG_TEXT`、`EXTRA_SUB_TEXT`、`EXTRA_INFO_TEXT`、`EXTRA_CONVERSATION_TITLE`
- `EXTRA_MESSAGES`（MessagingStyle 消息列表）
- `EXTRA_TEXT_LINES`（InboxStyle 多行）
- `notification.flags`：`FLAG_ONGOING_EVENT`、`FLAG_GROUP_SUMMARY`、`FLAG_NO_CLEAR`
- 服务重连时 `getActiveNotifications()` 可做当前通知补偿

### 6.2 能力边界

| 边界 | 影响 | 应对 |
|---|---|---|
| 用户必须手动授予“通知使用权” | 无法静默授权，装机后需引导 | 授权引导页 + 状态检测 + 重新授权入口 |
| Android 15+ 对 OTP 通知脱敏 | 验证码正文不可读 | 明确不采集，直接过滤 |
| 自定义 RemoteViews 通知 | 标准 extras 可能无正文 | 标记 `bodyQuality=PARTIAL/NONE`，不阻塞上送 |
| App 只做应用内消息 | 完全采不到 | 接受覆盖缺口，不纳入承诺 |
| 全量带来高噪音与高吞吐 | 队列膨胀、流量与耗电上升 | 噪音过滤、限流、微批、背压、TTL |
| 国产 ROM 清理后台 | 服务被杀、延迟变大 | 自启动、省电白名单、厂商引导页 |
| Android 13+ 侧载受限设置 | 无法直接授权 | 引导先解除受限设置 |
| Play Protect 拦截侧载高风险权限应用 | 消费级侧载失败 | 自有渠道/企业分发，准备申诉材料 |
| 通知被用户关闭 | 无数据 | 状态页提示，不使用静默失败 |
| 系统安全界面 / 安全键盘 | 系统隐私保护，任何采集方式都不可读 | 不做绕过尝试，显式写入能力边界 |

### 6.3 “逐条”语义与差量算法

聚合通知是主要坑点。建议算法：

1. 以 `sbn.key` 为通知实例标识，维护上一版快照。
2. 若存在 `EXTRA_MESSAGES`，按 `发送人 + 时间 + 文本 hash` 计算新增集合。
3. 若存在 `EXTRA_TEXT_LINES`，做行级差量。
4. 两者都没有，则本次通知记为一条事件。
5. 每条记录生成 `eventId = sha256(deviceId | packageName | postTime | contentHash)`。
6. 同一通知的重复上报通过 `notificationKey + messageKey` 二次去重。

### 6.4 后台存活与设备不纳管

`NotificationListenerService` 由系统绑定，比普通后台服务更耐杀，但仍需：

- 首次启动给出厂商化设置引导（自启动、后台运行、省电无限制）；
- 状态页展示：授权状态、最近捕获时间、队列积压、最近上送时间；
- WorkManager 周期自检监听是否被关闭；
- 监听被关闭时本地提醒，不只写日志；
- 不纳管设备时，无法远程强制开启权限：状态页必须提供“一键跳转设置”和厂商路径；
- 监控授权流失率：安装后 24h / 7d 仍开启的比例；
- 无法远程抓日志时，异常样本本地缓存并支持按需上报。
- 授权判定统一使用 `NotificationManagerCompat.getEnabledListenerPackages()`，不直接解析 `Settings.Secure` 字符串；引导跳转统一使用 `Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS`。
- 断连重绑：在 `onListenerDisconnected()`（API 24+）中调用 `requestRebind()`，退避序列 1s → 5s → 30s → 2min，连续失败上限 5 次/小时，禁止无间隔紧密重绑。
- 重绑兜底：连续失败 3 次后才允许 `disableService()` + `requestRebind()`，仅作最后手段，并记录 `NLS_REBIND_FALLBACK` 日志。

### 6.5 接入实现要点（外部方案比对后合并）

以下三个易错点作为开发基线，完整代码在实现阶段补充，本文只固定做法。

1. `BIND_NOTIFICATION_LISTENER_SERVICE` 是**服务绑定权限**，必须写在 `<service android:permission>`，不能写成 `<uses-permission>`：

```xml
<service
    android:name=".listener.NotifyListenerService"
    android:label="@string/app_name"
    android:permission="android.permission.BIND_NOTIFICATION_LISTENER_SERVICE"
    android:exported="true">
    <intent-filter>
        <action android:name="android.service.notification.NotificationListenerService" />
    </intent-filter>
</service>
```

2. 授权检测与引导跳转：

```kotlin
fun isListenerEnabled(context: Context): Boolean =
    NotificationManagerCompat.getEnabledListenerPackages(context)
        .contains(context.packageName)

fun openListenerSettings(context: Context) {
    val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
}
```

3. 断连重绑必须带退避，避免系统拒绝后空转：

```kotlin
override fun onListenerDisconnected() {
    // 1s → 5s → 30s → 2min；超过阈值转 WorkManager 周期自检
    scheduleRebind()
}
```

说明：

- `EXTRA_TITLE` / `EXTRA_TEXT` 自 API 19 起可用；本项目 `minSdk 26`，无需通过 `RemoteViews` 反射取正文。
- 反射解析 `RemoteViews` 属版本脆弱方案，首版明确不做（与 §8.2 一致），缺失正文按 `bodyQuality` 标记。

## 7. 备选方案对比

| 方案 | 能拿到 | 优势 | 劣势 | 结论 |
|---|---|---|---|---|
| NotificationListenerService | 系统通知标题/正文/消息列表 | 官方 API、无需 Root、可规模化 | 手动授权、边界多、OEM 杀进程 | **主方案** |
| AccessibilityService | 屏幕文本、自定义通知 | 可补 RemoteViews 正文 | 侵入性强、商店限制、合规风险最高；Android 9+ 可能收不到 `TYPE_NOTIFICATION_STATE_CHANGED` | 可选增强，默认关闭，首版不集成 |
| Root / Xposed | 全量通知 | 覆盖最全 | 需 Root、不可规模化 | 企业定制设备才考虑 |
| Shizuku / ADB | dumpsys 通知、shell 能力 | 免 Root、适合调试 | 依赖 ADB、稳定性差 | POC / 运维工具 |
| 官方 API / Webhook | 指定 App 业务消息 | 最可靠、字段全 | 需对方开放 | 特定 App 可优先 |
| 系统通知历史 | 无公开 API | — | 不可用 | 不作为方案 |

### 7.1 外部方案比对结论

对照外部方案（DeepSeek 分享对话《Android 无障碍服务 监听消息通知栏》，2026-10-27 抓取）逐条比对：

| 外部观点 | 本文档现状 | 处理 |
|---|---|---|
| 监听通知应优先 `NotificationListenerService`，`AccessibilityService` 是“非正规”做法 | 与 §7 一致，NLS 为主方案 | 一致，采纳 |
| Android 9.0+ 的 `AccessibilityService` 可能收不到 `TYPE_NOTIFICATION_STATE_CHANGED` | 原文仅写“侵入性强、合规风险最高” | 采纳为技术依据，补入 §7 与 Q-09 |
| `BIND_NOTIFICATION_LISTENER_SERVICE` 写在 `<service android:permission>`，不是 `<uses-permission>` | 原文未写接入细节 | 采纳，补入 §6.5 |
| 用 `getEnabledListenerPackages()` 判断授权，`ACTION_NOTIFICATION_LISTENER_SETTINGS` 跳转 | 原文只写“状态检测 + 一键跳转” | 采纳，补入 §6.4 / §6.5 |
| 被杀死后用 `disableService()` + `requestRebind()` 强制重绑 | 原文只写 WorkManager 周期自检 | 部分采纳：主策略 `onListenerDisconnected()` → 退避 `requestRebind()`，`disableService` 仅作兜底 |
| API 18 需反射 `RemoteViews` 取正文 | 本项目 `minSdk 26`，不适用 | 不采纳，且明确禁止反射方案 |
| 安全界面、安全键盘不可读 | 与 §6.2 能力边界一致 | 采纳，显式写入边界 |
| “NLS 是唯一正确且稳定的选择” | NLS 是首版唯一采集通道 | 部分采纳：首版唯一；`source=ACCESSIBILITY` 枚举仅为未来可选增强预留，默认关闭 |

结论：外部方案与本文档主方案一致，未引入需要改变架构的新方案；本次合并的是**接入实现细节**与**授权检测、断连重绑的具体做法**。

## 8. Android APK 技术选型

| 层 | 选型 | 说明 |
|---|---|---|
| 语言 | Kotlin + Coroutines / Flow | 异步链路清晰 |
| UI | Jetpack Compose | 3 个页面：授权引导、运行状态、规则与日志 |
| minSdk / targetSdk | 26 / 35–36 | 覆盖主流机型，满足商店要求 |
| 采集 | NotificationListenerService | 系统绑定服务 |
| 解析 | 通用解析器 + 少量重点 App 覆盖规则 | 全量模式无法逐 App 定制 |
| 存储 | Room（WAL） | 离线队列与状态机 |
| 调度 | WorkManager | 网络约束、退避、重启恢复 |
| 网络 | OkHttp + Retrofit + kotlinx.serialization | HTTP/2、连接复用、200–500ms 微批 |
| 限流/背压 | 客户端令牌桶 + 批量上限 | 防止全量突发压垮队列与平台 |
| App 分类 | PackageManager + 远程映射表 | `ApplicationInfo.category` 覆盖不全，需服务端映射 |
| 配置 | DataStore + 远程配置 | 过滤规则、分类映射、脱敏规则、灰度开关 |
| 安全 | Keystore + EncryptedFile | 本地不落明文正文 |
| 观测 | 自建指标 + Sentry/Bugly | 捕获量、成功率、延迟、正文完整率、失败原因 |
| 构建 | Gradle KTS，单 module | 不引 Hilt、不拆多模块 |

### 8.1 模块划分

```text
app
├── listener/   NLS 服务、连接状态、重连自检
├── parser/     通用解析器、重点 App 覆盖规则、正文质量判定
├── filter/     噪音过滤、敏感过滤、分类映射
├── queue/      Room 实体、DAO、状态机、限流
├── upload/     微批 Worker、幂等、退避、补传
├── config/     远程配置、DataStore
└── ui/         授权引导、状态页、规则页
```

### 8.2 刻意不做

- 前台常驻通知、WebSocket 长连接；
- 多进程、多租户、复杂账号体系；
- 会话还原、聊天记录存档；
- 无障碍、Root、Shizuku 集成（首版）；
- 逐 App 定制解析（只保留少量重点 App 覆盖规则）；
- MDM / 远程设备管理。

## 9. 数据与接口契约（草案）

### 9.1 事件字段

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| eventId | string | 是 | 幂等键，设备+包名+时间+内容 hash |
| deviceId | string | 是 | 客户端生成并持久化 |
| packageName | string | 是 | App 包名 |
| appName | string | 否 | 展示名，可服务端补全 |
| appCategory | string | 否 | 软件类型，服务端映射优先 |
| appCategorySource | string | 否 | `SERVER` / `CLIENT` / `OTHER` |
| notificationKey | string | 是 | 通知实例标识 |
| channelId | string | 否 | 通知渠道 |
| title | string | 否 | 标题 |
| text | string | 否 | 正文 |
| bigText | string | 否 | 大文本 |
| conversationTitle | string | 否 | 会话标题 |
| messages | array | 否 | 拆条后的消息列表 |
| bodyQuality | string | 是 | `FULL` / `PARTIAL` / `NONE` |
| source | string | 是 | `NLS` / `ACCESSIBILITY` |
| postTime | long | 是 | 通知发出时间 |
| capturedAt | long | 是 | 客户端捕获时间 |
| seq | long | 是 | 设备内自增序号，用于排序 |
| isGroupSummary | bool | 是 | 是否聚合汇总 |
| isOngoing | bool | 是 | 是否常驻通知 |
| sensitive | bool | 是 | 是否命中敏感规则 |
| networkType | string | 否 | `WIFI` / `CELLULAR` / `OFFLINE` |
| clientVersion | string | 是 | 版本排查 |
| schemaVersion | int | 是 | 协议版本 |

### 9.2 HTTP 上送契约（草案，待平台确认）

- 端点：`POST /v1/notify/events`（待定）；
- 认证：`Authorization: Bearer <deviceToken>`（待定）；
- 内容：`application/json`，单批 1–50 条，可选 gzip；
- 超时：连接 3s / 读取 5s；
- 响应：`202 {"accepted": n, "duplicates": n}`；`4xx` 不重试；`5xx/超时` 退避重试；
- 实时：在线 200–500ms 微批；单条高优事件可立即 flush；
- 幂等：平台按 `eventId` 去重；
- 限流：客户端令牌桶 + 平台 `429` 退避。

### 9.3 上送语义

- 模式：至少一次投递 + 平台幂等去重；
- 微批：200–500ms 聚合，单批上限 50 条；
- 退避：指数退避 + 随机抖动，最大重试次数可配；
- 顺序：按 `seq` / `postTime` 排序补传；
- 失败分类：网络失败重试，鉴权失败暂停并告警，协议错误丢弃并上报样本；
- 背压：队列超过阈值时降级为定时批量，优先保最新数据；
- TTL：超过留存期的记录标记过期，不再上送。

### 9.4 队列状态机

```mermaid
stateDiagram-v2
  [*] --> PENDING
  PENDING --> UPLOADING
  UPLOADING --> SUCCESS
  UPLOADING --> PENDING: 可重试失败
  UPLOADING --> DISCARDED: 协议错误/敏感
  PENDING --> EXPIRED: 超过 TTL
  SUCCESS --> [*]
  DISCARDED --> [*]
  EXPIRED --> [*]
```

## 10. 安全与合规

### 10.1 合规原则

- **全量 + 正文属高风险采集**，必须先做个人信息保护影响评估（PIA）与法务评审；
- 告知同意：首次使用单独说明采集范围、用途、留存期限，不能只靠隐私政策一句话；
- 目的限定：不得用于广告画像或与声明无关的用途；
- 分类分级：金融、医疗、政务等敏感类别默认过滤或脱敏；
- 敏感过滤：验证码、银行卡、密码、身份证等关键词/正则直接丢弃；
- 可撤回：用户可关闭采集、撤销授权、按 App 排除、请求删除；
- 传输与存储：TLS；本地加密；日志不打印正文；
- 第三方平台：明确数据受托处理关系与责任边界。

### 10.2 分发合规

| 渠道 | 可行性 | 说明 |
|---|---|---|
| 自有渠道 / 内部分发 | 高 | 不纳管设备也可用，但需用户手动授权 |
| 国内应用商店 | 中 | 需隐私政策、权限说明、审核沟通 |
| Google Play | 低 | NLS 属高敏感权限，用途受限 |
| 网页/IM 侧载 | 低 | Play Protect 可能直接拦截 |

## 11. 风险登记表

| ID | 风险 | 概率 | 影响 | 规避措施 | 状态 |
|---|---|---|---|---|---|
| R-01 | 合规争议 | 高 | 高 | PIA、单独同意、目的限定、敏感过滤、留存期限 | 待评审 |
| R-02 | 商店/Play Protect 拦截 | 高 | 高 | 自有渠道优先，准备权限说明与申诉材料 | 待确认 |
| R-03 | OEM 后台清理 | 高 | 中 | 厂商引导页、省电白名单、状态自检 | 待验证 |
| R-04 | 聚合通知拆条错误 | 中 | 中 | 快照差量 + 稳定消息 key + 平台幂等 | 待开发 |
| R-05 | 监听被关闭后静默失败 | 高 | 高 | 状态页 + 周期自检 + 本地提醒 | 待开发 |
| R-06 | App 改版导致解析失效 | 中 | 中 | 通用解析、远程规则、异常样本回传 | 待开发 |
| R-07 | 平台接口不稳定 | 中 | 中 | 队列、退避、微批、指标告警 | 待开发 |
| R-08 | 敏感内容误采 | 中 | 高 | 多级过滤 + 抽样审计 + 开关 | 待评审 |
| R-09 | 全量下正文缺失（自定义通知/OTP） | 高 | 中 | `bodyQuality` 标记、抽样评估、可选无障碍 | 待验证 |
| R-10 | 秒级与弱网冲突 | 中 | 中 | 微批 + 本地队列 + 延迟分级 | 待开发 |
| R-11 | 设备不纳管导致授权流失 | 高 | 高 | 强引导、状态自检、授权流失指标、重新授权提醒 | 待开发 |
| R-12 | 全量高吞吐导致资源/流量上升 | 中 | 中 | 限流、背压、噪音过滤、批量 | 待开发 |
| R-13 | 分类映射错误 | 中 | 低 | 服务端映射 + 人工校正 + 版本化 | 待开发 |

## 12. MVP 范围与验收标准

### 12.1 范围

做：

- 全量捕获（排除本应用、系统噪音、常驻/进度通知）；
- 正文解析与 `bodyQuality` 标记；
- 软件分类映射（服务端优先，客户端兜底）；
- Room 队列 + 200–500ms 微批 HTTP + 幂等 + 退避 + 限流；
- 授权引导、运行状态页、按 App 开关；
- 敏感过滤与基础指标。

不做：

- 无障碍、Root、Shizuku（首版）；
- 会话还原；
- MDM / 远程设备管理；
- 逐 App 定制解析（只保留少量重点 App 覆盖规则）；
- 复杂后台与多租户。

### 12.2 验收标准（建议值，评审确认）

| 指标 | 目标 |
|---|---|
| 会发通知的样本 App 事件捕获率 | ≥ 95% |
| 标准通知正文完整率 | ≥ 90% |
| 端到端 P95 延迟（在线） | ≤ 1s |
| 上送成功率 | ≥ 99.5% |
| 重复上送率 | ≤ 0.1% |
| 断网恢复追平时间 | ≤ 10min |
| 72h 监听存活率 | ≥ 95% |
| 敏感内容过滤 | 测试用例 100% |
| P0/P1 缺陷 | 0 |

## 13. 测试方案与观察指标

### 13.1 测试环境与样本矩阵

| 维度 | 样本 |
|---|---|
| 机型 | 小米、华为、OPPO、vivo、原生 Android 各 1 台 |
| 系统 | Android 12 / 13 / 14 / 15 / 16 |
| App | Top 20 常用 App，覆盖社交、IM、资讯、电商、金融、办公、系统工具 |
| 网络 | Wi-Fi、4G/5G、弱网、断网、飞行模式 |
| 电源 | 正常、省电模式、低电量 |
| 安装 | 自有渠道、侧载（验证受限设置） |

### 13.2 功能测试场景

| 用例 | 场景 | 关键步骤 | 预期结果 |
|---|---|---|---|
| TC-01 | 首次授权 | 安装→引导页→系统设置授权 | 状态页显示已开启，测试通知可捕获 |
| TC-02 | 拒绝授权 | 引导页选择暂不授权 | 明确提示未开启，不产生静默失败 |
| TC-03 | 撤销授权 | 系统设置关闭通知使用权 | 状态页告警，重新授权后恢复 |
| TC-04 | 设备重启 | 重启后等待通知 | 服务自动重绑，`getActiveNotifications` 补偿有效 |
| TC-05 | 强杀进程 | 清后台/`am force-stop` | 系统重绑，队列不丢 |
| TC-06 | 聚合通知 | 群聊连续发 3 条 | 拆成 3 条，顺序正确，无重复 |
| TC-07 | 系统噪音/本应用 | 系统 UI、本应用自身通知 | 不入库、不上送，日志记录过滤原因 |
| TC-08 | 常驻/进度通知 | 音乐、下载进度 | 按规则过滤，不产生噪音 |
| TC-09 | 断网积压 | 断网发 100 条→恢复 | 按序补传，成功率达标，无重复 |
| TC-10 | 平台 5xx/超时 | Mock 平台失败 | 指数退避，恢复后成功 |
| TC-11 | 鉴权失败 | 错误 token | 暂停重试并告警，不无限重试 |
| TC-12 | 敏感内容 | 验证码、银行卡、医疗类通知 | 命中规则丢弃或脱敏，日志不打印正文 |
| TC-13 | 时间变更 | 修改系统时间/时区 | 以 `seq` 排序仍正确 |
| TC-14 | 应用升级 | 覆盖安装 | 队列与配置保留，服务正常 |
| TC-15 | 远程规则 | 下发过滤/脱敏/映射规则 | 无需发版即时生效 |
| TC-16 | 高并发 | 1 分钟 1000 条 | 不崩溃，队列可消化，内存可控 |
| TC-17 | OEM 省电策略 | 限制后台 vs 无限制 | 记录差异，给出机型引导结论 |
| TC-18 | 正文缺失 | 自定义 RemoteViews 通知 | 标记 `PARTIAL/NONE`，不阻塞上送 |
| TC-19 | 秒级延迟 | 在线发 50 条，记录端到端 | P95 ≤ 1s |
| TC-20 | 全量突发 | 30 个 App 并发通知 | 限流生效，队列不失控 |
| TC-21 | 分类映射 | 新包名/未知 App | 服务端映射生效，未知归入 `other` |
| TC-22 | 授权流失 | 安装后 24h/7d 观察 | 可统计流失率，提醒有效 |
| TC-23 | 敏感类别 | 金融/医疗/政务类通知 | 默认过滤或脱敏 |
| TC-24 | HTTP 429 | 平台限流 | 退避，不丢数据 |

### 13.3 性能与稳定性指标

| 指标 | 采集方式 | 观察点 |
|---|---|---|
| 捕获率 | 测试 App 计数 vs 实收 | 分 App、分机型 |
| 正文完整率 | `bodyQuality` 分布 | 分 App、分系统版本 |
| 上送成功率 | 服务端接收数 / 客户端成功数 | 分失败码 |
| P95 延迟 | `capturedAt` → 服务端接收时间 | 在线/弱网分开 |
| 重复率 | 服务端 eventId 去重统计 | 平台侧与客户端双向核对 |
| 队列积压 | 定时查询 Room | 峰值与恢复时间 |
| 监听存活 | 心跳/自检记录 | 24h、72h |
| 授权流失率 | 状态自检 + 服务端统计 | 安装后 24h、7d |
| 资源占用 | CPU、内存、电量 | 空闲与高峰 |
| 崩溃率 | 崩溃平台 | 按版本统计 |

### 13.4 日志关键字

| 关键字 | 含义 | 级别 |
|---|---|---|
| `NLS_CONNECTED` | 监听服务已连接 | INFO |
| `NLS_DISCONNECTED` | 监听服务断开 | WARN |
| `NLS_REBIND_REQUEST` | 主动请求重绑 | WARN |
| `PERMISSION_LOST` | 通知使用权被关闭 | ERROR |
| `NOTI_POSTED` | 收到通知（仅包名与 key） | DEBUG |
| `NOTI_FILTERED` | 命中过滤规则及原因 | DEBUG |
| `BODY_QUALITY` | 正文质量分级结果 | DEBUG |
| `MSG_DIFF` | 聚合通知差量结果 | DEBUG |
| `ENQUEUE_OK` / `ENQUEUE_FAIL` | 入队结果 | INFO / ERROR |
| `MICRO_BATCH_FLUSH` | 微批触发及条数 | INFO |
| `UPLOAD_SUCCESS` | 上送成功及耗时 | INFO |
| `UPLOAD_FAILED` | 上送失败及错误码 | WARN |
| `UPLOAD_RETRY_EXHAUSTED` | 重试耗尽 | ERROR |
| `QUEUE_BACKLOG` | 积压数量与最老记录时长 | WARN |
| `RATE_LIMITED` | 触发客户端限流或平台 429 | WARN |
| `CATEGORY_MAPPED` | 分类映射结果 | DEBUG |
| `AUTH_LOST` | 授权失效 | ERROR |
| `SENSITIVE_DROPPED` | 敏感内容被丢弃（不打印正文） | INFO |

日志要求：正文一律脱敏或只打印 hash；禁止打印完整通知内容。

### 13.5 本地 DB / 服务端监控命令

客户端本地队列：

```bash
# 查看通知使用权绑定情况
adb shell settings get secure enabled_notification_listeners

# 测试环境临时授予监听权限
adb shell cmd notification allow_listener com.example.app/.listener.NotificationListener

# 查看服务是否在运行
adb shell dumpsys activity services com.example.app

# 导出数据库后本地查询
adb exec-out run-as com.example.app cat databases/notify.db > notify.db
sqlite3 notify.db "SELECT status, COUNT(*) FROM notification_queue GROUP BY status;"
sqlite3 notify.db "SELECT body_quality, COUNT(*) FROM notification_queue GROUP BY body_quality;"
sqlite3 notify.db "SELECT COUNT(*), MIN(created_at), MAX(created_at) FROM notification_queue WHERE status='PENDING';"
```

服务端（如使用 Redis / MySQL，按实际平台调整）：

```bash
# Redis 队列与指标
redis-cli LLEN notify:upload:queue
redis-cli GET notify:metrics:success_rate
redis-cli GET notify:metrics:duplicate_rate
redis-cli GET notify:metrics:p95_latency

# MySQL 入库与延迟
SELECT status, COUNT(*) FROM notify_event GROUP BY status;
SELECT body_quality, COUNT(*) FROM notify_event GROUP BY body_quality;
SELECT PERCENTILE_CONT(0.95) WITHIN GROUP (ORDER BY latency_ms) FROM notify_event WHERE created_at > NOW() - INTERVAL 1 HOUR;
SELECT COUNT(*) FROM notify_event WHERE event_id IN (SELECT event_id FROM notify_event GROUP BY event_id HAVING COUNT(*) > 1);
```

### 13.6 回归检查清单

- [ ] 通知使用权开启，状态页展示正确
- [ ] 全量模式下噪音过滤生效
- [ ] 聚合通知拆条正确、无重复
- [ ] 正文缺失标记正确，不阻塞上送
- [ ] 秒级微批与 429 退避正常
- [ ] 分类映射正确，未知 App 归入 `other`
- [ ] 断网积压与恢复补传正常
- [ ] 重启、强杀、升级后服务恢复
- [ ] 授权撤销有告警，重新授权可恢复
- [ ] 授权流失可统计
- [ ] 敏感内容过滤生效，日志无明文正文
- [ ] 平台 5xx/超时/鉴权失败处理正确
- [ ] 远程配置即时生效
- [ ] 队列 TTL 清理正常
- [ ] 电量、内存、CPU 无明显异常
- [ ] 卸载后本地数据清理
- [ ] 灰度开关可关闭采集

### 13.7 缺陷分级与准出

| 级别 | 定义 | 准出要求 |
|---|---|---|
| P0 | 数据丢失、敏感泄露、无法启动 | 必须修复 |
| P1 | 主要功能不可用、上送持续失败 | 必须修复 |
| P2 | 特定机型/特定 App 异常，有绕行方案 | 可带条件上线 |
| P3 | 体验与文案问题 | 可排期 |

## 14. 决策状态与剩余待确认

### 14.1 已确认

| ID | 问题 | 决策 |
|---|---|---|
| Q-01 | App 范围 | 全量（所有会发系统通知的 App） |
| Q-02 | 采集内容 | 必须正文；聚合通知拆条 |
| Q-03 | 平台协议 | HTTP |
| Q-04 | 设备管理 | 不纳管，仅安装 |
| Q-05 | 实时性 | 秒级 |

### 14.2 剩余待确认

| ID | 待确认 | 影响 | 状态 |
|---|---|---|---|
| Q-06 | HTTP 端点、鉴权、批量上限、响应码、字段映射 | 阻塞接口开发 | 草案已出（见 API 契约 v0.1 §11 API-Q1–Q9），待平台评审 |
| Q-07 | 分发渠道与是否上架应用商店 | 影响合规与安装成功率 | 待确认 |
| Q-08 | 敏感类别/关键词过滤清单与留存期限 | 影响合规与数据可用性 | 草案已出（见数据字典 §5.3、API 契约 §5），待法务确认 |
| Q-09 | 是否允许“无障碍增强模式”补正文（默认关闭） | 影响正文完整率与审核风险 | 待确认（技术依据：Android 9+ Accessibility 通知事件不可靠，见 §7.1） |
| Q-10 | “全量”的排除项：系统应用、本应用、常驻/进度通知 | 影响噪音与吞吐 | 草案已出（见数据字典 §5.3），待业务确认 |

## 15. 变更记录

| 版本 | 日期 | 变更内容 | 作者 | 状态 |
|---|---|---|---|---|
| v0.1 | 2026-10-26 | 初稿：可行性结论、方案对比、技术选型、测试方案 | — | 草稿 |
| v0.2 | 2026-10-26 | 确认全量、正文、HTTP、秒级、设备不纳管；补充 HTTP 微批契约、正文质量分级、全量风险与测试用例 | — | 已确认（有条件） |
| v0.3 | 2026-10-27 | 补充配套文档：HTTP 接口契约、数据字典、测试计划；Q-06/Q-08/Q-10 状态更新为草案已出 | — | 已确认（有条件） |
| v0.4 | 2026-10-27 | 合并外部方案比对：新增 §7.1 比对结论；补充 §6.5 NLS 接入实现要点、§6.4 授权检测与断连重绑策略、§6.2 安全界面边界；§7 Accessibility 补充 Android 9+ 限制；Q-09 补充技术依据 | — | 已确认（有条件） |

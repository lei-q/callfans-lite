# Remote Control（项目遥控器）模块文档

> 与《场外遥控器设计方案 v3.0》(`callfans-standard-场外遥控器设计方案.md`) 对齐。

## 概述

项目遥控器是一个独立页面，用于远程控制直播项目中的设备行为。通过 WebSocket 与服务端 `RemoteControlWebSocketHandler` 全双工通信：建连即推送项目概览，可发送遥控器指令（点赞/评论/关注/转发/收藏/硬核），服务端同步返回受理确认、异步推送执行结果。

## 入口

```
/remote-control?projectId={id}&i18n={locale}
```

- `projectId` 为必填参数
- `i18n` 为国际化标识（可选，缺失/非法时回退 `zh-CN`），支持 `zh-CN` / `en-US` / `zh-TW` / `th-TH` / `vi-VN`
- 该页面在路由白名单中，无需登录即可访问

> ⚠️ **接口说明**：指令执行与项目概览均走 WebSocket（`useRemoteControlWebSocket`）。HTTP 层仅保留 `getProjectInfo` 作为「建连前项目名兜底」（当前为模拟数据），对接真实接口时替换 `apps/web-ele/src/api/core/remoteControl.ts` 内的实现即可。

## 国际化（自建 i18n）

本页面为独立页面，其国际化**不依赖框架内的现有 i18n 词典与 locale**，而是：

1. 由 URL 参数 `i18n` 驱动（如 `?i18n=en-US`）
2. 在模块内自建一份独立的多语言词典：`views/remote-control/i18n.ts`
3. 通过 `useRemoteControlI18n()` 提供 `t(key, params)` / `kindLabel(kind)` / `locale`
4. `locale` 归一化后同时用于指令记录的时间格式化

词典目前覆盖 5 种语言。如需新增语言或文案 key，修改独立字典文件 `views/remote-control/i18n-dictionary.ts`（`zhCN` 为 key 基准），并同步补齐 `RemoteControlLocale` 与各语言字典。

## 目录结构

```
apps/web-ele/src/
├── views/remote-control/
│   ├── index.vue                      # 主容器（校验 projectId + 组合子组件 + 初始化自建 i18n + store.connect）
│   ├── i18n.ts                        # 自建 i18n 逻辑层（useRemoteControlI18n / normalizeRemoteControlLocale）
│   ├── i18n-dictionary.ts             # 自建多语言词典（5 语言，zhCN 为 key 基准）
│   ├── project-header/index.vue       # 项目信息 + 设备在线 + 直播间状态 + 水位 + 刷新（project_overview）
│   ├── status-bar/index.vue           # 顶部通知状态栏（notice）
│   ├── generic-events/index.vue       # 临时动作选择 + 执行按钮
│   ├── instruction-records/index.vue  # 指令记录 + 执行结果（remote_result）
│   └── confirm-dialog/index.vue       # 确认弹窗
├── store/modules/remoteControl.ts     # Pinia Store（管理 WS 生命周期、project_overview/ack/result 状态）
├── composables/useRemoteControlWebSocket.ts  # WebSocket Composable（协议类型 + remote_issue/refresh）
└── api/core/remoteControl.ts          # API 模块（当前仅 getProjectInfo 模拟数据）
```

## 数据流

```
用户访问 /remote-control?projectId=101&i18n=zh-CN
        ↓
index.vue: 校验 projectId → store.connect(pid) → 连接 WS → 建连自动推 project_overview
        ↓
store 内 useRemoteControlWebSocket.onmessage → 按 type 分发:
  project_overview    → applyProjectOverview (项目名/设备统计/直播间/水位)
  remote_issue_ack    → handleAck (受理确认提示 + 记录)
  remote_result       → handleResult (执行结果记录，点对点)
        ↓
ProjectHeader / StatusBar / GenericEvents / InstructionRecords 组件响应式展示
```

## 核心功能

### 1. projectId 校验

页面加载时从 `route.query.projectId` 读取参数，若缺失则显示错误提示并阻止加载。

### 2. 指令提交（WebSocket remote_issue）

用户选择动作（LIKE/COMMENT/FOLLOW/FORWARD/COLLECT/YH），填写设备数量或内容后点击执行：

1. 弹出确认弹窗
2. 确认后 `store.execute()` 生成 `requestId`（`req-YYYYMMDD-NNN`）
3. 通过 WS 发送 `{type:"remote_issue", requestId, payload:{action, deviceCount, content?}}`
4. 按钮进入 loading 状态，防止重复点击
5. 受理确认（`remote_issue_ack`）与执行结果（`remote_result`）由 WS 推送反馈

### 3. 项目概览（project_overview）

连接建立即推送一次项目概览，其后每 30s 后端定时推送，也可通过 `refresh` 主动刷新：

- 项目名 / 项目状态
- 设备在线数 / 总数 / 空闲 / 活跃
- 直播间状态（LIVE/OVER/UNKNOWN）
- 当前水位 / 目标水位

`ProjectHeader` 右上角提供刷新按钮，点击发送裸字符串 `refresh`。

### 4. 执行结果（remote_result）

任务进入终态时后端点对点推送 `remote_result`，`InstructionRecords` 底部展示成功/失败状态、设备与完成时间。

## 组件 Props

### ProjectHeader

| Prop | Type | 说明 |
|---|---|---|
| projectId | string | 项目 ID |
| projectName | string | 项目名称 |
| projectStatus | string | 项目状态（EXECUTING/FINISHED/...） |
| onlineCount | number | 设备在线数 |
| totalDevices | number | 设备总数 |
| idleCount | number | 空闲设备数 |
| activeCount | number | 活跃设备数 |
| liveRoomStatus | string | 直播间状态（LIVE/OVER/UNKNOWN） |
| liveRoomIsOver | boolean | 直播间是否结束 |
| currentWaterLevel | number | 当前水位 |
| targetWaterLevel | number | 目标水位 |

| Event | 说明 |
|---|---|
| refresh | 发送 refresh 刷新项目概览 |

### StatusBar

| Prop | Type | 说明 |
|---|---|---|
| notice | string | 顶部通知文案 |

### GenericEvents

| Prop | Type | 说明 |
|---|---|---|
| kind | RemoteControlAction | 当前动作（LIKE/COMMENT/FOLLOW/FORWARD/COLLECT/YH） |
| range | string | 设备数量 |
| comment | string | 内容文本（COMMENT 时） |
| loading | boolean | 执行中状态 |
| disabled | boolean | 按钮是否禁用 |

| Event | 说明 |
|---|---|
| update:kind | 切换动作 |
| update:range | 更新设备数量 |
| update:comment | 更新内容文本 |
| execute | 执行事件 |

### ConfirmDialog

| Prop | Type | 说明 |
|---|---|---|
| visible | boolean | 弹窗是否可见 |
| pending | PendingAction \| null | 待确认的指令 |

| Event | 说明 |
|---|---|
| confirm | 确认执行 |
| cancel | 取消 |

## Store 状态

| 状态 | 类型 | 说明 |
|---|---|---|
| projectId | string | 当前项目 ID |
| projectName | string | 项目名称 |
| projectStatus | string | 项目状态 |
| onlineCount / totalDevices | number | 设备在线数 / 总数 |
| idleCount / activeCount | number | 空闲 / 活跃设备数 |
| liveRoomStatus / liveRoomIsOver | string / boolean | 直播间状态 / 是否结束 |
| currentWaterLevel / targetWaterLevel | number | 当前 / 目标水位 |
| action | RemoteControlAction | 当前选中动作 |
| range | string | 设备数量 |
| content | string | 内容文本 |
| executeLoading | boolean | 执行按钮 loading |
| records | string[] | 指令记录 |
| results | RemoteResultRecord[] | 执行结果（remote_result） |
| notice | string | 顶部通知文案 |

Store 同时暴露 `connect(pid)` / `refreshOverview()` / `execute()` / `reset()` 管理 WS 生命周期。

## 协议（对齐 v3.0）

### 端点

```
ws://host:13200/ws/remote-control/{locale}/{projectId}
```

### 客户端 → 服务端

| 消息 | 说明 |
|---|---|
| `{type:"remote_issue", requestId, payload:{action, deviceCount, content?}}` | 发遥控器指令 |
| 裸字符串 `refresh` | 刷新项目概览 |

### 服务端 → 客户端

| type | 说明 |
|---|---|
| `project_overview` | 项目概览（建连自动推 / 30s 定时推 / refresh 触发） |
| `remote_issue_ack` | 指令受理确认（同步返回） |
| `remote_result` | 指令执行结果（异步推送，点对点） |
| `{error}` | 错误帧 |

## API 端点

> HTTP 层仅 `getProjectInfo` 作为建连前兜底（当前为模拟数据）。

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/social/remote-control/project/:id` | 获取项目信息（兜底） |
| WS | `ws://.../ws/remote-control/:locale/:projectId` | 全双工通信（概览 + 指令 + 结果） |

## 待对接事项

1. **WebSocket URL**：本地开发默认 `ws://test.callfansai.cn/ws/remote-control/:locale/:projectId`，正式/测试环境按 `wss://{host}/ws/remote-control/:locale/:projectId`
2. **API 响应格式**：需与后端确认 `getProjectInfo` 返回的数据结构（当前为模拟数据）
3. **动作映射**：`LIKE/COMMENT/FOLLOW/FORWARD/COLLECT/YH` 与后端 `EventTypeEnum` 保持一致，有新增动作时同步 `RemoteControlAction` 与 `eventKinds`、`i18n kindLabel`

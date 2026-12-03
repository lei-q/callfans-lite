# VMAOS WebRTC 云机投屏接入说明

本文汇总 **VMAOS WebRTC 云机投屏** 的实现、接入方式、能力边界与排错要点。

- 分支：`test`
- 依赖：`@vmaos/webrtc-sdk@0.3.0`
- 调试页面：`/vmaos-demo`（路由白名单，无需登录）
- 低层组件：`apps/web-ele/src/components/Vmaos/index.vue`
- 业务接入点：`apps/web-ele/src/components/Scrcpy/WebAdb/index.vue`

---

## 1. 功能概述

云机投屏被抽成与 `components/WebAdb` 同层级的**低层播放器组件**，由上层「设备卡片（`Scrcpy/WebAdb`）」自动选择通道。判定依据（任一命中即为云机）：

| 判定字段 | 取值 | 说明 |
| --- | --- | --- |
| `chipCode` | `'CLOUD_PHONE'` | **当前接口真实可用的依据** |
| `deviceType` | `'CLOUD'` | 后端后续补充字段，先做兼容 |

命中 → VMAOS（`components/Vmaos/index.vue`）；`'REAL'` / 其他 chipCode / 未设置 / 未知 → ADB（`components/WebAdb/index.vue`，原有逻辑不变）。

取票据支持两种方式：

1. **手动票据模式**：直接粘贴后端返回的 connection-ticket JSON，跳过后端接口，适合独立调试。
2. **后端取票模式**：前端传设备 ID 列表，调用 social 接口换取短期 connection-ticket，再初始化 WebRTC。

连接成功后由 SDK 负责画面渲染、鼠标/触摸、键盘输入（含中文）、分辨率自适应。

---

## 2. 目录结构

```text
components/Vmaos/
├── index.vue            # 低层云机播放器（遮罩、状态提示、生命周期、defineExpose）
├── useVmaosSdk.ts       # SDK 生命周期、事件映射、只读切换、连接竞态
├── useVmaosTicket.ts    # 设备 ID 规范化 + 票据获取 → connectConfig
├── types.ts             # VmaosConnectionState / VmaosDevice / VmaosViewerExposed
└── constants.ts         # CLOUD / REAL 标识、兜底尺寸、键盘容器类名

components/Scrcpy/WebAdb/
├── utils/viewer-kind.ts # resolveViewerKind()：deviceType → 'adb' | 'vmaos'
├── utils/device.ts      # mergeDeviceDetail() 保护 deviceType 不被详情覆盖
├── FooterBtn/index.vue  # 增加 mode: 'adb' | 'vmaos'
└── index.vue            # 双通道渲染与能力门控

views/VmaosDemo/index.vue # 调试页：手动票据 / 后端取票
```

其余相关文件：

| 文件 | 说明 |
| --- | --- |
| `apps/web-ele/src/api/core/cloud.ts` | connection-ticket 请求/响应类型与 API 封装 |
| `apps/web-ele/src/api/core/vmaos-ticket.ts` | 票据提取、校验、转换为 SDK `connectConfig` |
| `apps/web-ele/src/constants/auth.ts` | `VMAOS_DEMO_PATH` 与路由白名单 |
| `apps/web-ele/src/router/routes/core.ts` | 注册 `VmaosDemo` 路由（`hideInMenu: true`） |

---

## 3. 架构与数据流

```text
Scrcpy/WebAdb/index.vue
  ├─ viewerKind = resolveViewerKind({ ...props.device, ...webAdbDevice })
  ├─ 'vmaos' → <Vmaos :device="webAdbDevice" :readonly="!isLarge && !allowSmallControl" />
  └─ 'adb'   → <WebAdb ... />（原参数、原事件完全不变）

Vmaos/index.vue
  └─ useVmaosSdk()
       ├─ useVmaosTicket.resolveVmaosConnectConfig()
       │    ├─ manualTicket 优先 → toConnectConfig(ticket)
       │    └─ 否则 postDeviceCloudConnectionTicketApi([deviceId])
       │         → extractTicketFromSocialResponse() → toConnectConfig()
       └─ new WebRtcSdk({ mountedElement, connectConfig, disabled: false, ... }).init()

VmaosDemo/index.vue
  ├─ 手动票据：粘贴 JSON → 解析/校验 → RawVmaosTicket
  └─ 后端取票：设备 ID(string) → <Vmaos :device="{ deviceId, deviceType: 'CLOUD' }" />
```

social 接口成功码为 `200`（不是默认的 `200000000`），响应拦截器已统一处理。

---

## 4. 关键文件说明

### 4.1 `api/core/cloud.ts`

```ts
postDeviceCloudConnectionTicketApi(deviceIds: string[], durationMs = 300000)
```

请求体：

```json
{
  "deviceIds": ["2117450746055131138"],
  "durationMs": 300000
}
```

注意：`deviceIds` **必须是字符串数组**，原因见第 7.1 节。

### 4.2 `api/core/vmaos-ticket.ts`

- `extractTicketFromSocialResponse(responseData)`：从 social 响应中提取 `data.main.ticket`，兼容 `data.ticket` / `data` 两种层级，并校验 `code === 200`。
- `toConnectConfig(ticket, options)`：完成字段映射与校验。

| ticket 字段 | connectConfig 字段 |
| --- | --- |
| `turnServerUris` | `hostTurn` |
| 无 | `spareTurn: []` |
| 无 | `signAgain: false` |
| 无 | `enableLogger: false` |

同时校验：`signalServerUrl` 必须为 `ws://` 或 `wss://`；`turnServerUris` 必须为非空字符串数组；`expiresAt` 必须可解析且未过期（调试时可用 `skipExpiry`）。

### 4.3 `components/Vmaos/useVmaosTicket.ts`

```ts
normalizeDeviceId(value: unknown): string
resolveVmaosConnectConfig(deviceId?, manualTicket?): Promise<ConnectConfig>
```

- `normalizeDeviceId`：number 必须通过 `Number.isSafeInteger` 校验，否则抛出「精度已丢失」；空值/非法类型直接抛错。
- `resolveVmaosConnectConfig`：手动票据优先，否则后端取票。**不做任何缓存**，每次调用都取新票（票据一次性，`localStorage` / `sessionStorage` / URL 均不落盘）。

### 4.4 `components/Vmaos/useVmaosSdk.ts`

输入为取值函数（`device()` / `manualTicket()` / `readonly()`）与 `containerRef`，输出：

`connect` / `reconnect` / `destroy` / `destroyClient` / `applyReadonly` / `goBack` / `goHome` / `goTask` / `enableAudio` / `disableAudio` / `connectionState` / `deviceSize` / `sdk`。

设计要点：

- **SDK 构造固定 `disabled: false`**，`enabledIMEKeyboard: !readonly`。`disabled` 是只读构造项，若按 `readonly` 传入，切回可交互后将无法恢复键盘输入。
- **只读切换不重建 SDK、不重取票据**：`applyReadonly(true)` 执行 `closeIMEKeyboard()` + `disableAudio()` + 派发一次 `pointerleave`（摘除 SDK 内部残留的 document keydown 监听）；`applyReadonly(false)` 执行 `openIMEKeyboard()` + `enableAudio()`。
- **只读静音兜底**：SDK 的 `RemoteVideoController` 会注册 `document click` 并在任意点击时无条件把 `video.muted` 置为 `false`（自动播放策略的常规做法）。只读态额外注册一个**后注册**的 `document click` 监听把 `video` 压回静音，否则点一下页面就会出声。
- **连接竞态**：内部递增序号，`await` 期间被取代的请求直接丢弃结果；`destroy()` 同样递增序号，避免迟到事件回写状态。
- **错误路径保留 `error` 状态**，`destroy()` 才复位为 `idle`。
- 不注册 Vue 生命周期钩子、不弹 `ElMessage`（错误经 `onError` 交给组件）。

### 4.5 `components/Vmaos/index.vue`

#### Props

| 名称 | 类型 | 默认值 | 说明 |
| --- | --- | --- | --- |
| `device` | `VmaosDevice` | - | 云机设备；仅提供 `deviceId` 时走后端取票 |
| `manualTicket` | `RawVmaosTicket` | - | 手动票据，传入后跳过后端接口 |
| `autoConnect` | `boolean` | `true` | 挂载后是否自动连接 |
| `readonly` | `boolean` | `true` | 只读模式：显示遮罩拦截鼠标/触摸，并关闭键盘与音频 |

#### Emits

| 事件 | 参数 | 说明 |
| --- | --- | --- |
| `connection-state` | `'idle' \| 'loading' \| 'ready' \| 'error'` | 连接状态变化 |
| `aspect-ratio-change` | `number` | 画面宽高比变化（width / height） |
| `error` | `Error` | 连接或初始化失败 |

#### Expose

| 方法/属性 | 说明 |
| --- | --- |
| `reconnect()` | 重新获取票据并连接 |
| `destroy()` | 销毁 SDK 实例并复位状态 |
| `destroyClient()` | 与 WebAdb 对齐的别名 |
| `goBack()` / `goHome()` / `goTask()` | 导航键 |
| `enableAudio()` / `disableAudio()` | 音频开关 |
| `connectionState` | 当前连接状态（getter） |

#### 生命周期

- `onMounted`：满足条件时自动连接。
- `onActivated`：**仅在曾经 `onDeactivated` 后**才重连。KeepAlive 下首次挂载会同时触发 `onMounted` 与 `onActivated`，若不加这个守卫会连取两张一次性票据。
- `onDeactivated` / `onBeforeUnmount`：销毁 SDK。
- `watch(readonly)`：只走 `applyReadonly`，不重连。
- `watch(device.deviceId)` / `watch(manualTicket)`：变化时重连。

> 注意：`onDeactivated` 销毁意味着**切走 Tab 再回来会重新取票 + 重连**。这是当前取舍；若要优化需引入连接保活或快照能力。

### 4.6 `components/Scrcpy/WebAdb/utils/viewer-kind.ts`

```ts
resolveViewerKind(device?: Record<string, any> | null): 'adb' | 'vmaos'
```

判定顺序：

1. `chipCode` 归一化（去空白 + 转大写）后等于 `'CLOUD_PHONE'` → `'vmaos'`；
2. 否则 `deviceType` 等于 `'CLOUD'` → `'vmaos'`；
3. 其余一律回退 `'adb'`，保证真机行为不因新增字段改变。

`CLOUD_PHONE` 优先级更高：即使同时带 `deviceType: 'REAL'`，只要 chipCode 命中就按云机处理。

> 说明：云机走 `loadDeviceDetailAndPatch` 时**不请求** `getDeviceDetailApi`，因此判定主要依赖列表行携带的 `chipCode`。若某个入口的列表行没有 `chipCode`，会先做一次详情请求再识别（详情回填后 `viewerKind` 自动切换），属可自愈的兜底路径。

### 4.7 `components/Scrcpy/WebAdb/index.vue` 的能力门控

云机（`isVmaosDevice`）下：

| 位置 | 行为 |
| --- | --- |
| `loadDeviceDetailAndPatch` | 跳过 `getDeviceDetailApi`，直接用列表行回填 |
| `refreshSuccess` / `handleReconnect` / `runByName('REFRESH')` | 走 `vmaosRef.reconnect()` |
| `setScrcpyHD` / `syncConnectionMode` | 直接 return（无画质切换、无快照） |
| `loadDeviceAppList` | 直接 return（云机无 deviceIp） |
| `handleMessageSent` | 直接 return（云机不参与群控） |
| `handlePressKey` | 映射 `AndroidBack/Home/AppSwitch` → `goBack/goHome/goTask` |
| `HoverHeader` | 不渲染 |
| 验证码行 / 更多下拉 | 不渲染 |
| 小屏遮罩 `.mask` | 不渲染（由 `Vmaos` 自身遮罩负责，避免两层重叠拦截） |
| 设备信息悬浮提示 | 过滤 `deviceIp` 列 |
| 占位文案 | 只区分 `OFFLINE` / 连接中，不出现「无连接 IP」 |
| `FooterBtn` | `mode="vmaos"`，仅返回/主页/任务三个键 |

其余入口（截图、设置、应用列表、文件管理、相机二维码、HD、群控）在云机下**不存在 UI 入口**；若被外部 API 调用，因 `webAdbRef` 为空而自然 no-op。

> 注意：`showDeviceIp` **没有**按设备强制关闭。它同时控制小屏额头里的 IP 行**和**设备昵称，强制关掉会连昵称一起隐藏。云机没有 `deviceIp`，`v-if="webAdbDevice.deviceIp"` 本身就不会渲染 IP 行。

---

## 5. 使用方式

### 5.1 安装依赖并启动

```bash
pnpm install
pnpm dev
```

默认开发端口为 `5999`，路由使用 `createWebHistory`（未开启 hash 模式）：

```text
http://localhost:5999/vmaos-demo
```

### 5.2 在业务中复用组件

```vue
<script setup lang="ts">
import Vmaos from '#/components/Vmaos/index.vue';
</script>

<template>
  <div style="width: 360px; height: 640px">
    <!-- 需要操作云机时必须传 :readonly="false" -->
    <Vmaos
      :device="{ deviceId: '2117450746055131138', deviceType: 'CLOUD' }"
      :readonly="false"
      @connection-state="(s) => console.log(s)"
    />
  </div>
</template>
```

### 5.3 安全要求

- AK/SK 只能放在后端，前端只接收短期 connection-ticket。
- 票据一次性消费、短期有效，不要写入 URL、日志或 localStorage。
- 生产环境必须使用 HTTPS / WSS。
- `/vmaos-demo` 当前在路由白名单中，仅用于联调；上线前应移除白名单或增加权限控制。

---

## 6. 调试页面操作步骤

1. 打开 `http://localhost:5999/vmaos-demo`。
2. 选择模式：
   - 手动票据：粘贴后端返回的完整 JSON，点击「重连」。
   - 后端取票：输入 19 位设备 ID，点击「重连」。
3. 状态变为 `ready` 后，可直接点击/滑动画面，悬停后使用键盘输入。
4. 断线或票据过期后点击「重连」重新获取票据。

---

## 7. 两个关键问题的处理

### 7.1 设备 ID 精度丢失（雪花 ID）

设备 ID 是 19 位雪花 ID，例如 `2117450746055131138`，大于 `Number.MAX_SAFE_INTEGER`（`9007199254740991`）。

错误做法：

```vue
<input v-model="deviceId" type="number" />
```

Vue 3 对 `type="number"` 的 `v-model` 会自动执行 `looseToNumber`，值在进入业务代码前就已经变成不精确的 Number：

```text
输入:        2117450746055131138
Number():    2117450746055131100
toString():  "2117450746055131100"
```

此时再把 API 类型改成 `string[]` 或调用 `.toString()` 都无法恢复精度。

正确做法：

- 输入框使用 `type="text"` + `inputmode="numeric"`
- 全链路以 `string` 传递
- `normalizeDeviceId` 对「以 number 传入且非安全整数」的情况直接抛错，避免静默发送错误 ID

### 7.2 只读与可交互的切换

SDK 内部实现要点：

- `MouseTouchControl` 的 pointer 事件直接绑定在 `<video>` / `<canvas>` 上，**没有 `disabled` 选项**，遮罩是拦截鼠标/触摸的唯一手段。
- `KeyboardControl.disabled` 只影响 `pointerenter`（是否聚焦 IME 输入框），且**是构造参数**，运行期不可改。
- `enabledIMEKeyboard` 决定构造时是否创建隐藏的 IME `textarea`；运行期可用 `openIMEKeyboard()` / `closeIMEKeyboard()` 增删。

因此当前做法是：

```ts
disabled: false,              // 固定关闭，保证切回可交互后能恢复输入
enabledIMEKeyboard: !readonly // 仅决定首次构造时是否立即建 IME
```

只读切换只操作 IME 与音频，并通过遮罩拦截指针，**不重建 SDK、不重取票据**。

只读态还叠加了一层音频兜底：SDK 会在任意 `document click` 上无条件解除 `video` 静音，必须用一个后注册的监听压回去（详见 4.4）。

---

## 8. 与官方 vanilla 示例的差异

参考示例：`D:\project\vmaos-samples\webrtc-sdk-samples\vanilla`

| 能力 | 官方示例 | 当前实现 |
| --- | --- | --- |
| 点击 / 滑动 / 滚轮 | 支持 | 支持（`:readonly="false"`） |
| 中文等输入法输入 | 支持 | 支持（`enabledIMEKeyboard: true`） |
| 返回 / 主页 / 任务 | 支持 | 支持（`FooterBtn mode="vmaos"`） |
| 音频开 / 关 | 支持 | 随 `readonly` 自动切换，暂无独立开关 |
| `Ctrl+V` 粘贴文本 | 支持（自定义 `paste` 监听） | 暂不支持（SDK 内置键盘无 paste） |
| 本地摄像头 | 支持 | 未接入 |

SDK 已提供但尚未暴露为 UI 的能力：

```ts
sdk.goBack();
sdk.goHome();
sdk.goTask();
sdk.enableAudio();
sdk.disableAudio();
sdk.sendClipboardData(text);
```

---

## 9. 验证情况

- `cloud.ts` / `vmaos-ticket.ts` / `components/Vmaos/*` / `Scrcpy/WebAdb/index.vue` / `VmaosDemo/index.vue` 通过 `vue-tsc` 类型检查。
- 19 位设备 ID 已改为全程 string，`Number` 精度问题已消除。
- `resolveViewerKind` 解析（chipCode / deviceType 双信号）、`mergeDeviceDetail` 的 `chipCode` 与 `deviceType` 保护、票据解析、`applyReadonly` 调用顺序、`FooterBtn` 模式均有单测覆盖。
- 真实云机连接与端到端交互仍需在浏览器中做一次点击/滑动/输入回归。

---

## 10. 后续可扩展项

- 小屏快照能力：当前云机小屏只能常连（SDK 无 `switchToSnapshot`），大面积列表页会占用大量 WebRTC 会话。
- 连接保活：`onDeactivated` 现在会销毁连接，切 Tab 回来会重新取票。
- 云机群控：需要先解决无 `deviceIp` 的寻址问题。
- 增加返回/主页/任务之外的控制按钮（音量、粘贴、音频独立开关）。
- 接入本地摄像头能力（`startCamera` / `switchCamera` / `stopCamera`）。
- 将调试页从白名单移除，改为受权限控制的正式页面。

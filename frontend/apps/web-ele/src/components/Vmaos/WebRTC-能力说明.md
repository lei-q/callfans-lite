# WebRTC 云机能力说明（@vmaos/webrtc-sdk 0.3.2）

> 面向本项目使用：`apps/web-ele/src/components/Vmaos`（单控）+ `apps/web-ele/src/composables/useGroupSession.ts`（群控）。
> 内容来源：SDK 的 `dist/**/*.d.ts` 与实际调用代码。

---

## 1. 两种形态

| 形态 | 客户端 | 说明 |
| --- | --- | --- |
| 单控 | `WebRtcSdk` | 一台设备一路真实 WebRTC 连接（视频 + 数据通道 + 可选音频） |
| 群控 | 1 路 `WebRtcSdk`（主控）+ N 个 `ControlGroupClient`（从控） | 从控只建立信令 WebSocket，不建 RTCPeerConnection；主控输入通过 `ControlGroupClient.sendData` 下发，从控画面用截图接口轮询 |

群控的从控**没有视频通道**，所以画面只能靠 `screenshot-token` 截屏，帧率受服务端限制（本项目按约 2 帧/秒轮询）。

---

## 2. 初始化

```ts
import { WebRtcSdk } from '@vmaos/webrtc-sdk';

const sdk = new WebRtcSdk({
  mountedElement: containerEl,
  connectConfig: {
    signalServerUrl,      // 信令地址
    roomId,               // 房间（由 connection-ticket 返回）
    token,                // 一次性票据
    isGroup,              // 是否群控房间
    // mainRoomIdOfGroup / subRoomIdsOfGroup / mainCloudMyId 群控时使用
  },
  cloudDeviceSize: { width: 720, height: 1280 }, // 云端分辨率兜底
  cursorType: 0,                                 // CursorType：0 默认 / 1 圆圈 / 2 三角
  videoAngle: 0,                                 // 视频旋转角度
  isGroup: false,
  enabledIMEKeyboard: true,                      // 中文输入（IME）
  disabled: false,                               // 只读：不注册鼠标/键盘监听
  enabledDecode: true,
});

sdk.init();
sdk.startConnection();
```

票据来自后端 `connection-ticket`（单控）或 `group-connection-ticket`（群控主控 + 从控 roomTokens）。票据一次性，切换主控/重连必须重新申请。

---

## 3. 方法与功能清单

### 3.1 连接与生命周期

| 方法 | 说明 |
| --- | --- |
| `init()` | 初始化播放容器 |
| `startConnection()` | 建立连接 |
| `destroy()` | 销毁（释放 PC / 数据通道 / 音频元素） |
| `setCloudDeviceSize(size)` | 更新云端分辨率（坐标换算用） |

### 3.2 导航与系统操作

| 方法 | 说明 |
| --- | --- |
| `goBack()` | 返回（Android keycode 4） |
| `goHome()` | 主页（keycode 3） |
| `goTask()` | 任务/最近应用（keycode 187） |
| `switchToGestureNavigation()` | 切换手势导航 |
| `switchToThreeButtonNavigation()` | 切换三键导航 |
| `refreshClarity()` | 重新请求清晰度 |

### 3.3 画面与摄像头

| 方法 | 说明 |
| --- | --- |
| `setVideoAngle(angle)` / `getVideoAngle()` | 本地播放角度 |
| `setStreamAngle(angle)` | 云端推流角度 |
| `startCamera(opts)` / `stopCamera()` / `switchCamera(opts)` | 云机使用本机摄像头（只采集视频，**不会申请麦克风**） |
| `changeLevel(level)` | 清晰度 1=流畅 / 2=标准 / 3=高清 |

### 3.4 音频（重点）

| 方法 | 说明 |
| --- | --- |
| `enableAudio()` | 打开云端音频（下发 `ActionCommandEvent{ action: ACTION_CONTROL_AUDIO, value: ENABLE }`） |
| `disableAudio()` | 关闭云端音频（同上，`DISABLE`） |

**结论：SDK 只提供「音频开 / 关」，没有音量大小 API；但 0.3.1 起可直接用 `volumeUp()` / `volumeDown()` 按音量键（见 3.6）。**

如果业务需要精确设置音量，可继续用下面的方式：

1. **调设备音量（推荐）**：`sendChannelData(ChannelDataType.ActionInput, new KeyEventData(24 /* VOLUME_UP */, 0))`，`25` 为 `VOLUME_DOWN`。这与在云机里按音量键完全等价，走现有数据通道（0.3.1 的 `volumeUp/volumeDown` 就是它）。
2. 调本地播放音量：SDK 内部有 `<audio class="webrtc-audio">` 元素，但未公开；强行操作 `audioElement.volume` 属于内部实现依赖，不建议。

> 音频元素默认 `autoplay + muted`，需要用户手势后才会真正出声（浏览器自动播放策略），所以 `enableAudio()` 最好由点击事件触发。

### 3.5 剪贴板与输入法

| 方法 | 说明 |
| --- | --- |
| `sendClipboardData(text)` | 本机 → 云机剪贴板 |
| `openIMEKeyboard()` / `closeIMEKeyboard()` | 打开/关闭云机输入法 |

云机 → 本机剪贴板通过数据通道事件 `EmitType.cloudClipData`（本项目已订阅并写入本机剪贴板）。

### 3.6 程序化输入（0.3.1 新增）

| 方法 | 说明 |
| --- | --- |
| `click(x, y): Promise<void>` | 单击；`x/y` 为 **0~1 归一化比例**，不是像素 |
| `swipe(x, y, toX, toY, options?)` | 滑动；`durationMs` 默认 300 |
| `drag(x, y, toX, toY, options?)` | 拖动；`durationMs` 默认 500、`holdMs` 默认 500 |
| `scroll(deltaY): boolean` | 滚轮；**只取符号**，一次等效滚一格，不含滚动量 |
| `volumeUp(): boolean` / `volumeDown(): boolean` | 音量键（keycode 24 / 25），ICE 未 `connected` 时返回 `false` |

注意事项：

- 坐标必须是有限数且落在 0~1，否则 reject `Coordinates must be finite numbers between 0 and 1`。
- 手势串行执行：内部维护队列，同一时刻只允许一个手势；与用户鼠标输入互斥，并发调用会 reject `A pointer gesture is already active`。
- 底层仍发 `ClickData`（`TouchData` 的 DOWN/MOVE/UP 序列），因此群控主控调用时会自动带上 `index/groupIndex` 并同步给从控。
- `scroll` 只发 `WheelData(-Math.sign(deltaY))`，想做「滚多久」需要业务侧多次调用。

### 3.7 数据通道（输入注入）

```ts
sdk.sendChannelData(type: ChannelDataType, data: unknown): boolean
```

| `ChannelDataType` | 数据类 | 用途 |
| --- | --- | --- |
| `ClickData` | `TouchData(action, p, x, y, offsetTime, 'web', index, groupIndex)` | 触摸按下/移动/抬起；`x/y` 是 0~1 比例 |
| `ActionWheel` | `WheelData(axis)` | 滚轮，`axis` 只有 ±1 |
| `ActionInput` | `KeyEventData(keyCode, meta)` | 键盘/导航键，keyCode 为 Android keycode |
| `ActionChinese` | `InputData(text)` | 中文/文本输入 |
| `ActionGesture` | `GestureData(mode)` | 手势模式 |
| `ActionClarity` | `ClarityData(level)` | 清晰度 |
| `ActionTrack` | `TrackEventData(visible)` | 上报本机是否在观看 |
| `ActionImeInput` | `ImeStatusData(ENABLE/DISABLE)` | 输入法状态 |
| `ActionCommandEvent` | `{ action, value }` | 音视频开关（`enableAudio/disableAudio` 底层用的就是它） |
| `ActionRequestCloudDeviceInfo` | - | 请求云机信息（分辨率/方向/清晰度等） |
| `ActionCommand` | `{ type: ActionBack \| ActionHome \| ActionRecent \| ... }` | 命令式导航 |
| `CloudClipData` / `ClipboardData` | - | 剪贴板同步 |

### 3.8 事件

| 事件 | 说明 |
| --- | --- |
| `connected` | 连接成功 |
| `resize` | 画面尺寸变化 |
| `directionChange` | 方向变化 |
| `clarityLevelChange` | 清晰度变化 |
| `gestureModeChange` | 手势/三键模式变化 |
| `receiveMediaStreamTrack` | 收到媒体轨道（音频/视频） |
| `receiveArrayBuffer` | 数据通道二进制 |
| `error` | 错误 |
| `stopConnect` | 连接被停止（如被踢下线） |
| `statisticInfo` | 码率/帧率/丢包/RTT 等 |
| `loadedSuccess` / `loadedFailure` | 首帧成功/失败 |

---

## 4. 群控专用 API

`WebRtcClient` 上另有群控方法（`WebRtcSdk` 未直接暴露，本项目用不上）：

| 方法 | 说明 |
| --- | --- |
| `switchGroupMain(roomId, mainRoomId, subRoomIds)` | 切换主控房间 |
| `sendGroupAction(type, data)` | 群控动作广播 |
| `sendGroupAcceptControl(roomIds, acceptControl)` | 设置某房间是否接受控制 |
| `sendSwitchControlToMainMessage(roomId)` | 请求把控制权切到指定房间 |

从控侧：

```ts
new ControlGroupClient({ signalServerUrl, roomTokens }) // roomId -> token
client.start();
client.sendData(type, data);   // 与主控 sendChannelData 同参数
client.stop();
```

本项目 `useGroupSession` 的编排：申请群控票据 → 主控 `Vmaos` 用 `manualTicket` 连接 → 每个从控建 `ControlGroupClient` 并轮询 `screenshot-token` 预览 → 主控输入经 `forwardToFollowers` 下发。

---

## 5. 快照模式（按需投屏）

`Vmaos` 的 `real-time` 属性（默认 `true`）与 `useVmaosSdk` 的 `realTime` 选项控制云机是否长期维持连接：

| 模式 | 触发 | 行为 |
| --- | --- | --- |
| 实时 | `real-time = true` | 正常维持 WebRTC，视频 / 数据通道持续可用 |
| 快照 | `real-time = false` | 连接建立后轮询 `video.readyState >= 2` 取首帧，`canvas.toDataURL('image/jpeg', 0.92)` 后立即 `disposeSdk(false)` 断开 RTC，只保留静态图 |

- **降采样**：快照最长边限制 720px（`SNAPSHOT_MAX_EDGE`），避免为缩略图保留整屏 JPEG。
- **超时**：15s（`SNAPSHOT_FRAME_TIMEOUT_MS`）内未取到首帧按连接失败处理（`onError` + `state = error`）。
- **状态**：断开后状态仍为 `ready`，卡片不显示「未连接」；静态图由 `snapshotSrc` 渲染。
- **运行时切换**：`real-time` 翻转由 `setRealTime()` 处理——关实时即时取帧并断开；开实时先停首帧轮询再重新 `connect()`，避免晚到的帧把新连接又断掉。
- **票据**：快照主动断开时会把本次连接使用的手动票据（群控主控 `manualTicket`）标记为已消费，后续打开大屏重连回退到后端重新取票，避免复用一次性票据导致握手失败。
- **从控**：从控走 HTTP 截图轮询（`GroupFollower/Preview.vue`），同样受 `real-time` 控制——`false` 时只拉取首帧后停止轮询并定格，且不再触发预览凭证续期。

> 快照期间 SDK 实例已销毁，`sendInput` / 音量 / 导航等数据通道能力不可用；打开大屏（`real-time` 恢复 `true`）会重新连接并恢复。

---

## 6. 本项目封装对照

| 封装 | 位置 | 暴露能力 |
| --- | --- | --- |
| `Vmaos` | `components/Vmaos/index.vue` | 连接、`real-time` 快照/实时切换、只读遮罩、剪贴板、返回/主页/任务、音视频开关、`sendInput`（群控注入）、`click/swipe/drag/scroll/volumeUp/volumeDown` |
| `useVmaosSdk` | `components/Vmaos/useVmaosSdk.ts` | SDK 生命周期、设备票据、快照首帧截取与断开、宽高比上报、`groupForward` 拦截、程序化输入封装（手势失败只告警不抛出） |
| `GroupFollowerPreview` | `components/GroupFollower/Preview.vue` | 从控截图轮询预览，`real-time = false` 时只取首帧后定格 |
| `useGroupSession` | `composables/useGroupSession.ts` | 群控票据、主控切换、从控预览、输入转发 |
| `group-input` | `utils/group-input.ts` | 云机输入 ↔ ADB 指令互转 |
| `group-ticket` / `cloud-preview` | `utils/` | 票据解析、截图并发控制 |

---

## 7. 能力边界

- 没有截图 API：从控/缩略图只能用 `screenshot-token` 轮询（快照模式同样依赖它取首帧）。
- 没有音量大小（精确值）：只有音频开/关 + `volumeUp()` / `volumeDown()` 按键调级。
- 没有 ADB shell / 文件管理 / 应用安装。
- 群控从控只读：`ControlGroupClient` 只发指令、不回传画面。
- 票据一次性：切换主控、重连都要重新申请，旧连接必须先销毁。
- **云机不支持小屏群控**：开启小屏群控前会全量校验投屏列表（`hasCloudDevice`），存在任意云机设备即拦截并提示「当前投屏列表中包含云机设备，云机设备暂不支持小屏群控」；列表动态新增云机时也会自动关闭小屏群控。

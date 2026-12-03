# @vmaos/webrtc-sdk 版本核查与「切换主控」方案分析报告（修订版）

> 核查时间：2026-11-09
> 核查对象：`@vmaos/webrtc-sdk`（项目安装版本 `0.3.2`）
> 核查依据：`npm view` 元数据、本地 `node_modules/@vmaos/webrtc-sdk`（README / `dist/**/*.d.ts` / `dist/core-BvsAoy0-.js`）、官方示例仓库 `vmaos-cloud/vmaos-samples` 的 `webrtc-sdk-group-samples`（GitHub `main` 分支最新版），以及本项目 `useGroupSession` / `useVmaosSdk` 调用链。

> **修订说明**：上一版报告误将官方示例仓库定位为 `webrtc-sdk-samples`，遗漏了同级的 `webrtc-sdk-group-samples`，因而错误地得出「官方示例中没有主控切换实现」的结论。本版已核到 `groupControls.switchPrimary()` 的真实实现，并据此重写第 2、3 章与结论。

---

## 0. 结论速览

| 问题 | 结论 |
| --- | --- |
| 是否有更新版本可升级 | **没有**。npm `latest` = `0.3.2`，与项目安装版本一致 |
| `await groupControls.switchPrimary('P2')` 是否存在 | **存在**。见官方 `webrtc-sdk-group-samples/public/main.js` L316-322 |
| 它是 SDK 原生方法吗 | **不是**。官方 README 明确说明 `switchPrimary` / `addMembers` / `setParticipating` 是**教程封装**，只有 `WebRtcSdk.goHome()` 等才是原生方法 |
| 官方 `switchPrimary` 是「无断开平滑切换」吗 | **不是**。它会 `sdk.destroy()` 释放旧主控，再**重新请求票据**、新建 `WebRtcSdk`、重建从控 `ControlGroupClient`、重新申请预览 |
| 官方原话如何描述 | 「切换时会释放旧主控连接，为新主控建立视频连接，并重新建立从控控制连接、加载预览」；「**并不保证切换过程中所有云机都完全没有闪屏或停顿**」 |
| 与当前项目实现的关系 | **本质一致**，都是「断开 → 重新取票 → 重建主控 + 从控 + 预览」；差异只在票据获取粒度、并行度与组件重建方式 |
| 是否应改用 SDK 内部 `switchToMainWebsocketMode` | **不建议**。该接口确实存在于 `0.3.2` 的 `dist`，但官方示例未使用、无文档、且依赖当前票据拿不到的 `groupId` / `turnKey` |

---

## 1. 版本核查与更新日志对比清单

### 1.1 版本号核查

```
npm view @vmaos/webrtc-sdk version dist-tags
→ version: 0.3.2
→ dist-tags: { latest: "0.3.2" }
```

- 项目依赖：`apps/web-ele/package.json` → `"@vmaos/webrtc-sdk": "0.3.2"`
- 官方群控示例 `webrtc-sdk-group-samples/README.md`：「本教程使用公开 npm 包 `@vmaos/webrtc-sdk@0.3.2`」

**结论：已是最新版本，本次没有可升级版本，也没有新的破坏性变更。**

### 1.2 已发布版本时间线

| 版本 | 发布时间（UTC） | 类型 | 要点 |
| --- | --- | --- | --- |
| `0.0.0-stage` | 2026-10-12 | 预发布 | 初始 staging |
| `0.1.0` | 2026-10-12 | 首发 | 基础 `WebRtcSdk` / `WebRtcClient` |
| `0.1.1` | 2026-10-12 | 修复 | 同日补丁 |
| `0.1.2` | 2026-10-21 | 修复 | — |
| `0.2.0` | 2026-10-28 | 功能 | 播放器 / 样式体系成型 |
| `0.3.0` | 2026-10-29 | **破坏性** | 导出名、浏览器全局、CSS 类名、帧事件名统一改名 |
| `0.3.1` | 2026-11-04 | 功能 | 编程式 `click` / `swipe` / `drag` / `scroll` / `volumeUp` / `volumeDown` |
| `0.3.2` | 2026-11-04 | 功能 / 优化 | 摄像头旋转后等比例铺满 640×480 居中裁剪；`startCamera` / `stopCamera` / `switchCamera` + 摄像头事件 |

### 1.3 `0.3.0` 破坏性变更（唯一一次 breaking change）

| 变更项 | 变更前 | 变更后 |
| --- | --- | --- |
| 公开类名 | 旧命名 | `WebRtcSdk` |
| 浏览器全局对象 | 旧全局名 | `WebRTCSDK`（`SDK_BROWSER_GLOBAL`） |
| 播放器 CSS 类名 | 旧类名 | `webrtc-*` |
| 帧事件名 | 旧事件名 | `webrtc-frame` |
| 连接票据获取方式 | 不变 | **不变** |

本项目已完成 `0.3.x` 适配，无遗留项。

### 1.4 `0.3.1` / `0.3.2` 新增 API（本项目状态）

| API | 版本 | 本项目 |
| --- | --- | --- |
| `click` / `swipe` / `drag` / `scroll` | 0.3.1 | 已封装 |
| `volumeUp` / `volumeDown` | 0.3.1 | 已接入 |
| `startCamera` / `stopCamera` / `switchCamera` | 0.3.2 | 未使用 |
| `CAMERA_STATE_CHANGED` / `CAMERA_ERROR` | 0.3.2 | 未使用 |

**没有影响现有投屏 / 群控链路的变更。**

---

## 2. 官方 `groupControls.switchPrimary()` 实现核实

### 2.1 官方文档对它的定位（`webrtc-sdk-group-samples/README.md`）

| 原文位置 | 内容 |
| --- | --- |
| 「先准备可直接调用的示例方法」 | 「本教程已在 `public/main.js` 中导出 `groupControls`」 |
| 同上 | 「`groupControls.switchPrimary()`、`addMembers()`、`setParticipating()` 等是**本教程提供的封装**，不是 npm SDK 的原生方法」 |
| 同上 | 「`WebRtcSdk.goHome()`、`click()`、`swipe()`、`startCamera()` 等才是 **SDK 的原生方法**」 |
| 同上 | 「不要自行给 SDK 臆造 `setMainPhone()`、`addGroupMember()` 等不存在的方法，**也不要新建多个 `WebRtcSdk` 实例来代替切换主控**」 |
| 「切换主控 → 对应代码」 | `await groupControls.switchPrimary('P2'); await groupControls.waitUntilReady({ timeoutMs: 15000 });` |
| 「切换主控 → 切换时需要等待什么」 | 「当前教程会在切换时**释放旧主控连接**，为新主控**建立视频连接**，并**重新建立从控控制连接、加载预览**。期间可能出现**短暂黑屏、预览重新加载或控制暂未就绪**」 |
| 同上 | 「此切换入口用于避免重新挑选整组云机，但**并不保证切换过程中所有云机都完全没有闪屏或停顿**」 |
| 页面顶部提示 | 「已经建立群控，只想换一台云机作为主控时……**无需重新查询云机，也无需重新选择整组云机**」 |

> 官方所说的「无需重新查询云机 / 无需重新选择整组云机」指的是**不必重新走 K 选设备流程**，不是指「连接不断开」。这一点容易被误读成「无断开的平滑切换」。

### 2.2 实现源码（GitHub `main` → `webrtc-sdk-group-samples/public/main.js`）

```js
// L316-322
async function switchPrimary(phoneCode) {
  requireActive();
  if (!selected.some(phone => phone.phoneCode === phoneCode)) throw new Error('目标云机不在当前群控中，请先新增成员');
  if (phoneCode === primaryCode) return;   // 幂等：重复设置当前主控直接返回
  stopConnections();                       // ← ① 断开旧主控
  primaryCode = phoneCode; renderTiles();
  await Promise.all([rebuildMain(), rebuildFollowers(), grantPreviews()]);  // ← ②⑥⑦ 并行重建
}

// L35-40
function stopConnections() {
  primaryConnected = false;
  ++mainGeneration; connectionAbort?.abort();
  sdk?.cancelInput(); stopFollowers(); cameraCleanup?.(); cameraCleanup = undefined;
  sdk?.destroy(); sdk = undefined;                    // ← 销毁 WebRtcSdk 实例
  $('primary-status').textContent = '已断开';
}

// L152-185  rebuildMain：重新向后端取主控票据 + 新建 WebRtcSdk
async function rebuildMain() {
  ...
  const ticket = usableTicket(await api('/api/ticket', { phoneCode: primaryCode }, controller.signal)); // ← ③ 重新取票
  const current = createControlledSdk(SDK, {
    mountedElement: $('primary'),
    connectConfig: {
      signalServerUrl: ticket.signalServerUrl, roomId: ticket.roomId, token: ticket.token,
      hostTurn: ticket.turnServerUris, spareTurn: [], isGroup: false, signAgain: false,
    },
  }, sendFollowers);
  sdk = current;
  current.init();                                     // ← ④ 新建实例并建连
}

// L186-215  rebuildFollowers：逐个重新取票 + 重建 ControlGroupClient
const results = await Promise.allSettled(codes.map(async phoneCode =>
  ({ phoneCode, ticket: usableTicket(await api('/api/ticket', { phoneCode }, controller.signal)) })));  // ← ⑤ 从控重新取票
...
const client = new ControlGroupClient({ signalServerUrl, roomTokens });                                    // ← ⑤ 重建从控
client.on('ready', ...); followers.push(client); client.start();

// L216-230  grantPreviews：重新申请截图授权
const result = await api('/api/previews', { phoneCodes: selected.map(phone => phone.phoneCode), durationMs: 1200000 }, ...);  // ← ⑦ 重新申请预览

// L373-390
export const groupControls = Object.freeze({ start: startGroup, switchPrimary, setSynchronous, setParticipating, addMembers, ... });
```

### 2.3 官方切换主控的完整时序

```
switchPrimary('P2')
├─ ① stopConnections()          → sdk.destroy()（旧主控 PC / 数据通道 / 播放器全部释放）、stopFollowers()
├─ ② renderTiles()              → 销毁并重建全部成员卡片与 Preview 对象（预览区域回到「等待截图」）
└─ ③④⑤⑥⑦ Promise.all 并行
   ├─ rebuildMain()             → POST /api/ticket（单设备票据）→ new WebRtcSdk → init()
   ├─ rebuildFollowers()        → 逐台 POST /api/ticket → new ControlGroupClient（按 signalServerUrl 分组）
   └─ grantPreviews()           → POST /api/previews（拿全部成员新的截图 URL）
```

### 2.4 附加发现：`dist` 里确实存在「信令内切换」接口，但官方示例未使用

`0.3.2` 的 `dist` 里存在三个未在 README 出现的内部群控类，且已通过包入口运行时导出（`dist/core.js` 的 `export { ... GroupControlSocketManager, MultiDatacenterGroupCoordinator, SdkController ... }`）：

| 类 | 方法 | 语义 |
| --- | --- | --- |
| `GroupControlSocketManager` | `switchToMainWebsocketMode(roomId)` | 切换主控（信令内） |
| `SdkController` | `switchControlToMainMessage(roomId, mainRoomId, subRoomIds)` | 转调 `WebRtcClient.switchGroupMain` |
| `MultiDatacenterGroupCoordinator` | `setPrimaryDatacenterId(dcId)` / `switchToMainWebsocketMode(dcId, roomId)` | 多机房主机房切换 |
| `WebRtcClient` | `switchGroupMain(roomId, mainRoomId, subRoomIds)` | 重建本地传输 + 发切换信令 |

关键实现（`dist/core-BvsAoy0-.js` L1404-1411）：

```js
switchGroupMain(roomId, mainRoomId, subRoomIds) {
  this.cleanupTransport();       // 关闭 dataChannel / track / RTCPeerConnection
  this.config.roomId = roomId;
  this.config.mainRoomIdOfGroup = mainRoomId;
  this.config.subRoomIdsOfGroup = subRoomIds;
  this.openPeerTransport();      // 新建 RTCPeerConnection
  return this.sendSwitchControlToMainMessage(roomId);
}
```

> 即使走这条路，**RTCPeerConnection 仍会重建**；它省掉的是「重新取票 + 关闭信令 WebSocket + 重建 SDK 实例」，不是媒体面不断开。
> 而且它要求 `config.groupId` / `turnKey` / `mainRoomIdOfGroup` / `subRoomIdsOfGroup` 齐全（`startGroupControl()` 在 `groupId` 为空时直接抛错），当前后端 `group-connection-ticket` 未返回这些字段。
> **官方群控示例（main 分支最新版）也没有使用这些接口**，仍走 `sdk.destroy()` + 重新取票。

---

## 3. 新旧主控切换逻辑对比

### 3.1 逐项对照

| 步骤 | 官方 `groupControls.switchPrimary` | 本项目 `useGroupSession.switchPrimary` |
| --- | --- | --- |
| 入口校验 | `requireActive()`；目标不在名单抛错；目标已是主控直接 `return` | `roleOf(deviceId) !== 'follower'` 返回 `false`；已是主控自然不满足 |
| 释放旧主控 | `sdk.destroy()`（`stopConnections()`） | `disconnect()` → Vue `Vmaos` 卸载 → `disposeSdk` |
| 等待旧资源释放 | 同步 `destroy()`，无额外等待 | `await nextTick()` 等组件卸载 |
| 取票方式 | 主控 1 次 `/api/ticket`（`isGroup:false`）+ 每个从控各 1 次 `/api/ticket` | 1 次 `group-connection-ticket`（整组票据 bundle） |
| 并行度 | 主控 / 从控 / 预览三路 `Promise.all` 并行 | 必须先拿 bundle，再 `startClients` + `grantPreviews(true)`；主控随 `mainTicket` 变化重挂载 |
| 新建主控 | `new WebRtcSdk` + `init()`（复用同一个 `#primary` 容器） | Vue 组件重挂载 → `new WebRtcSdk` + `init()` |
| 重建从控 | 新 `ControlGroupClient`（按信令地址分组） | `stopClients()` → `startClients(bundle)` |
| 预览 | `renderTiles()` 重建 `Preview` + `grantPreviews()` 重新申请 | `disconnect()` 清空 `previews` + `grantPreviews(true)` |
| 成员顺序 | `selected` 数组不变，`renderTiles()` 保持原顺序 | `bundle.followers` 顺序由后端返回决定 |
| 就绪判定 | `waitUntilReady({timeoutMs})` 轮询 `getState().ready` | `connecting` + 各从控 `states` |
| 失败回滚 | 主控失败置「连接失败，请重试主控」，从控失败计数并提示重试 | `connect()` 返回 `false`，由调用方处理 |

### 3.2 结论

> **官方 `switchPrimary` 与我们的 `switchPrimary` 是同一类实现：都是「断开 → 重新取票 → 重建主控 + 从控 + 预览」。**
> 官方并不存在「无断开的平滑切换」；README 还专门声明「并不保证切换过程中所有云机都完全没有闪屏或停顿」。

两者的真实差异只有 4 处工程细节：

| # | 差异 | 影响 | 是否值得对齐 |
| --- | --- | --- | --- |
| D1 | 官方主控 / 从控 / 预览三路并行；我们串行等待 bundle | 官方切换总耗时更短（从控票据 fan-out 并行） | ⚠️ 受后端 bundle 接口限制，只能部分对齐 |
| D2 | 官方复用 `#primary` 容器，不重建 UI 框架组件；我们重挂载 Vue `Vmaos` | 我们多一次组件挂载 + `nextTick` | ✅ 可优化（见 6.2） |
| D3 | 官方 `disconnect` 后成员卡片与预览整体重建；我们清空 `previews` 导致白屏 | 观感相近；官方预览区也回到「等待截图」 | 可优化：保留旧图直到新图到达 |
| D4 | 官方有统一 `waitUntilReady()`；我们靠 `connecting` + 成员状态 | 对外可等待性略弱 | ✅ 可对齐 |

---

## 4. 四维度评估（针对「是否改用官方/内部信令内切换」）

| 维度 | 现有（断开重连，与官方示例同构） | 内部 `switchToMainWebsocketMode` | 判定 |
| --- | --- | --- | --- |
| 性能开销 | 1 次整组取票 + 重建实例 | 0 次取票 + 复用信令 WS + 单 PC 重建 | 内部方案更优，但收益仅限「取票 + 握手」这一段 |
| 连接稳定性 | 路径明确、失败可整体回退；官方示例亦采用 | 无 Promise、无回滚约定；`config` 就地改写；`SwitchControlToMain` 服务端行为无文档 | **现有更稳**（官方也选它） |
| 用户体验 | 短暂黑屏 + 预览重载（官方原话承认） | 中断更短，但状态机需重做，且与快照模式冲突 | 内部方案理论更优、工程风险更高 |
| 代码可维护性 | 与官方示例一致，链路短、可对照 | 依赖 3 个内部类 + 4 个票据外字段，零文档零示例 | **现有明显更优** |

**综合判断：官方当前推荐并实际使用的就是「断开重连」。我们没有走偏；不建议为追一个短几百毫秒的黑屏去替换成未公开接口。**

---

## 5. 适配可行性（若仍要评估内部接口）

| 编号 | 阻塞项 | 现状 | 解除条件 |
| --- | --- | --- | --- |
| B1 | 票据缺 `groupId` / `turnKey` | `RawVmaosTicket` 无这两个字段 | 后端 `group-connection-ticket` 透出 |
| B2 | 缺 `mainRoomIdOfGroup` / `subRoomIdsOfGroup` | 主从关系靠 `followerGroups` 隐式表达 | 后端显式返回或确认可由前端推导 |
| B3 | `connectorType` 未走 `lanForwarding` | 当前为默认 `webrtc`（`SignIn`）；`GroupSignIn` 仅 `lanForwarding` 触发 | 官方确认 `SwitchControlToMain` 是否要求该模式 |
| B4 | 从控模型不一致 | 从控为 `ControlGroupClient`（无 PC），与 `SdkController`（每成员一条 `WebRtcClient`）不同 | 需改为每成员 PC（资源开销显著上升），或只对主控用 `WebRtcClient` |
| B5 | `WebRtcSdk` 未暴露 `switchGroupMain` | 仅 `WebRtcClient` 有 | 改用 `WebRtcClient` 自建播放器，或等官方暴露 |
| B6 | 无文档 / 无示例 | README、官方示例均未使用 | 官方补文档 |
| B7 | 与快照模式冲突 | 快照依赖 `disposeSdk(false)` 断连并标记票据已消费 | 需重新设计快照断连语义 |

**可行性：不可直接落地。**

---

## 6. 改造建议与实施步骤

### 6.1 建议

**保持现状架构（与官方示例一致），只做「切换体验」的局部优化。**

不建议引入 `GroupControlSocketManager` / `switchToMainWebsocketMode`：它是内部接口、无文档、无示例，且需求字段当前票据拿不到；官方自己的群控示例也没用它。

### 6.2 可对齐官方示例的 4 项优化（改动小、收益明确）

| 步骤 | 文件 | 改动 | 预期收益 |
| --- | --- | --- | --- |
| 1 | `composables/useGroupSession.ts` | `disconnect()` 增加 `keepPreviews` 参数；`switchPrimary` 传入 `true`，切换期间保留旧预览图 | 消除从控白屏 |
| 2 | `composables/useGroupSession.ts` | `switchPrimary` 保存旧 `bundle` / `primaryDeviceId`，`connect()` 返回 `false` 时回滚并提示「主控切换失败，已恢复原主控」 | 对齐官方失败处理 |
| 3 | `composables/useGroupSession.ts` | 新增 `waitUntilReady({timeoutMs})`：轮询「主控已连接 + 需要同步的从控全部 ready」；`switchPrimary` 成功后返回 | 对齐官方可等待语义，调用方无需自己拼状态 |
| 4 | `views/Device/ProjectionMatrix/components/ScrcpyList/indexAll.vue` | 切换按钮在 `connecting` 时 `disabled`；切换失败 toast | 对齐官方「避免反复点击」 |

> 第 1、2 项是低风险改动；第 3 项需要主控连接状态能从 `Vmaos` 上报到 `useGroupSession`（当前 `Vmaos` 已有 `onStateChange`，需补一条 connection state 通道）。

### 6.3 「复用容器、不重挂载 Vue 组件」的可行性

官方不重挂载组件，是因为它直接用 `new WebRtcSdk({ mountedElement: $('primary') })`；本项目的主控是 Vue 组件 `Vmaos`，由 `mainTicket` 变化驱动重建。

要完全对齐，需要给 `Vmaos` 增加「就地换票据」能力：`useVmaosSdk` 在 `manualTicket` 变化时不重挂载，而是在内部 `disposeSdk(false)` 后复用同一 `containerRef` 重新 `new WebRtcSdk` + `init()`。这属于中等改动，建议作为独立任务评估，不与本次优化混做。

---

## 7. 待确认问题清单

1. `GroupControlSocketManager` / `SdkController` / `MultiDatacenterGroupCoordinator` 是否为稳定公开 API？补丁版本是否有兼容承诺？
2. `switchToMainWebsocketMode` 是否要求 `connectorType = 'lanForwarding'`？
3. `groupId` / `turnKey` 是否计划随 `group-connection-ticket` 返回？
4. 官方群控示例后续是否会改用信令内切换（`main.js` 目前仍是 `destroy` + 重新取票）？
5. 单设备 `/api/ticket` 与整组 `group-connection-ticket` 的差异是否会影响服务端会话清理？

---

## 8. 附：核查命令与证据

```bash
npm view @vmaos/webrtc-sdk version dist-tags time --json

# 官方示例（GitHub main，2026-11-09 拉取）
https://raw.githubusercontent.com/vmaos-cloud/vmaos-samples/main/webrtc-sdk-group-samples/README.md
https://raw.githubusercontent.com/vmaos-cloud/vmaos-samples/main/webrtc-sdk-group-samples/public/main.js
#   L316-322  switchPrimary        ← 停连 + 重新取票 + 并行重建
#   L35-40    stopConnections      ← sdk.destroy()
#   L152-185  rebuildMain          ← api('/api/ticket') + new WebRtcSdk
#   L186-215  rebuildFollowers     ← 逐台取票 + new ControlGroupClient
#   L216-230  grantPreviews        ← 重新申请截图
#   L373-390  groupControls 导出    ← 教程封装，非 SDK 原生

# 本地 SDK（0.3.2）
node_modules/@vmaos/webrtc-sdk/dist/core-BvsAoy0-.js  L1404 switchGroupMain
                                                       L1725 switchToMainWebsocketMode
                                                       L503  lanForwarding → GroupSignIn
```

> 本地克隆 `D:\project\vmaos-samples` 停留在 `a9391d5`（2026-11-05），**落后于 GitHub `main`**：本地版 `public/main.js` 没有 `groupControls` 导出、也没有 `members.js`。建议先 `git pull` 再对照。

**本次核查未产生任何代码改动。**

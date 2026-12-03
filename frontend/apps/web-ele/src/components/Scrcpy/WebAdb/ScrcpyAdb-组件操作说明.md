# ScrcpyAdb 投屏组件 — 操作说明

> **组件路径**: `apps/web-ele/src/components/Scrcpy/WebAdb/index.vue`
> **别名**: `ScrcpyAll`（外部引用时使用）
> **功能**: Android 设备屏幕投射（Scrcpy）核心封装组件，集成设备管理、应用控制、文件管理、直播管理等功能

---

## 目录

1. [组件概述](#1-组件概述)
2. [使用场景](#2-使用场景)
3. [组件属性（Props）](#3-组件属性props)
4. [双模式：小屏卡片 vs 大屏弹窗](#4-双模式小屏卡片-vs-大屏弹窗)
5. [UI 布局详解](#5-ui-布局详解)
6. [核心功能操作](#6-核心功能操作)
7. [暴露方法（供父组件调用）](#7-暴露方法供父组件调用)
8. [数据流与状态管理](#8-数据流与状态管理)
9. [接入示例](#9-接入示例)
10. [常见问题](#10-常见问题)

---

## 1. 组件概述

`ScrcpyAdb` 是项目中的**核心投屏组件**，将底层 `WebAdb` 投屏引擎封装为一个完整的 UI 功能单元。它支持：

- **小屏卡片模式**：设备列表网格中的紧凑预览卡片
- **大屏弹窗模式**：固定定位的全功能投屏操作窗口
- **设备操作**：开关机、重启、刷新、旋转、截图、音量调节等
- **应用管理**：已安装应用快捷启动
- **文件管理**：设备文件浏览与传输
- **直播管理**：AIBOX 设备的直播控制
- **二维码验证**：二次验证码刷新
- **别名编辑**：设备自定义名称

### 架构简图

```
┌─────────────────────────────────────────────────────────┐
│                      ScrcpyAdb                          │
│                                                         │
│  ┌──────────────────┐    ┌───────────────────────────┐  │
│  │   小屏卡片模式     │    │      大屏弹窗模式          │  │
│  │  ┌─────────────┐ │    │ ┌───────────────────────┐ │  │
│  │  │  HoverHeader │ │    │ │  HD / 文件管理 / 直播  │ │  │
│  │  ├─────────────┤ │    │ ├───────────────────────┤ │  │
│  │  │  设备头部     │ │    │ │  [更多] 下拉菜单       │ │  │
│  │  ├─────────────┤ │    │ ├───────────────────────┤ │  │
│  │  │  WebAdb 投屏 │ │    │ │     WebAdb 投屏        │ │  │
│  │  └─────────────┘ │    │ ├───────────────────────┤ │  │
│  └──────────────────┘    │ │  FooterBtn 底部控制栏   │ │  │
│                          │ └───────────────────────┘ │  │
│                          └───────────────────────────┘  │
└─────────────────────────────────────────────────────────┘
```

---

## 2. 使用场景

组件在以下 8 个页面中被引用，覆盖两大业务场景：

### 2.1 投屏矩阵场景（`resolveDeviceIdsForUpdate` 存在）

| 页面路径 | 说明 |
|---|---|
| `views/Device/ProjectionMatrix/ScrcpyList/indexAll.vue` | 投屏矩阵设备列表 |
| `views/Device/NetWorkConfig/Promotion/index.vue` | 网络检测推广投屏 |

使用 `projectionMatrixStore` 管理数据，支持设备分组（树形套件）、切换模式。

### 2.2 推广/账户场景（`resolveDeviceIdsForUpdate` 不存在）

| 页面路径 | 说明 |
|---|---|
| `views/Task/Promotion/index.vue` | 任务推广投屏 |
| `views/Activity/index.vue` | 活动页内嵌投屏 |
| `views/Account/index.vue` | 账号管理投屏 |
| `views/Account/Promotion/LegacyPromotion.vue` | 旧版推广投屏 |

使用 `AccountPromotionScrcpyStore`（`promotionStore`）管理数据。

---

## 3. 组件属性（Props）

### 3.1 必填属性

| 属性 | 类型 | 说明 |
|---|---|---|
| `device` | `DeviceRow` | 设备数据行对象，驱动所有渲染逻辑 |

### 3.2 核心功能属性

| 属性 | 类型 | 默认值 | 说明 |
|---|---|---|---|
| `isHeaderBtn` | `boolean` | `false` | `true`: 列表行小卡片模式；`false`: 内嵌大屏模式 |
| `realTimeScrcpy` | `boolean` | `true` | `true`: 实时流；`false`: 快照模式（云机：取首帧后断开 WebRTC） |
| `resolveDeviceIdsForUpdate` | `() => unknown[]` | — | 存在时走投屏矩阵，否则走推广 |
| `widthLarge` | `number \| string` | `360` | 大屏窗口宽度（px） |
| `widthSmall` | `number \| string` | `190` | 小卡片宽度（px） |

### 3.3 功能开关属性

| 属性 | 类型 | 默认值 | 说明 |
|---|---|---|---|
| `showCheckbox` | `boolean` | `true` | 显示勾选框 |
| `showDropdownTab` | `boolean` | `true` | 显示"更多"操作菜单 |
| `showFileManager` | `boolean` | `true` | 显示文件管理器入口 |
| `showHD` | `boolean` | `true` | 显示高清切换按钮 |
| `showLiveManage` | `boolean` | `true` | 显示直播管理（仅 AIBOX_L02） |
| `showOperatingPlaceholder` | `boolean` | `true` | 大屏激活时显示"操作中"占位 |
| `showOperationTab` | `boolean` | `false` | 显示底部操作栏 |
| `showRefreshCode` | `boolean` | `false` | 显示二维码验证码行 |
| `showStatusDot` | `boolean` | `false` | 显示设备风险状态圆点 |

### 3.4 回调属性

| 属性 | 类型 | 说明 |
|---|---|---|
| `autoGoUrl` | `boolean` | 投屏连上后自动打开 ip138.com |
| `batchScrcpyRefresh` | `(params?, res?) => void` | 操作后自定义刷新回调 |

---

## 4. 双模式：小屏卡片 vs 大屏弹窗

### 4.1 模式切换逻辑

组件根据 **当前设备 ID 是否等于活跃投屏行 ID** 决定展示模式：

```
isLarge = (activeScrcpyRow.deviceId === props.device.deviceId)
```

- **小屏 → 大屏**：点击小卡片触发 `openLarge()`，将当前设备写入 store 的 `scrcpyRow`
- **大屏 → 小屏**：点击关闭按钮 或 按 `Esc` 键触发 `closeLarge()`，清空 store 的 `scrcpyRow`

### 4.2 小屏卡片模式

```
┌─────────────────────────┐
│ ● 别名        设备IP   [☑]│  ← 玻璃额头 (190px，昵称靠左 / IP 居中，材质随主题)
├─────────────────────────┤
│                         │
│    WebAdb 实时投屏      │  ← 投屏区域（黑色中框内）
│    (190 × 336)          │
│                         │
└─────────────────────────┘

  悬停时显示操作栏:
├─────────────────────────┤
│  🔌关机  🔛开机  🔄重启  🔁刷新 │  ← HoverHeader
├─────────────────────────┤
```

**交互行为**：
- 双击设备别名 → 进入别名编辑模式
- 点击卡片任意位置 → 切换到大屏
- 悬停卡片 → 显示 HoverHeader 操作栏（含关机/开机/重启/刷新）
- 状态圆点悬停 → 显示风险提示 Tooltip
- 设备信息悬停 → 显示详细信息 Tooltip（设备ID、别名、IP、IMEI、型号、系统版本）

### 4.3 大屏弹窗模式

```
┌──────────────────────────────────────┐
│  ● 别名       IP     验证码 🔄 [⋮][✕] │  ← 可拖拽额头 (360px，编号已隐藏)
├──┬──────────────────────────────┬──┤
│  │                              │  │  ← 左右各 6px：2px 机身金属 + 4px 黑色中框
│  │         WebAdb 投屏画面        │  │
│  │         (348 × 616)          │  │  ← 画面比额头/下巴窄一圈，上下各 4px 黑边
│  │                              │  │
├──┴──────────────────────────────┴──┤
│  ◀返回  🏠主页  ▣任务  清除  ⚙设置  │  ← 钛金属下巴 (可选)
└──────────────────────────────────────┘
      ▲ 右侧：电源键 / 音量键            左侧：一键（机身侧面实体按键）

  [更多] 下拉菜单:
┌─────────────────────┐
│  📱 模拟相机         │
│  📍 修改定位         │
│  📐 修改分辨率        │
│  📦 上传APK          │
│  🔊 音量+ / 音量-    │
│  📸 截图到相册       │
│  💾 截图到电脑       │
│  ───────────────     │  ← 分隔线
│  微信 (已安装应用)    │
│  抖音                │
└─────────────────────┘
```

**额头布局（大屏）**：`.gy-drag-modal-header` 为 `grid` 三列 —— 左列 `minmax(0, 1fr)`（状态点 + 昵称，可拖拽）/ 中列 `auto`（IP，**恒在额头水平正中**）/ 右列 `minmax(0, 1fr)`（验证码 + 更多 + 关闭，`justify-self: end`），`gap: 8px`。左右两列各占一半剩余空间，因此中列永远居中，且两侧内容只在自己半格内截断，不会挤压或盖住 IP。

**额头布局（小屏）**：`.view` 与大屏同构，也是三列 `grid`（`minmax(0, 1fr) auto minmax(0, 1fr)`，`gap: 6px`）—— 昵称 `.idx` 靠左（`justify-self: start`）、IP `.ip` 居中（中列 `auto`，居中算法与大屏完全一致）、右侧空列只用于平衡。所以 IP 恒在小卡片额头的水平正中，昵称只在自己那半格里省略号截断，不会挤压或盖住 IP。竖分隔线改为 `.idx.has-divider::after` 伪元素（与大屏 `.deviceIdx` 同款，不再占用 DOM 宽度）。

**屏幕开孔（大小屏同口径）**：投屏画面**比额头/下巴（机身）窄一圈** —— `.gy-drag-modal-body` 左右各 `padding: 2px`（这 2px 露出机身金属，对齐 AndroidPhone 中框区 `mx-[2px]`），`.relative` 再上下左右各 `padding: 4px`（同样是露机身的留白，不再压黑边）。因此画面宽度 = 机身内容区宽度 - 12px（`widthSmall` / `widthLarge`，或各自旋转后的高度，再减 12），高度按设备宽高比等比换算（`*ScreenBoxSize` 先按设备原生方向摆好，再由 `screenRotation` 旋转成显示方向）；机身高度随画面高度一起收缩，额头与下巴保持满宽。

> 这圈留白在小屏**不能省**：小屏没有下巴控制条，它就是画面底边与机身 `--scrcpy-frame-ring` 之间唯一的间隔，省掉会让 ring 阴影直接压在画面上，且画面会被机身大圆角裁出一个很大的圆角。

**机身材质与主题**：整机（机身底色 + 外壳外露面 + 文字/图标 + 侧键）统一由 `.gy-drag-modal` 上的一组 `--scrcpy-*` 变量描述，**额头 / 机身主体 / 下巴都不自带独立配色，全部取自同一组机身变量，保证同一材质**：

| 变量 | 浅色主题（默认） | 深色主题（`html.dark`） |
|---|---|---|
| `--scrcpy-frame-bg` | 黑色石墨钛金属 **纯色** `#2b2824`（金属质感由 `--scrcpy-frame-ring` 的 4 层描边承担） | 白色玻璃 **纯色** `#eef0f3` |
| `--scrcpy-shell-bg` + `--scrcpy-shell-shadow`（外壳外露面：额头 / 机身主体 / 下巴控制条共用） | `transparent` + `none`（= 直接露出机身金属） | 同左 |
| `--scrcpy-ink-strong / -ink / -ink-bar` | `#f4f4f5 / #a1a1aa / #d4d4d8` | `#262626 / #737373 / #525252` |

- 额头 / 机身主体（含投屏画面四周）/ 下巴控制条**共用 `--scrcpy-shell-bg`**，恒为 `transparent`，因此三者都**直接露出 `.gy-drag-modal` 的机身金属**，从额头到下巴是同一块材质，不存在分段色差（对齐 AndroidPhone 的「一块机身」思路）；额头不再自带渐变玻璃面板，画面四周也不再压黑边；
- 因此 **`--scrcpy-frame-bg` 必须保持纯色**：它若写成渐变，额头会落在渐变顶部、下巴落在渐变底部，同一块机身就会出现上下色差（表现为「额头与下巴颜色不一致」）；金属倒角的明暗交给 `--scrcpy-frame-ring` 的 4 层描边；
- **整机没有黑框、也没有黑色中框**：画面四周的留白（`.gy-drag-modal-body--large` 左右各 2px + `.relative` 上下左右各 4px padding）同样只是露机身，画面靠自身圆角 + `overflow: hidden` 收在开孔里；
- 投屏画面底色（`.scrcpy_box` 的 `#000`）在两种主题下都保持黑色；
- 深色主题下机身整体翻白，是为了避免黑色机身糊进深色页面背景（对齐 AndroidPhone 的 `frame="glass-white"`）。

**机身几何（一组变量驱动，改一处即整机同步）**：`.gy-drag-modal` 上用三个变量描述机身轮廓 ——

| 变量 | 默认值 | 含义 |
|---|---|---|
| `--scrcpy-corner` | `var(--el-border-radius-base)`（= `--radius`，本项目默认 `8px`） | 机身圆角（border box 圆角）；直接跟随系统圆角 token，改这一个就整机同步放圆 / 收圆（描边阴影、额头/下巴/跑马灯环全部由它派生） |
| `--scrcpy-silhouette` | `4px` | 机身**可见外沿**相对 padding box 的距离 = 4px 金属倒角（`--scrcpy-frame-ring` 描边阴影，画在 border box **之外**） |
| `--scrcpy-silhouette-radius` | `corner + 4px` | 可见外沿的圆角（金属倒角最外圈） |
| `--scrcpy-inner-radius` | `corner`（= `--scrcpy-corner`） | 中框内圈圆角：额头 / 下巴 / 投屏区域（机身无黑框 → 与机身圆角一致） |
| `--scrcpy-clip-margin` | `8px` | `overflow-clip-margin` 的取值（= 可见外沿 4px + 3px 侧键 + 1px 余量）；**必须写纯长度、不能写 `calc()`**，内嵌场景（机身外沿 0px）覆写为 `4px` |
| `--scrcpy-marquee-radius / -blur / -spread / -color` | `6px / 18px / -4px / color-mix(in srgb, var(--el-color-primary) 85%, transparent)` | 忙碌跑马灯的旋转轨道半径（光晕离机身边缘的距离）、模糊、收缩与颜色；光晕大致宽度 ≈ `radius + blur / 2 + spread`（当前 ≈ 11px，机身外侧实测约 13px）。机身可见外沿本身有 4px 金属倒角，`radius` 再往下压光晕就基本落在倒角上了，继续收敛请减 `-blur`（每减 2px，外侧约减 1px） |
| `--scrcpy-marquee-glow-near / -glow-far` | `color-mix(… var(--el-color-primary) 50% / 28%, transparent)` | 忙碌时静态外发光的两档颜色 |

侧键位置（`silhouette + 3px`）、额头/下巴圆角、`--scrcpy-clip-margin` 全部由这几个变量推导，**不再各处写死**；内嵌场景只要覆写这组变量，几何就自动贴回机身边缘（见下文跑马灯一节）。

> `--scrcpy-clip-margin` 之所以拆成独立变量：实测 `overflow-clip-margin` **不接受 `calc()`**（连 `calc(4px + 4px)` 都无效），会静默回落成 `0px`，此时探出机身的侧键会被整块裁掉（表现为电源键 / 音量键不显示）。

**设备忙碌跑马灯（`.work-state`）**：对齐 AndroidPhone 的 `taskActive`，**全部用 `box-shadow` 实现 —— 没有任何渐变边框/光带**；配色一律跟随**主题主色** `--el-color-primary`（Element Plus 变量，换主题自动跟着变，兜底 `#3b82f6`），**不再写死蓝色**：

| 层 | 实现 |
|---|---|
| 静态外发光 | `.gy-drag-modal.work-state` 自身叠加两层 `box-shadow`：`0 0 8px 1px var(--scrcpy-marquee-glow-near)`、`0 0 18px 2px var(--scrcpy-marquee-glow-far)`（主色的 50% / 28% 透明版本），与机身描边/投影共存（挂在机身本身上是为了不被自身 `overflow: clip` 裁掉）；内嵌场景 `DeviceDetailPanel` 里那两层同样改成了这两个变量 |
| 旋转跑马灯 | `.gy-drag-modal.work-state` 自身的最外层再叠一条 `box-shadow`：偏移量用 `sin/cos` 推到圆周上 —— `offset-x = R·sin θ`、`offset-y = −R·cos θ`（`R = --scrcpy-marquee-radius`），机身自身是不透明的，会把其余方向的影子挡住，**于是只有那个方向露出一条光晕**；`θ` 由 `animation: work-marquee 2s linear infinite`（`@property --marquee-angle` 注册为 `<angle>`，可平滑插值）驱动 0→360deg，整条声明包在 `@supports (width: calc(1px * cos(0deg)))` 里，老内核至少保留静态发光 |

- 方向：θ=0° 在**正上方** → 90° 在**右** → 180° 在**下** → 270° 在**左**，即**顺时针**绕机身一圈（Chrome 实测四个角度的高亮位置已验证）；
- **必须挂在机身元素自己的 `box-shadow` 上，不能挂到 `::after`**：机身有 `overflow: clip`，`::after` 的阴影属于机身内容，会被这层裁掉（实测无论把 `radius / blur` 调多大都只能外扩 8px = `--scrcpy-clip-margin`）；元素自身的 `box-shadow` 不参与自身 `overflow` 的裁剪；
- 想要更「外扩 / 更柔 / 更亮」只改 `--scrcpy-marquee-radius / -blur / -spread / -color` 四个变量 —— 两个旋钮：`radius` 每 ±1px → 外侧可见范围约 ±1px；`blur` 每 ±2px → 约 ±1px（`radius` 已接近机身 4px 金属倒角，继续收敛请减 `blur`）。实测序列：12/22 = 21px，10/22 = 19px，8/22 = 17px，6/22 = 15px，**6/18 = 13px（当前）**；
- `.work-state` **不再改写 `border` / `background`**（旧实现是 `border: transparent` + `conic-gradient border-box`），忙碌态机身描边保持原样；
- 注意 `--marquee-angle` 的 `@property` 是 `inherits: false`，变量必须落在**用它的那个元素**（这里是机身元素自身）上 —— 动画加在 `.work-state` 上即可，从父元素传值不生效；
- 矩阵详情内嵌（`DeviceDetailPanel.vue` 的 `:deep(.gy-drag-modal.fixed)`）不画机身描边/投影，改为覆写 `--scrcpy-silhouette: 0px`、`--scrcpy-clip-margin: 4px` 与 `--scrcpy-silhouette-radius / --scrcpy-inner-radius: var(--scrcpy-corner)`，**侧键、额头/下巴圆角会自动贴回机身边缘**；busy 时静态蓝色外发光与旋转光晕照旧，保证内嵌场景同样有跑马灯。

**交互行为**：
- 拖拽头部 → 移动弹窗位置
- 按 `Esc` → 关闭弹窗
- 点击"更多" → 展开操作菜单
- 点击应用快捷方式 → 在设备上启动应用

---

## 5. UI 布局详解

### 5.1 头部区域

| 元素 | 说明 |
|---|---|
| 风险状态圆点 | 由 `device.riskColor` 控制颜色，悬停显示 `device.riskTip` |
| 设备编号 | **额头已隐藏（大小屏均不展示）**；编号仍在设备信息 Tooltip 的「设备编号」行里（投屏矩阵用 `deviceNum`，推广用 `deviceNo`） |
| 设备别名 | `.deviceIdx`（大屏）/ `.idx`（小屏），优先显示 `deviceAliases`，其次 `deviceIdx`；小屏固定 13px/600/白色；**大屏仅当展示的是真昵称（`.is-alias`）时加粗为 13px/600/白色，回退展示编号时保持 12px/灰色次级样式**；小屏双击进入编辑 |
| 竖分隔线 | **大小屏统一**为昵称的 `.has-divider::after` **伪元素**（大屏 `.deviceIdx` / 小屏 `.idx`；贴昵称右侧、不占 DOM 宽度、IP 隐藏时同步消失） |
| 设备IP | `.deviceIp`（大屏）/ `.ip`（小屏），`device.deviceIp`，无数据显示 `--`；**两端均 13px/600/白色（与昵称同级加粗）**；**两端均位于额头 grid 中列（`auto`），恒水平居中** |
| 勾选框 | 双向绑定 `device.check`，仅小屏卡片展示 |
| 机身材质 | `.gy-drag-modal` 上的 `--scrcpy-frame-bg / --scrcpy-shell-bg / --scrcpy-ink*` 等变量统一定义；浅色主题 = 黑色钛金属，深色主题（`html.dark`）= 白色玻璃（详见 4.3） |
| 机身圆角 | `--scrcpy-corner`（默认 `var(--el-border-radius-base)`，本项目 = `8px`）；中框内圈（额头/下巴/屏幕）= `--scrcpy-inner-radius`（默认 = `--scrcpy-corner`，机身无黑框）；可见外沿圆角 = `--scrcpy-silhouette-radius`（默认 `该值 + 4px`），跑马灯光带外沿 = 再 + 2px |
| 机身侧键 | `.side-key--power / --volume / --left`，机身左右两侧的电源键 / 音量键 / 一键（大小屏均渲染），纯装饰（`pointer-events: none`），`right/left: calc(-3px - var(--scrcpy-silhouette))`（默认 `-7px` = 4px 金属倒角 + 3px 按键）→ 按键整体落在机身**可见外沿之外**（靠 `overflow-clip-margin: var(--scrcpy-clip-margin)` 允许溢出显示，默认 `8px`；该属性不认 `calc()`，所以单独拆了变量） |
| 侧键配色 | `--scrcpy-key-shade / --scrcpy-key-light / --scrcpy-key-highlight`（按键只有 3px 宽，必须与机身底色拉开明度差）：浅色主题机身是深色金属 → 按键偏亮 `#6f675a → #c7bfb0 / #e2dbcd`；深色主题机身翻白玻璃 → 按键整体压暗 `#4f4a41 → #8f8778 / #ad9f8b` |
| 状态/风险圆点 | `.status-circle` 颜色仍由接口 `riskColor` 下发，但改成注入 `--dot-color`（而非直接写 `background-color`），外圈光晕用 `color-mix(in srgb, var(--dot-color) 18%, transparent)` → **光晕跟随状态色**；无风险点时的在线指示点用 `--scrcpy-dot-online / --scrcpy-dot-offline`（深色主题下压深为 `#2563eb / #9ca3af`），兜底风险色 `--scrcpy-dot-risk` |
| 屏幕开孔（大小屏） | 投屏画面比额头/下巴窄一圈：`.gy-drag-modal-body` 左右各 `2px`（露机身金属）+ `.relative` 上下左右各 `4px` 机身留白（底色 = `--scrcpy-shell-bg`，即露机身；圆角 = 中框内圈圆角 - 2px，画面自身再收 `- 6px` 圆角并 `overflow: hidden`）；画面宽 = 机身内容区宽 - 12px，高按设备宽高比等比换算（详见 5.3） |

### 5.2 操作工具栏（大屏模式）

| 功能 | 说明 |
|---|---|
| 验证码 | 显示二次验证码，点击刷新图标重新获取 |
| HD | 高清模式切换，实际触发 `handleReconnect('HD')` |
| 文件管理 | 打开 FileManagerDrawer 抽屉 |
| 直播管理 | 仅 `AIBOX_L02` 芯片设备显示 |
| [更多] | 下拉菜单，含设备操作 + 已安装应用 |

### 5.3 投屏区域

- 背景色：黑色 (`#000`)
- 尺寸：宽度 = 机身内容区宽度 - 12px（左右各 6px 机身 = 2px 金属缝 + 4px 留白），高度 = 宽度 × 设备宽高比（`largeScreenDisplaySize` / `largeScreenBoxSize`；未收到设备宽高比上报时按 1.77 兜底）
- 画面四周一圈机身中框：`.gy-drag-modal-body--large`（左右各 2px）+ `.gy-drag-modal-body--large .relative`（上下左右各 4px padding，底色 = `--scrcpy-shell-bg`，圆角 = 中框内圈圆角 - 2px）；因此画面比额头/下巴窄，不再与额头/下巴等宽
- 小屏卡片画面同样**比机身窄一圈**（与大小屏同口径），画面宽 = 机身内容区宽 - 12px；「内嵌开孔」不再是某个形态专属
- 小屏机身高度 = hover 操作条（`isHeaderBtn` 时 25px）+ 额头 44px + 画面高度 + 开孔上下留白 8px，由 `smallCardHeaderHeight / smallHoverHeaderHeight / smallScreenPad` 计算，不再写死旧版的「47 + 25」
- 占位状态：
  - `OFFLINE` → "设备离线"
  - `ONLINE` 但无 `connIp` → "无连接 IP"
  - 其他 → 加载旋转动画 + "连接设备中"

### 5.4 底部控制栏（可选）

| 按钮 | 对应操作 |
|---|---|
| 返回 (◀) | `AndroidKeyCode.AndroidBack` |
| 主页 (🏠) | `AndroidKeyCode.AndroidHome` |
| 任务 (▣) | `AndroidKeyCode.AndroidAppSwitch` |
| 清除 | `AndroidKeyCode.ContextMenu` |
| 设置 (⚙) | 打开系统设置 (`webAdbRef.openSetting()`) |

---

## 6. 核心功能操作

### 6.1 连接管理

#### 实时模式 vs 快照模式

```
realTimeScrcpy = true (默认)
  ├── 小屏 → 实时流
  └── 大屏 → 实时流

realTimeScrcpy = false
  ├── 小屏 → 单帧快照 (switchToSnapshot)
  └── 大屏 → 实时流
```

ADB 设备由 `syncConnectionMode(trigger)` 驱动：
- `trigger = 'isLarge'`：大小屏切换时触发
- `trigger = 'realtime'`：`realTimeScrcpy` 属性变化时触发

云机（Vmaos）不走 `syncConnectionMode`（内部对该类型直接 return），模式切换由 `Vmaos` 的 `real-time` 属性驱动：
- 小屏 + `realTimeScrcpy = false`：连上后取首帧并立即断开 WebRTC，只保留静态图（`snapshotSrc`）
- 从控（`GroupFollowerPreview`）走 HTTP 截图轮询：`realTimeScrcpy = false` 时只取首帧后停止轮询并定格
- 打开大屏 / 打开实时投屏：重新 `connect()` 恢复实时流（快照断开时用掉的手动票据会被标记消费，重连回退后端取新票）

> 云机快照期间数据通道已断开，`sendInput`、音量、导航等操作不可用；恢复实时后自动可用。

#### 高清模式

```
setScrcpyHD(true)  → handleReconnect('HD')   // 高清
setScrcpyHD(false) → handleReconnect('lange') // 普通
```

#### 重连

```ts
// 基本重连
await webAdbRef.value?.reconnect?.()

// 指定画质重连
await webAdbRef.value?.reconnect?.('HD')
```

### 6.2 设备操作 (runByName)

操作通过 `runByName(name, payload)` 统一分发：

```ts
await scrcpyCustomizeFn('SHUTDOWN')     // 关机
await scrcpyCustomizeFn('SHUTDOWN')     // 关机 → 刷新列表 + 关闭投屏
await scrcpyCustomizeFn('POWER_ON')     // 开机 → 刷新列表 + 重连
await scrcpyCustomizeFn('RESTART')      // 重启 → 刷新列表 + 重连
await scrcpyCustomizeFn('REFRESH')      // 重连投屏
await scrcpyCustomizeFn('ROTATE')       // 旋转屏幕
await scrcpyCustomizeFn('RESTORE_RESOLUTION')  // 恢复分辨率
await scrcpyCustomizeFn('SCREENSHOT_TO_ALBUM') // 截图到设备相册
await scrcpyCustomizeFn('SCREENSHOT_TO_COMPUTER') // 截图到电脑
await scrcpyCustomizeFn('SETUP')        // 打开系统设置
await scrcpyCustomizeFn('VOLUME_UP')    // 音量+
await scrcpyCustomizeFn('VOLUME_DOWN')  // 音量-
await scrcpyCustomizeFn('GoUrl')        // 导航到 URL (默认 ip138.com)
await scrcpyCustomizeFn('HOME')         // Home 键
await scrcpyCustomizeFn('BACK')         // 返回键
await scrcpyCustomizeFn('APP_SWITCH')   // 应用切换
await scrcpyCustomizeFn('POWER')        // 电源键
await scrcpyCustomizeFn('RESOLUTION_RATIO', { ratioValue: '1920x1080' })
await scrcpyCustomizeFn('LOCATION', { locationReqVo: {...} })
```

**弹窗类操作**（需先打开弹窗，提交后再执行）：

| 操作 | 对应弹窗 | Store 标志位 |
|---|---|---|
| `LOCATION` | 修改定位 | `visibleLocationForm` |
| `RESOLUTION_RATIO` | 修改分辨率 | `visibleResolutionRatio` |
| `UPLOAD_APK` / `APK` | 上传 APK | `visibleAPK` |

### 6.3 应用管理

#### 已安装应用列表

```ts
// 自动拉取条件：
// 1. 当前为大屏
// 2. 设备有 deviceIp
// 3. showDropdownTab = true

// 手动拉取
await webAdbRef.value?.reloadDeviceAppList()

// 启动应用
scrcpyCustomizeFn('OpenApp', {
  packageName: 'com.tencent.mm',
  activityName: '.ui.LauncherUI'
})
```

#### 应用快捷方式

[更多] 下拉菜单中，分隔线下方显示已安装应用列表。点击应用行自动启动：

```ts
// 触发 openAppShortcut(item)
webAdbRef.value?.openApp?.({
  packageName: item.packageName,
  activityName: item.activityName,
})
```

### 6.4 文件管理

```vue
<!-- 通过 FileManagerDrawer 子组件实现 -->
<FileManagerDrawer
  v-if="props.showFileManager"
  :device="webAdbDevice"
/>
```

功能：浏览设备文件系统、上传/下载文件。

### 6.5 直播管理

仅 `AIBOX_L02` 芯片设备显示：

```vue
<LiveManage
  v-if="props.showLiveManage && deviceDetailInfo.chipCode === 'AIBOX_L02'"
  :device="webAdbDevice"
/>
```

### 6.6 模拟相机（AIBOX 专用）

仅 `AIBOX_L02` 设备支持。点击后在 Popover 中显示二维码，可扫码或在浏览器中打开相机页面：

```ts
// 生成相机页面 URL
cameraQrPageUrl = `${origin}/camera_web/index.html?padCode=VM${deviceCode}&remoteWsIp=${host}&remoteWsPort=5092/${connIp}/${wsPort}`
```

### 6.7 二维码验证码

当 `showRefreshCode = true` 且当前大屏设备有 `twiceCheck` 时启用：

```ts
// 获取验证码
await getQrCode()
// API: getAccountSecApi(twiceCheck)

// 自动清空条件：非大屏 / 关闭显示 / 无 twiceCheck
```

### 6.8 别名编辑

**触发条件**：小屏模式 + `isHeaderBtn = true`

1. 双击设备别名 → 进入编辑模式，输入框自动聚焦
2. 修改别名（限 10 字符）
3. **Enter** 提交 / **Esc** 取消 / **失焦** 提交

```ts
// API 调用
await modifyDeviceAliasApi({ deviceAliases: newName, deviceId })

// 本地同步（投屏矩阵模式）
// 更新 checkDeviceList / deviceListAll / treeDeviceList / scrcpyRow
```

### 6.9 跨设备消息广播

当大屏设备触发操作后，将相同消息广播给所有已勾选设备：

```ts
// 场景：在一台设备上打开应用，同步到其他已勾选设备
handleMessageSent({ buffer, type })
// 对于 am start 命令，每个设备间延迟 300ms
```

### 6.10 设备状态同步

操作（关机/开机/重启）成功后，自动同步：

| Store | 同步内容 |
|---|---|
| `projectionMatrixStore` | `checkDeviceList`、`treeDeviceList`（仅投屏矩阵） |
| `promotionStore` | `checkDeviceList`、`scrcpyRow`（仅推广） |
| 父组件 | 通过 `inject('updateDetailStatus')` 通知 |

---

## 7. 暴露方法（供父组件调用）

```ts
// 通过 ref 获取组件实例
const scrcpyRef = ref<InstanceType<typeof ScrcpyAll>>()

// 1. 悬停刷新成功后回调
scrcpyRef.value?.handleHoverRefreshSuccess()

// 2. 刷新并重连（可指定画质）
await scrcpyRef.value?.refreshSuccess('HD')

// 3. 重新加载已安装应用列表
await scrcpyRef.value?.reloadDeviceAppList()

// 4. 自定义操作入口（统一调用）
await scrcpyRef.value?.scrcpyCustomizeFn('SHUTDOWN')
await scrcpyRef.value?.scrcpyCustomizeFn('OpenApp', {
  packageName: 'com.tencent.mm',
  activityName: '.ui.LauncherUI'
})
```

---

## 8. 数据流与状态管理

### 8.1 设备数据合并流程

```
props.device (投屏行数据)
       │
       ├─── deviceId 变化 → loadDeviceDetailAndPatch()
       │         │
       │         ├─ getDeviceDetailApi(id) → deviceDetailInfo
       │         │
       │         └─ patchWebAdbDevice()
       │               │
       │               └─ webAdbDevice = { ...deviceDetailInfo, ...props.device,
       │                                    serial: deviceIp || connIp }
       │
       └─── deviceStatus 变化 → patchWebAdbDevice()（仅更新 status）
```

### 8.2 依赖的 Store

| Store | 文件 | 用途 |
|---|---|---|
| `useProjectionMatrixStore` | `store/` | 投屏矩阵：设备列表、已勾选、套件树、切换模式 |
| `useAccountPromotionScrcpyStore` | `store/modules/AccountPromotionScrcpy` | 推广：设备列表、弹窗状态 |
| `useScrcpyStore` | `store/scrcpy` | 全局：设备 WebSocket 注册表 |
| `useDictStore` | `store/` | 字典：操作菜单项 |

### 8.3 Composable

| Composable | 文件 | 用途 |
|---|---|---|
| `useScrcpyDeviceStatus` | `composables/useScrcpyDeviceStatus` | 投屏矩阵/推广设备状态同步 |

### 8.4 关键计算属性

| 属性 | 说明 |
|---|---|
| `isLarge` | 当前设备是否为大屏（匹配 `scrcpyRow.deviceId`） |
| `isProjectionMatrixScrcpy` | 是否有 `resolveDeviceIdsForUpdate`（投屏矩阵场景） |
| `activeScrcpyRow` | 当前活跃的投屏行（根据场景选择 projectionMatrix 或 promotion store） |
| `checkedIps` | 所有已勾选设备的 IP 列表（用于消息广播） |
| `btnList` | 合并 MOBILE_FUNCTION + MOBILE_ADB_FUNCTION 字典项 |
| `btnListMenu` | 过滤后的菜单项（排除 DEVICE_ID/IP，部分排除 SIMULATE_CAMERA） |
| `headerTooltipColumns` | 设备信息提示列（投屏矩阵含全字段，推广隐藏 IMEI/型号/系统版本） |
| `simulateCameraQrSupported` | 当前设备是否为 AIBOX_L02（支持模拟相机） |
| `cameraQrPageUrl` | 模拟相机页面的完整 URL |

---

## 9. 接入示例

### 9.1 投屏矩阵列表页

```vue
<template>
  <ScrcpyAll
    v-for="device in devices"
    :key="device.deviceId"
    :device="device"
    :is-header-btn="true"
    :show-checkbox="true"
    :show-operation-tab="true"
    :show-refresh-code="true"
    :resolve-device-ids-for-update="resolveDeviceIds"
  />
</template>

<script setup lang="ts">
import ScrcpyAll from '#/components/Scrcpy/WebAdb/index.vue'

const devices = ref<DeviceRow[]>(...)

function resolveDeviceIds() {
  return checkedDevices.value.map(d => d.deviceId)
}
</script>
```

### 9.2 推广页内嵌大屏

```vue
<template>
  <ScrcpyAll
    :device="currentDevice"
    :is-header-btn="false"
    :show-checkbox="false"
    :show-dropdown-tab="true"
    :show-file-manager="true"
    :auto-go-url="true"
  />
</template>

<script setup lang="ts">
import ScrcpyAll from '#/components/Scrcpy/WebAdb/index.vue'

const currentDevice = ref<DeviceRow>({
  deviceId: 'xxx',
  deviceIp: '192.168.1.100',
  deviceAliases: 'test-device',
  // ...
})
</script>
```

### 9.3 带自定义回调

```vue
<template>
  <ScrcpyAll
    ref="scrcpyRef"
    :device="currentDevice"
    :batch-scrcpy-refresh="onBatchRefresh"
    :show-refresh-code="true"
  />
</template>

<script setup lang="ts">
import ScrcpyAll from '#/components/Scrcpy/WebAdb/index.vue'

const scrcpyRef = ref()

function onBatchRefresh(params, res) {
  console.log('操作完成:', params.operation)
  // 自定义刷新逻辑
}

// 外部调用操作
function doShutdown() {
  scrcpyRef.value?.scrcpyCustomizeFn('SHUTDOWN')
}
</script>
```

---

## 10. 常见问题

### Q1: 小屏点击无反应，不切换大屏？

**检查项**：
1. 当前 `props.device.deviceId` 是否存在
2. 别名编辑模式是否激活（编辑中不允许切换）
3. 投屏矩阵场景下 `projectionMatrixStore.isSmallControl` 是否为 true（小屏控制模式不切换）

### Q2: 如何控制投屏画质？

```ts
// HD 高清
scrcpyRef.value?.scrcpyCustomizeFn('RESOLUTION_RATIO', { ratioValue: '1920x1080' })

// 恢复默认分辨率
scrcpyRef.value?.scrcpyCustomizeFn('RESTORE_RESOLUTION')

// 直接重连指定画质
scrcpyRef.value?.refreshSuccess('HD')
```

### Q3: 投屏矩阵和推广场景如何区分？

- `props.resolveDeviceIdsForUpdate` 存在 → 投屏矩阵 → 使用 `projectionMatrixStore`
- `props.resolveDeviceIdsForUpdate` 不存在 → 推广/账户 → 使用 `promotionStore`

### Q4: 设备离线时显示什么？

投屏区域显示占位状态：
- `deviceStatus === 'OFFLINE'` → "设备离线"
- `deviceStatus === 'ONLINE'` 且无 `connIp` → "无连接 IP"
- 其他状态 → 加载旋转动画 + "连接设备中"

### Q5: 如何让投屏连接后自动打开网页？

设置 `autoGoUrl` 为 `true`，底层 `WebAdb` 组件连接后会自动导航到 `https://ping0.cc/`。


### Q6: 别名编辑失败如何处理？

- 超过 10 个字符 → 提示"请勿超过限制字符数"，聚焦输入框
- API 调用失败 → 提示"操作失败"，保持编辑状态（不关闭输入框）

### Q7: 文件管理和直播管理的显示条件？

- 文件管理：`showFileManager = true` 即可
- 直播管理：`showLiveManage = true` **且** 设备 `chipCode === 'AIBOX_L02'`
- 模拟相机：设备 `chipCode === 'AIBOX_L02'`

### Q8: 开启小屏群控时提示「云机设备暂不支持小屏群控」？

云机设备不支持小屏群控。开启小屏群控前会遍历当前投屏列表（`checkDeviceList`）全量校验，只要存在任意云机设备（`hasCloudDevice` 命中 `resolveViewerKind === 'vmaos'`）就拦截本次开启，并提示：

> 当前投屏列表中包含云机设备，云机设备暂不支持小屏群控

同时会把开关回滚为关闭、清空 `scrcpyRows`，不进入群控初始化流程。列表动态变化（新增 / 移除 / 切换分组）时也会复核，已开启状态下新增云机会自动关闭小屏群控。

---

## 附录 A：完整文件结构

```
apps/web-ele/src/components/Scrcpy/WebAdb/
├── index.vue                              # 主组件 (1244 行)
├── constants.ts                           # 类型定义、操作映射、工具函数
├── css/
│   ├── index.scss                         # 组件 scoped 样式 (488 行)
│   └── index.global.scss                  # Teleport 全局样式 (27 行)
└── components/
    ├── HoverHeader.vue                    # 小屏悬停操作栏
    ├── SimulateCameraQrPopover.vue        # 模拟相机二维码弹窗
    ├── SimulateCameraQrWithLogo.vue       # 带 Logo 的二维码渲染
    └── FooterBtn/
        └── index.vue                      # 大屏底部控制栏
```

## 附录 B：外部依赖

| 包 | 用途 |
|---|---|
| `@yume-chan/scrcpy` | ADB 投屏协议（AndroidKeyCode、AndroidKeyEventAction） |
| `element-plus` | UI 组件库（Tooltip、Popover、Dropdown、Checkbox、Icon） |
| `@element-plus/icons-vue` | 图标（Close、RefreshRight） |
| `@vben/locales` | 国际化 (`$t`) |

## 附录 C：操作名称速查表

| 操作名 (normalized) | 别名 | 类型 | 说明 |
|---|---|---|---|
| `SHUTDOWN` | — | 远程 | 关机 + 关闭投屏 |
| `POWER_ON` | — | 远程 | 开机 + 重连 |
| `RESTART` | — | 远程 | 重启 + 重连 |
| `REFRESH` | — | 本地 | 重连投屏 |
| `ROTATE` | — | 本地 | 旋转屏幕 |
| `RESTORE_RESOLUTION` | — | 本地 | 恢复默认分辨率 |
| `SCREENSHOT_TO_ALBUM` | — | 本地 | 截图到设备相册 |
| `SCREENSHOT_TO_COMPUTER` | — | 本地 | 截图下载到电脑 |
| `SETUP` | `SET_UP` | 本地 | 打开系统设置 |
| `VOLUME_UP` | `VolumeUp` | 本地 | 音量+ |
| `VOLUME_DOWN` | `VolumeDown` | 本地 | 音量- |
| `GO_URL` | `GoUrl` | 本地 | 打开 URL |
| `HOME` | — | ADB | Home 键 |
| `BACK` | — | ADB | 返回键 |
| `APP_SWITCH` | — | ADB | 应用切换 |
| `POWER` | — | ADB | 电源键 |
| `LOCATION` | `SET_LOCATION_MODAL` | 弹窗 | 修改定位 |
| `RESOLUTION_RATIO` | `SET_RESOLUTION_RATIO_MODAL` | 弹窗 | 修改分辨率 |
| `UPLOAD_APK` | `SET_APK_MODAL` / `APK` | 弹窗 | 上传 APK |
| `SIMULATE_CAMERA` | — | 专用 | AIBOX 模拟相机 |
| `OpenApp` | — | 专用 | 启动指定应用 |

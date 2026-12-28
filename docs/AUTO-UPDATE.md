# 应用自动更新：设计与验证说明

## 行为

1. **每天自动检测一次**：应用启动 45 秒后检测一次，之后每小时看一眼，距上次检测满 24 小时才再检测（时间记在 `~/.callfans/config/update-state.json`）。也可在「高性能设置 → 应用更新」里手动检测。
2. **有新版本就提示下载**：右上角弹通知（下载 / 忽略此版本），设置页里的卡片也会显示。忽略的版本不再自动提示，手动检测仍会提示。
3. **下载后校验**：下载到 `~/.callfans/updates/`，用 Release 里的 `SHA256SUMS.txt` 校验；没有校验和文件或哈希不一致一律丢弃，不安装。
4. **空闲才安装**：下载完成后每分钟问一次本机后端（`GET /lite/update/idle`，数设备任务的排队+运行数），**连续两次空闲**才弹窗询问「现在安装并重启 / 稍后」；选稍后 1 小时后再问。在界面点「立即安装」也一样：有任务在执行就拒绝。查不到后端也当作不空闲。
5. **安装**：
   - macOS：应用退出后由临时脚本挂载 dmg → 备份旧 app → `ditto` 新 app → `codesign --verify` → 失败则还原 → 重新打开。
   - Windows：应用退出后由 PowerShell 等待旧进程退出，静默运行 NSIS 安装程序（`/S --updated --force-run`）。脚本通过 `-EncodedCommand`（UTF-16LE）+ 环境变量传参，避免中文 Windows 按 ANSI 读取脚本或路径含空格时失败；脚本启动后会先写就绪标记，Electron 收到标记才退出应用（10 秒内未就绪则保留应用并打开安装包向导兜底，不再退出后无反应）；安装进程用 `WaitForExit(180000)` 等待而不是 `Start-Process -Wait`，避免等待新启动的 app 进程树；静默安装异常时自动打开交互式安装向导作为兜底，安装成功但未自动启动时会启动新 exe；过程记录到 `~/.callfans/logs/update-install.log`。
   - 说明：Windows 旧版本（低于 1.0.109）自带的更新脚本仍是有缺陷的旧逻辑，需要手动运行一次新版安装包；之后即可使用上面的更新流程。

## 更新源

默认 `https://api.github.com/repos/lei-q/callfans-lite/releases/latest`（公开仓库，匿名即可；只看正式版，不含预发布和草稿）。
可在 `~/.callfans/config/update.json` 写 `{"feedUrl": "https://..."}` 换成别的源（必须 https）。

**下载地址**：国内直连 GitHub Release 常年几 KB/s，还会中途卡死（原来 30 秒没有新数据就报 `timeout`，340MB 的包基本下不完）。
现在安装包走「直连 + 镜像前缀」多地址尝试 + **断点续传**：每个地址失败后保留 `.part`，换下一个地址带 `Range` 从断点接着下，
全部下完才用 `SHA256SUMS.txt` 校验。
- 默认镜像：`https://ghfast.top/`、`https://gh-proxy.com/`（镜像地址 = 前缀 + 原始 GitHub 地址）；
- 覆盖：`update.json` 里写 `{"downloadMirrors": ["https://你的镜像/"]}`；
- 校验和文件只从 GitHub 主地址取；镜像是不受信中转，拿到的东西哈希对不上就丢弃。

**走系统代理**：Electron 主进程里的 `https.get`（Node 的 http 栈）**不认 macOS 的系统代理**——用户开了代理，
浏览器飞快，应用却直连 GitHub，实测只有 ~10KB/s，340MB 的包必然超时。现在更新请求走 Electron 的 `net`
（Chromium 网络栈，自动用系统代理）：
- 安装包下载优先走代理（实测 4–10MB/s），失败再试直连/镜像；
- 更新源和 `SHA256SUMS.txt` **直连优先**，失败再走代理——共用代理出口 IP 容易触发 GitHub API 的 403 限流；
- 纯 node 环境（单测）仍用 http/https 直连。

**依赖 CI 的产物命名**：`CallFans-Lite-<版本>-<mac|win>-<x64|arm64>.<dmg|exe>` 和 `SHA256SUMS.txt`（见 `docs/CI-CD.md`），改命名要同步改 `desktop/updater-core.js` 的 `pickAssets`。

## 为什么不用 electron-updater

macOS 的自动更新（Squirrel.Mac）要求应用有开发者签名，当前只有 ad-hoc 签名，用不了；所以自己实现「校验哈希 + 退出后替换」。

## 安全

- 只信任 https（本机调试 http://127.0.0.1 除外），重定向最多 5 次；响应与安装包大小有上限。
- 不校验哈希不安装；安装包文件权限 0600；`/lite/update/idle` 仅回环、不能带 Origin、免登录、只返回数量。
- IPC 只响应本机后端页面发来的请求。
- 安装包没有开发者签名也没有公证：校验哈希只能保证「下载的就是 Release 里发布的那个文件」，不能防止 Release 本身被替换（如 GitHub 账号被盗）。

## 代码

- `desktop/updater-core.js`（版本比较、选包、校验和、检测节奏、空闲判定）、`desktop/updater.js`（检测/下载/校验/等空闲/安装流程）、`desktop/main.js`（接入、安装脚本、IPC）、`desktop/preload.js`（暴露给页面）。
- 后端 `LiteUpdateController`、`LiteScriptRunner.activeCount()`；前端 `AppUpdateCard.vue`、`AppUpdateWatcher.vue`、`api/core/app-update.ts`。

## 验证

- Electron 里实测：`net` 通道 `Range` 拉 4MB 用 0.4–0.5 秒（4–10MB/s），同机 node 直连只有 ~10KB/s；更新源直连取到 `v1.0.64`。
- `cd desktop && npm test`：24 个（版本比较、选包、校验和、https 限制、每日节奏、空闲门；本地假 Release 服务跑通 检测→下载→哈希校验、哈希错误丢弃、缺校验和拒绝、忽略版本、空闲/忙碌时的立即安装、检测失败；`updater-download.test.js` 覆盖断线续传、镜像兜底、哈希不符丢弃）。
- 后端 `LiteUpdateControllerTest`（空闲/忙碌、非回环与带 Origin 被拒）；前端 `AppUpdate.test.ts`。
- 对真实的 GitHub Release 验证了检测（1.0.32 发现 1.0.33；1.0.33 判定为最新）。

## 未验证

- **真实的下载 + 安装 + 重启**（没有比 1.0.33 更新的 Release 可供实装；macOS 替换脚本、Windows 静默安装都没有在真机上跑过）。
- 「连续两次空闲后弹窗」的定时流程（每分钟轮询，没有写端到端用例）。
- Windows 的 NSIS `/S` 静默安装行为和安装后是否自动启动。
- 未签名应用在 macOS 上被替换后是否触发新的 Gatekeeper 提示（预期不会，因为下载不带隔离属性，但没实测）。
- 空闲只统计「设备任务排队/运行中」，不包含计划里即将到点但尚未排队的任务。

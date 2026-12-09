# 设备录入（真机 / 云机 / 盒子）

Platform 侧栏原来的「云手机 → 服务器管理」改为 **设备录入**，下分三个子菜单：

| 菜单 | 路径 | 说明 |
| --- | --- | --- |
| 真机 | `/platform/deviceEntry/real` | USB / 局域网接入的手机，确认后才录入平台 |
| 云机 | `/platform/deviceEntry/cloud` | 按云机平台地址 + AK/SK 拉取板卡，创建节点并录入云机设备 |
| 盒子 | `/platform/deviceEntry/box` | 本地 ARM 服务器 / AIBOX，沿用原「创建服务」表单 |

旧地址 `/cloud-phone/arm`、`/platform/cloudPhone/node` 保留跳转，分别落到盒子和节点页。

## 真机

1. 桌面端启动后 `LiteAdbDeviceService` 每 3 秒执行一次 `adb devices -l`。
2. 已录入的设备照旧刷新在线状态和电量；**新检测到的设备不再自动入库**，先放进待确认列表：
   - 页面顶部「待确认的真机」卡片；
   - 右下角弹窗（每批设备只弹一次）。
3. 点「录入」才写入 `mobile_device`（`is_real_phone=1`，`asset_source=LOCAL_USB/LOCAL_LAN`），随后出现在设备列表和投屏矩阵。
4. 点「暂不录入」在拔出重插前不再提示；设备拔掉后待确认/拒绝记录都会清掉。
5. 「移除」是软删除，同时把该序列号加入忽略列表，避免还插着时立刻又弹窗。

接口（仅本机回环 + 已登录）：

- `GET  /lite/devices/real`：adb 是否可用、待确认设备、已录入设备
- `POST /lite/devices/real/accept` `{ "serials": ["..."] }`
- `POST /lite/devices/real/ignore` `{ "serials": ["..."] }`
- `POST /lite/devices/real/remove` `{ "ids": [1, 2] }`

## 云机

云机平台的地址、AK/SK 在「高性能设置 → 云机平台」配置，保存在 `<callfans.home>/config/cloud.json`（0600），SK 不回显。
**保存后需要重启后端才生效**；云机页面会标出「配置未生效」并禁用同步。

点「创建节点并刷新设备」时：

1. 用已生效的 AK/SK 调开放平台；
2. 复用已有的云机服务器（`mobile_arm_server.chip_code=CLOUD_PHONE`，优先「云机平台」；一台都没有才创建），避免同一批云机重复入库；
3. `CloudPhoneNodeService` 拉全部板卡，一块板卡对应一个节点，新增板卡补节点、已有板卡复用主键；
4. `CloudPhoneDeviceService` 按板卡下的云机增量写入 `mobile_device`，已存在的设备只刷新运行画像；
5. 回写节点设备数与在线状态，返回本次节点数/设备数。

接口：

- `GET  /lite/devices/cloud`：配置状态（含 `runningConfigured`、`pendingRestart`）+ 云机服务器列表
- `POST /lite/devices/cloud/sync`：同步；未配置/未生效时返回 400

## 盒子

盒子页复用原「服务器管理」的创建服务表单（IP、名称、厂商、节点/容器网段、芯片、节点账号密码等），
列表通过 `GET /lite/devices/box` 分页，自动排除 `CLOUD_PHONE` 和本机 `USB` 伪服务器。
保存后在列表点「节点」进入节点页，选中节点「刷新」即可把盒子上的设备录入平台。

## 安全与限制

- 所有 `/lite/devices/**` 接口沿用 Lite 约定：只允许 `127.0.0.1/::1` 访问，且需要登录。
- 云机凭据不写日志、不回显；同步失败只返回平台 `code/message/traceId` 或异常类型。
- 真机序列号按白名单字符校验后才写入数据库，adb 命令全部用参数数组调用（不经 shell）。
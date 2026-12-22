---
name: projection-recovery
title: 投屏与实时画面异常恢复
module: 投屏
description: 实时投屏失败、投屏黑屏/卡死、投屏断开、投屏服务启动失败、投屏数量上限、截图失败时使用
keywords: [投屏, 实时投屏, 投屏失败, 投屏黑屏, 投屏卡死, 投屏断开, 投屏服务启动失败, scrcpy, 视频流, 画面, 截图, websocket, 4005, 解码失败, 投屏数量, 达上限, 投影]
operations: [check_projection_status, recover_projection, check_adb_status, restart_adb_server, read_app_logs, diagnose_local_system]
---

## 适用报错
实时投屏不可用、投屏服务启动失败、无法获取投屏票据、投屏黑屏/卡死/画面不动、投屏断开、WebSocket 4005/4003、解码失败、不支持的视频格式、实时投屏数量已达上限、截图获取失败、设备离线导致无法投屏。

## 处理步骤
1. 先看异常上下文里的最上游错误日志（logs.errorTrace / backendLog / logs.taskLogs），确认是设备离线、adb 异常、scrcpy 启动失败、投屏会话卡住、数量上限还是浏览器解码问题，不要只看弹窗提示。
2. 调用 check_projection_status（带上 device_id，或 serial）查看：adb 是否可用与设备状态、当前实时投屏会话（serial/viewers/closed/serverAlive）、目标设备是否可用、最近投屏相关日志。
3. 设备离线 / unauthorized / offline：先调用 recover_projection（会重置投屏会话、清理连接失败缓存、重启 adb 服务并重新校验设备与截图）；仍不可用则结合 adb-connection 技能处理（USB 调试授权、数据线/USB 口、无线调试、驱动）。
4. 实时投屏失败、黑屏、卡死或流断开：调用 recover_projection 重置该设备的 scrcpy 会话与 adb forward（不删设备数据），成功后提示用户重新打开大窗/实时投屏验证；若仍黑屏，让用户改用截图模式或降低画质档位。
5. 提示「实时投屏数量已达上限」：关闭部分正在投屏的窗口，或用 recover_projection（不带 device_id 或指定 device_id）关闭空闲/残留会话释放路数。
6. 设备不支持编码 / 解码失败 / 浏览器不支持 WebCodecs：不要反复重启；建议切换截图模式、更换设备或使用支持的浏览器/客户端。
7. 截图获取失败：check_projection_status / check_adb_status 确认设备在线与 adb 正常；必要时 recover_projection 后重新获取画面；确认设备没有锁屏/关机。
8. 云机使用 WebRTC 投屏，不走本机 adb；若云机页面投屏失败，检查网络与云机/节点状态，按 cloud-phone-box 技能处理或联系管理员。
9. recover_projection 返回 success=false 时必须如实把 failureReason 告诉用户（例如设备仍离线、云机不走 adb、截图校验失败），不要声称已恢复。

## 处理不了时的建议
- 先执行 recover_projection 重置投屏环境并重新打开投屏；仍失败时换 USB 数据线/USB 口或改用无线调试。
- 实时投屏仍不可用时改用截图模式；关闭其他投屏窗口释放实时投屏路数；重启 CallFans Lite 后再试。
- 云机/ARM 节点投屏失败时检查网络/VPN与节点服务，必要时联系管理员；保留设备 IP、错误日志和请求 ID 反馈。

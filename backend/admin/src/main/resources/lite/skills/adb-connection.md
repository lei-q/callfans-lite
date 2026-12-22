---
name: adb-connection
title: adb 与真机连接
module: 真机与 adb
description: 设备离线、设备列表为空、unauthorized、adb devices 看不到设备、USB 或无线调试连接失败时使用
keywords: [设备离线, 设备列表为空, unauthorized, offline, adb devices, usb, 无线调试, 真机, 连接失败]
operations: [check_adb_status, restart_adb_server, find_devices, diagnose_local_system]
---

## 适用报错
设备离线、设备列表为空、unauthorized、adb devices 看不到设备、USB 连接失败、无线调试连接失败、adb server 异常。

## 处理步骤
1. 先用 check_adb_status 确认 adb 已安装、adb 路径、专用端口和当前 adb devices 输出；未安装则按 runtime-env 技能安装。
2. USB 真机：确认数据线支持数据传输，手机已开启「开发者选项 → USB 调试」；连接后在手机上点「允许 USB 调试」并勾选始终允许。
3. 设备显示 unauthorized：在手机上撤销 USB 调试授权后重新插线并允许；或调用 restart_adb_server（用户确认后执行 kill-server/start-server）。
4. 设备显示 offline：重新插拔数据线；执行 restart_adb_server；仍未恢复时重启 CallFans Lite。
5. 无线调试/局域网（Android 11+）：手机开发者选项打开「无线调试」，在「设备录入 → 真机 → 局域网发现」扫描或输入 IP:端口；配对码为 6 位数字，配对后再连接。
6. 还是找不到设备：检查系统 USB 驱动（Windows 安装手机厂商驱动）、macOS 是否允许应用访问设备、更换 USB 口或数据线。

## 处理不了时的建议
- 先重启 adb 服务并重新插拔；换数据线/换 USB 口/换电脑。
- 改用「无线调试 / 局域网发现」连接；仍不行时换一台真机先用并保留日志反馈。

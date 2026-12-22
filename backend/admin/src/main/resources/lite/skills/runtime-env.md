---
name: runtime-env
title: 运行环境（adb / Node.js / Appium / Python）
module: 运行环境
description: 缺少 adb、Node.js、Appium、Python 脚本环境，环境变量未生效或安装失败时使用
keywords: [adb, node, nodejs, appium, python, 环境变量, 运行环境, sma_autoui, 找不到adb, 未安装]
operations: [check_runtime_env, install_runtime_env, configure_runtime_env, diagnose_local_system]
---

## 适用报错
找不到 adb、adb 不可用、node/npm 不存在、Appium 未安装、Python 环境缺失、sma_autoui 无法导入、脚本无法启动、环境变量未生效。

## 处理步骤
1. 先用 check_runtime_env 查看 adb、Node.js、Appium、Python 各组件是否已安装和是否可一键安装。
2. adb 未安装：安装 adb（约 10MB），安装后会自动写入 PATH 与 ANDROID_HOME，需要重启应用生效。
3. Node.js 未安装：安装 Node.js，可选择国内镜像（mirror）或官方源（official）；也可自行安装 LTS 版本。Appium 依赖 Node.js，先装 Node.js。
4. Appium 未安装：先确保 Node.js 已就绪，再安装 Appium（约 100MB），安装程序会自动安装 UiAutomator2 驱动。
5. Python 脚本环境未安装：安装 Python 3.12 与 sma-autoui 依赖；下载慢时可切换下载源。
6. 运行时已安装但环境变量未生效：调用 configure_runtime_env 重新生成并写入环境变量（PATH、ANDROID_HOME、SDK_ROOT、APPIUM_HOME、VIRTUAL_ENV），然后必须提示用户完全退出并重启 CallFans Lite。
7. 安装失败：用 diagnose_local_system 或 read_app_logs 查看安装日志和磁盘空间；常见原因为网络超时（换源重试）、磁盘空间不足、目录无写权限（使用可写目录或管理员权限）。

## 处理不了时的建议
- 优先换下载源（国内镜像/官方源）重试；检查本机网络、代理、防火墙与磁盘空间。
- 仍失败时：手动安装对应运行时后执行 configure_runtime_env；或换一台设备/电脑执行，必要时联系管理员提供离线环境包。

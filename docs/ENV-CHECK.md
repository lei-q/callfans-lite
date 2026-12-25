# 运行环境检测（adb / Appium 不随安装包）

## 结论

检查了安装包（macOS `.app`、后端 jar、内置 JRE）：**没有 adb、Appium、scrcpy-server、Node.js、Python**，不需要移除。体积主要是 jar（约 240MB，含前端与脚本）和精简 JRE（约 80MB）。
CI 里新增了守卫（`.github/workflows/build.yml` 检查 jar 步骤）：jar 里一旦出现 `adb`、`appium`、`platform-tools`、`node_modules/appium` 就让构建失败。

## 安装后的检测与引导

- 登录进应用后检测一次（`EnvWatcher`）：缺必需项（adb、Appium、Python 脚本环境）就弹通知，「去安装」打开面板，「不再提醒」记住这组缺失项（缺失项变化后会再提醒）。
- 「设置 → 高性能设置 → 运行环境」卡片随时可查看、重新检测。
- 后端 `GET /lite/env/check`（回环 + 登录）返回每项的是否就绪、版本、说明、指引与官网链接。

| 项 | 必需 | 缺失时 |
|---|---|---|
| adb | 是 | **一键下载**（`POST /lite/env/install/adb`：国内镜像 + 官方源各下一次，哈希一致才安装，到 `~/.callfans/runtime/adb`） |
| Appium | 是 | 有 Node.js（26.15.1 或 22.22.2+ / 24.15+ / 26+）时**一键安装/升级**（`npm install appium@3.9.1` 到 `~/.callfans/runtime/appium`，先国内 npm 镜像再官方源；再装 Appium 3 对应的 UiAutomator2 驱动 `uiautomator2@8.7.3` 与 `@appium/images-plugin@5.0.2`，已装旧版/不匹配驱动或插件会先卸载再装；缺任何一项或版本不一致都提示重新安装）；没有 Node 先引导装 Node |
| Node.js | 否（装 Appium 需要） | 版本需满足 autoui/Appium 3 要求（22.22.2+ / 24.15+ / 26+）；可点「下载安装」自动下载内置 Node.js 26.15.1（免安装版，国内镜像 + 官方源校验 SHA256）到 `~/.callfans/runtime/node`；系统已有其它版本时给出官网指引 |
| Python 脚本环境 | 是 | **一键安装**（`POST /lite/env/install/python?source=mirror|official`：下载 python-build-standalone CPython 3.12 免安装包（固定版本 3.12.16+20261215，sha256 写死）解压到 `~/.callfans/runtime/python` → 创建虚拟环境 `~/.callfans/runtime/py` → 安装随包内置的 `sma-autoui 1.5.0` 加固 wheel（`lite/python/sma_autoui-1.5.0-*.whl`）并用 pip 补齐其第三方依赖；国内镜像优先（npmmirror 的 Python 构建 + 清华 / 阿里 PyPI），可选官方源（GitHub + PyPI），失败自动换另一个源；已装旧框架版本（如 1.3.x）会提示未就绪并升级）；脚本目录 `~/.callfans/runtime/scripts/by-id` 随包释放 |

## 行为变化

- **adb 不再在后台自动下载**：以前找不到 adb 时后端会自己下载（`callfans.adb.auto-download` 默认 true），现在默认 false，改为用户在「运行环境」里确认后下载。要恢复旧行为设 `callfans.adb.auto-download=true`。

## 验证与未验证

- 后端 `LiteEnvServiceTest`（缺失/已装的判断、版本读取、只能一键装 adb 与 Appium、非回环 403、非法 key 400）；前端 `EnvCheck.test.ts`（指引与按钮、安装后轮询并重新检测）。
- Python 一键安装：`PythonRuntimeInstallerTest`（5 个：版本清单 / sha256 / 国内镜像与官方源顺序 / tar.gz 解压含符号链接与路径穿越防护 / 下载跳转 + sha256 校验 / 虚拟环境路径）；前端 `EnvCheck.test.ts` 覆盖 Python 的「下载安装」按钮与下载源切换（默认国内镜像，可切官方源）。
- **未验证**：真实的 adb 下载与 Appium 的 npm 安装（没有实际联网跑过）；Windows 下的 Node/Appium 查找与安装（`.cmd` 路径处理没测）；Python 一键安装的真实联网下载（本机网络访问 npmmirror CDN / GitHub Release 很慢，未跑完整下载 + pip 安装；解压、校验、venv 迁移逻辑已单测）。
- 本机开发机 `~/.callfans/runtime` 下已经有 appium、py 等，所以在这台机器上看不到「缺失」的界面，需要在干净环境（或临时改 `CALLFANS_HOME`）才能看到完整引导流程。


## 版本核对（对齐 sma_autoui master）

- Python：3.12.16（python-build-standalone `20261215`，SHA256 固定），创建 `~/.callfans/runtime/py` 虚拟环境；依赖以安装包内置 `sma_autoui` wheel 的 `Requires-Dist` 为准，与 autoui `requirements.txt` 一致（`rapidocr>=3.0`、`onnxruntime>=1.20`、`numpy>=2.5.4`、`av>=14.0`、`sherpa-onnx>=1.10`、`sounddevice>=0.5`、`appium-python-client>=6.0.5` 等全部自动安装）。
- Node.js：autoui（`tools/desktop/env.py`、`tools/desktop/package.ps1`）对 Appium 3 要求 `^22.22.2 || ^24.15.0 || >=26.0.0`，Lite 一键安装固定 Node.js `26.15.1`（满足该范围，各平台 SHA256 固定）。
- Appium：`appium@3.9.1`。autoui master 的文档（`studio_docs/studio-deploy.md`、`integrated-prd.md`）和会话代码（`sma_autoui/driver/appium_session.py`）按 **Appium 3.x** 编写，因此固定为 3.x 线最新稳定版，不能装 npm `latest` 当前的 4.x。
- UiAutomator2 驱动：`uiautomator2@8.7.3`（3.x 线最新 8.x，peer `appium ^3.0.0-rc.2`；9.x/10.x 要求 Appium 4，不能用于 3.x）。
- images 插件：`@appium/images-plugin@5.0.2`（3.x 线最新 5.x，peer `appium ^3.0.0-beta.0`；autoui 模板图定位必需；安装后启动 Appium 自动带 `--use-plugins=images`）。
- 版本检测：Appium 3.9.1 / UiAutomator2 8.7.3 / images 5.0.2 必须全部精确匹配才算就绪；旧版 2.19、3.8 或 4.x，以及旧驱动/旧插件都会在一键安装或任务启动前自动卸载并重装为固定版本。
- Java：autoui 要求 JDK 11/17（UiAutomator2 驱动需要 `JAVA_HOME`）；Lite 启动 Appium 时自动把随包 JDK 17 运行时（`java.home`）写入 `JAVA_HOME` 并加入 `PATH`。
- adb：按需下载官方 platform-tools（Lite 国内镜像 + 官方源双源 SHA256 比对，与 autoui `env.py` 同源）。
- scrcpy-server：autoui 脚本用 wheel 内置 `sma_autoui/driver/assets/scrcpy-server-v4.1.jar`（由 `sma_autoui` 安装包自带，无需单独下载）；Lite 实时投屏另有内置 `scrcpy-server-v3.1` 下载逻辑，与脚本用的 4.1 互不冲突。
- 已实测：`appium@3.9.1` + `uiautomator2@8.7.3` + `@appium/images-plugin@5.0.2` 可正常安装，Appium 以 `--base-path /wd/hub --use-plugins=images` 启动后 `/wd/hub/status` 返回 200，驱动和 images 插件均被加载。

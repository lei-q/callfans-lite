# 内置 `sma-autoui` 框架 wheel

运行环境一键安装时直接从安装包内置资源安装，不再联网安装 PyPI 上的旧版本。

放置要求（文件名即 wheel 规范，版本必须与 `PythonRuntimeInstaller.SMA_AUTOUI_VERSION` 一致）：

- Windows x64：`sma_autoui-1.5.0-cp312-cp312-win_amd64.whl`
- Windows ARM64（可选）：`sma_autoui-1.5.0-cp312-cp312-win_arm64.whl`
- macOS arm64（可选）：`sma_autoui-1.5.0-cp312-cp312-macosx_11_0_arm64.whl`
- 通用纯 Python 兜底（可选）：`sma_autoui-1.5.0-py3-none-any.whl`

Windows 加固包由 `sma_autoui` 仓库（Gitee `master`）的
`python tools/desktop/build/step_framework.py` 生成，位于其 `dist/` 目录。
同一平台存在平台专用 wheel 时优先使用平台专用 wheel，否则退回 `py3-none-any`。

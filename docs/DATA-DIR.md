# 数据目录：~/.callfans

数据目录从 `~/CallFans` 改为 `~/.callfans`（数据库、配置、日志、runtime、存储都在里面）。

## 升级迁移（自动）

- 第一次用新版启动时，若 `~/.callfans` 不存在而 `~/CallFans` 是真实目录，就把它**整体改名**为 `~/.callfans`（同一磁盘上是原子、瞬间完成，不复制数据），并在原位置留一个指向新目录的符号链接（Windows 不建）。符号链接让旧脚本、Python 虚拟环境和 npm 包里写死的绝对路径仍然可用；确认不需要后可以手动删除 `~/CallFans` 这个链接。
- 两个目录同时存在时，直接用 `~/.callfans`，不动旧目录。
- 改名失败（如权限、跨磁盘）时继续使用旧目录，不会丢数据。
- 设置了环境变量 `CALLFANS_HOME`（或 `-Dcallfans.home`）时一律用它，不做迁移。
- 实现：桌面外壳 `desktop/home-dir.js`（先于后端启动执行）；直接运行 jar 时 `LegacyHome`（`AdminApplication.main`）。

## 其他

- 后端各处默认路径、界面与提示里的路径都已改为 `~/.callfans`。
- 点开应用前如果旧版仍在运行，要先退出（自动更新会处理）。
- 未验证：Windows 下改名与 NSIS 安装/卸载的行为；`~/.callfans` 在 Finder 里默认是隐藏的（按 Cmd+Shift+. 显示）。

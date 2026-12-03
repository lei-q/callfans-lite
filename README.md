# CallFans Lite

CallFans 云机/RPA 平台的轻量桌面版：安装即用（exe / dmg），默认零中间件，可切换到高性能组件。

## 结构（规划）
```
callfans-lite/
├─ design/        界面设计 v2（草案）与方案文档；旧设计 / 原型在 design/_废弃/
├─ app/           Electron 外壳 + 新前端（Vue3）
├─ backend/       Java 后端（源自 callfans-standard `test` 分支，加入 lite profile）
├─ rpa-scripts/   自动化脚本（Python 子进程，由 Java 调度；不再有 Python 服务）
└─ docs/          方案与进度
```

## 组件切换
默认全部本地实现；设置页可切换为高性能组件：

| 能力 | 轻量（默认） | 高性能 |
|---|---|---|
| 缓存 | 本地内存缓存 | Redis |
| 数据库 | SQLite 单文件 | MySQL |
| 文件存储 | 本地磁盘 | MinIO |
| 定时任务 | 本地调度 | XXL-JOB |

## 设计
见 `design/界面设计.md`。旧原型已废弃（`design/_废弃/`），不再提供预览。

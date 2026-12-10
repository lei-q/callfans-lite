# 内置直播流服务（RTMP 收流 + HTTP-FLV 拉流）

`app.mjs` 是 [camera_simulation/streaming-server](https://git.callfans.cn/...) 用 rollup 打出来的单文件包，
随 CallFans Lite 一起发给用户：后端在第一次用到「设备直播」时用 Electron 自带的 Node 把它拉起来
（`ELECTRON_RUN_AS_NODE=1`），不需要用户另外装 Node。和内置 redis-server 一样，都是桌面版自带的后台进程。

- 端口：默认 RTMP 1935、HTTP API 3344、HTTP-FLV 8000；被占用时后端会自动换空闲端口，并通过环境变量
  `RTMP_PORT` / `HTTP_PORT` / `HTTP_FLV_PORT` 传给本进程。
- 数据流：OBS → RTMP 推流 → 本进程 → HTTP-FLV（设备用 `dg av write` 拉进摄像头，页面预览由后端转 WebSocket）。
- 日志：`~/.callfans/logs/live-server.log`

## 重新构建

上游源码在 camera_simulation 仓库，本仓库只提交构建产物（安装包流程里不依赖另一个仓库和 npm 依赖）：

```bash
scripts/build-live-server.sh            # 默认从 ../camera_simulation/streaming-server 取源码
scripts/build-live-server.sh /path/to/streaming-server
```

脚本会执行上游的 `npm install && npm run build`，再把 `dist/app.js` 复制成这里的 `app.mjs`。
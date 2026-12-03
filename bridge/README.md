# 本地设备桥接（原型）

浏览器不能直接调用 adb，这个小服务只依赖 Node 内置模块和本机 `adb`，把设备列表、截屏投屏、点击/滑动/按键/文字输入暴露成 HTTP 接口，仅监听 `127.0.0.1`，并校验 Origin。

```bash
node bridge/server.js          # 默认 http://127.0.0.1:5601
ADB=/path/to/adb node bridge/server.js
```

然后打开 http://127.0.0.1:5601/devices.html ，真机和其他设备一样显示（不属于任何节点，节点视图底部归入「独立设备」区）。局域网设备在页面顶部输入 `ip:5555` 连接。

接口：`GET /api/devices` · `GET /api/devices/:serial/screen`(PNG) · `GET /api/devices/:serial/info` · `POST /api/devices/:serial/input`
(`{type:"tap|swipe|key|text", ...}`) · `POST /api/connect` (`{addr}`)

投屏用 `adb exec-out screencap -p` 轮询（约 5–9 帧/秒，零依赖）。正式版换成 scrcpy 视频流以获得 30–60 帧/秒；文字输入目前仅 ASCII，中文需 ADBKeyboard。

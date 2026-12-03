# WebAdb 组件操作说明

## 组件概述

WebAdb 是一个基于 Vue 2 的组件，用于通过 WebSockets 连接 Android 设备并实现屏幕镜像功能。它利用 Scrcpy 技术，通过 WebCodecs 进行视频解码，提供流畅的设备屏幕显示和交互体验。

## 功能特性

- **设备屏幕镜像**：实时显示 Android 设备屏幕内容
- **触摸事件支持**：支持鼠标点击、拖拽等操作映射到设备
- **滚轮事件支持**：支持鼠标滚轮操作映射到设备
- **自动连接**：组件挂载时自动尝试连接设备
- **加载状态显示**：提供友好的连接过程加载动画
- **响应式布局**：自动适应窗口大小变化

## 安装和依赖

### 核心依赖

- `@yume-chan/adb`：ADB 通信核心库
- `@yume-chan/scrcpy`：Scrcpy 客户端实现
- `@yume-chan/scrcpy-decoder-webcodecs`：基于 WebCodecs 的视频解码器
- `@yume-chan/stream-extra`：流处理工具
- `lodash`：工具库
- `vuex`：状态管理

### 项目结构

```
src/components/WebAdb/
├── index.vue          # 主组件文件
├── RenderContainer/   # 渲染容器组件
└── README.md          # 操作说明文档
```

## 使用方法

### 基本用法

```vue
<template>
  <div>
    <WebAdb :device="device" />
  </div>
</template>

<script>
import WebAdb from "@/components/WebAdb";

export default {
  components: {
    WebAdb,
  },
  data() {
    return {
      device: {
        serial: "设备序列号", // 必需参数
      },
    };
  },
};
</script>
```

### 设备对象格式

```javascript
{
  serial: "设备序列号"; // 必需，用于连接设备
}
```

## API 文档

### Props

| 属性名 | 类型   | 必需 | 默认值 | 说明                           |
| ------ | ------ | ---- | ------ | ------------------------------ |
| device | Object | 是   | {}     | 设备信息对象，包含 serial 属性 |

### 数据属性

| 属性名          | 类型   | 说明                                                         |
| --------------- | ------ | ------------------------------------------------------------ |
| adb             | Object | ADB 客户端实例                                               |
| connectionState | String | 连接状态：'disconnected'、'connecting'、'connected'、'error' |
| decoder         | Object | 视频解码器实例                                               |
| client          | Object | Scrcpy 客户端实例                                            |
| width           | Number | 视频宽度                                                     |
| height          | Number | 视频高度                                                     |
| rotation        | Number | 设备旋转角度                                                 |
| containerStyle  | Object | 渲染容器样式                                                 |

### 方法

| 方法名            | 参数           | 返回值        | 说明                                  |
| ----------------- | -------------- | ------------- | ------------------------------------- |
| connectByApi      | 无             | PromiseObject | 通过 API 连接设备并启动 Scrcpy 客户端 |
| initializeDecoder | client: Object | Promisevoid   | 初始化视频解码器                      |
| destroyClient     | 无             | Promisevoid   | 销毁 Scrcpy 客户端资源                |
| reconnect         | 无             | Promisevoid   | 重新连接设备                          |

## 事件处理

### 触摸事件

组件支持以下触摸相关事件：

- `pointerdown`：鼠标按下
- `pointermove`：鼠标移动
- `pointerup`：鼠标抬起
- `pointercancel`：鼠标事件取消
- `pointerleave`：鼠标离开
- `contextmenu`：右键菜单
- `wheel`：鼠标滚轮

这些事件会被映射到设备的相应操作。

## 工作原理

1. **组件挂载**：组件挂载时自动调用 `connectByApi` 方法
2. **设备连接**：通过 WebSocketTransport 连接到设备
3. **启动 Scrcpy**：推送 scrcpy-server 到设备并启动客户端
4. **视频流处理**：接收设备视频流并通过 WebCodecs 解码
5. **渲染显示**：将解码后的视频帧渲染到 canvas 元素
6. **事件注入**：将用户操作转换为设备事件并注入

## 故障排除

### 常见问题

1. **连接失败**

   - 检查设备序列号是否正确
   - 确认设备已启用 USB 调试
   - 检查网络连接是否正常

2. **视频显示异常**

   - 确认浏览器支持 WebCodecs API
   - 检查设备屏幕分辨率是否过高

3. **触摸操作无效**
   - 确认设备已授予触摸权限
   - 检查鼠标事件是否被正确处理

### 日志查看

组件内部使用 `console.log` 和 `console.error` 输出调试信息，可以在浏览器控制台查看详细日志。

## 性能优化

- **视频解码**：使用 WebCodecs API 进行硬件加速解码
- **响应式布局**：自动适应窗口大小变化
- **资源管理**：组件销毁时正确清理所有资源

## 浏览器兼容性

- Chrome 94+（支持 WebCodecs API）
- Edge 94+（支持 WebCodecs API）

## 示例代码

### 基本示例

```vue
<template>
  <div class="app">
    <h1>设备屏幕镜像</h1>
    <WebAdb :device="selectedDevice" />
  </div>
</template>

<script>
export default {
  data() {
    return {
      selectedDevice: {
        serial: "172.25.11.1:5555", // 设备序列号
      },
    };
  },
};
</script>
```

### 高级示例

```vue
<template>
  <div class="app">
    <div class="device-selector">
      <label>选择设备：</label>
      <select v-model="selectedDeviceSerial">
        <option v-for="device in devices" :key="device.serial" :value="device.serial">
          {{ device.model }} ({{ device.serial }})
        </option>
      </select>
      <button @click="connectToSelectedDevice">连接</button>
    </div>

    <WebAdb v-if="currentDevice" :device="currentDevice" ref="webAdb" />
  </div>
</template>

<script>
import WebAdb from "@/components/WebAdb";

export default {
  components: {
    WebAdb,
  },
  data() {
    return {
      devices: [
        { serial: "172.25.11.1:5555", model: "Samsung Galaxy S10" },
        { serial: "172.25.11.2:5555", model: "Google Pixel 5" },
      ],
      selectedDeviceSerial: "",
      currentDevice: null,
    };
  },
  methods: {
    connectToSelectedDevice() {
      if (this.selectedDeviceSerial) {
        this.currentDevice = {
          serial: this.selectedDeviceSerial,
        };
      }
    },
  },
};
</script>
```

## 注意事项

1. **权限要求**：使用前需要确保设备已启用 USB 调试模式
2. **网络要求**：需要稳定的网络连接以保证视频流传输质量
3. **浏览器要求**：需要支持 WebCodecs API 的现代浏览器
4. **性能要求**：设备和浏览器需要足够的性能来处理视频解码和渲染

## 版本历史

### v1.0.0

- 初始版本
- 支持设备屏幕镜像
- 支持基本触摸操作
- 自动连接功能

### v1.1.0

- 优化视频解码性能
- 改进触摸事件处理
- 添加响应式布局支持

## 贡献指南

欢迎提交 Issue 和 Pull Request 来改进这个组件。

## 许可证

MIT License

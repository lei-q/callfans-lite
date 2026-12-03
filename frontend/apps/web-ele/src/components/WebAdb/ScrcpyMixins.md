# ScrcpyMixins 说明文档

## 1. 概述

ScrcpyMixins 是一个 Vue 混合（Mixin），提供了基于 Scrcpy 和 ADB 协议的 Android 设备控制功能。它为 WebADB 组件提供了一系列便捷的方法，用于执行截图、音量控制、屏幕旋转、任务管理等操作。

## 2. 功能特性

- **截图功能**：支持截图到电脑和截图到设备相册
- **设备控制**：音量调节、屏幕旋转、分辨率设置
- **任务管理**：清除后台任务并返回主页
- **系统操作**：打开系统设置、启动应用、打开URL
- **ADB命令执行**：封装了 ADB 命令执行方法

## 3. 依赖项

- **Vuex**：用于状态管理，获取设备信息和连接状态
- **@yume-chan/scrcpy**：提供 Scrcpy 协议相关的常量和方法

## 4. 核心方法

### 4.1 spawnWaitText

```javascript
async spawnWaitText(argString)
```

**功能**：执行 ADB 命令并等待返回结果

**参数**：
- `argString`：字符串类型，ADB 命令字符串

**返回值**：
- `Promise<string|null>`：命令执行结果，失败时返回 null

**示例**：
```javascript
const result = await this.spawnWaitText('ls /sdcard');
console.log('命令执行结果:', result);
```

### 4.2 screenshot

```javascript
async screenshot()
```

**功能**：截取设备屏幕并下载到电脑

**返回值**：
- `Promise<void>`

**说明**：
- 获取设备帧缓冲区数据
- 创建 Canvas 并绘制截图
- 生成下载链接并触发下载
- 下载完成后清理资源

### 4.3 screenshotToAlbum

```javascript
async screenshotToAlbum()
```

**功能**：截取设备屏幕并保存到设备相册

**返回值**：
- `Promise<void>`

**说明**：
- 使用 `screencap` 命令截图
- 保存到设备的 `/sdcard` 目录
- 生成带时间戳和随机数的文件名

### 4.4 volumeFn

```javascript
volumeFn(type)
```

**功能**：调节设备音量

**参数**：
- `type`：数字类型，音量键类型
  - `24`：音量加
  - `25`：音量减

**示例**：
```javascript
// 音量加
this.volumeFn(24);

// 音量减
this.volumeFn(25);
```

### 4.5 rotateFn

```javascript
rotateFn(type)
```

**功能**：旋转设备屏幕

**参数**：
- `type`：数字类型，旋转类型（当前未使用，固定旋转90度）

**说明**：
- 调用 `deviceClient.controller.rotateDevice()` 方法
- 每次调用旋转90度

### 4.6 setSizeFn

```javascript
setSizeFn(size)
```

**功能**：设置设备屏幕分辨率

**参数**：
- `size`：字符串类型，分辨率，格式为 "宽x高"，如 "1920x1080"

**示例**：
```javascript
// 设置分辨率为 1920x1080
this.setSizeFn('1920x1080');
```

### 4.7 restoreResolution

```javascript
restoreResolution()
```

**功能**：恢复设备默认屏幕分辨率

**说明**：
- 执行 `wm size reset` 命令

### 4.8 clearTasks

```javascript
async clearTasks()
```

**功能**：清除设备后台任务并返回主页

**返回值**：
- `Promise<void>`

**说明**：
- 获取任务栈信息
- 遍历并清除每个任务
- 执行返回主页操作

### 4.9 openSetting

```javascript
openSetting()
```

**功能**：打开设备系统设置

**说明**：
- 执行 `am start -a android.settings.SETTINGS` 命令

### 4.10 openApp

```javascript
openApp(e)
```

**功能**：打开指定应用

**参数**：
- `e`：对象类型，应用信息
  - `e.packageName`：字符串类型，应用包名
  - `e.activityName`：字符串类型，应用主Activity名

**示例**：
```javascript
// 打开设置应用
this.openApp({
  packageName: 'com.android.settings',
  activityName: '.Settings'
});
```

### 4.11 goUrl

```javascript
goUrl(url)
```

**功能**：在设备上打开指定URL

**参数**：
- `url`：字符串类型，要打开的URL

**示例**：
```javascript
// 打开 Google 网站
this.goUrl('https://www.google.com');
```

## 5. 使用示例

### 5.1 基本使用

```javascript
// 在组件中引入并使用 ScrcpyMixins
import ScrcpyMixins from './ScrcpyMixins';

export default {
  mixins: [ScrcpyMixins],
  
  methods: {
    // 截图到电脑
    async handleScreenshot() {
      await this.screenshot();
    },
    
    // 截图到相册
    async handleScreenshotToAlbum() {
      await this.screenshotToAlbum();
    },
    
    // 调节音量
    handleVolumeUp() {
      this.volumeFn(24); // 音量加
    },
    
    handleVolumeDown() {
      this.volumeFn(25); // 音量减
    },
    
    // 清除后台任务
    async handleClearTasks() {
      await this.clearTasks();
    }
  }
};
```

### 5.2 高级使用

```javascript
// 执行自定义 ADB 命令
async executeCustomCommand() {
  const result = await this.spawnWaitText('cat /proc/cpuinfo');
  console.log('CPU 信息:', result);
}

// 设置分辨率并恢复
async testResolution() {
  // 设置自定义分辨率
  this.setSizeFn('1280x720');
  
  // 等待一段时间后恢复
  setTimeout(() => {
    this.restoreResolution();
  }, 5000);
}

// 打开应用并操作
async openAndControlApp() {
  // 打开浏览器
  this.openApp({
    packageName: 'com.android.chrome',
    activityName: '.Main'
  });
  
  // 等待应用启动
  setTimeout(() => {
    // 打开 URL
    this.goUrl('https://webadb.com');
  }, 3000);
}
```

## 6. 注意事项

1. **设备连接**：使用前确保设备已通过 ADB 成功连接
2. **权限**：某些操作可能需要设备具有相应的权限
3. **错误处理**：大多数方法都包含了基本的错误处理，但在调用时仍建议添加额外的错误捕获
4. **性能**：截图操作可能会消耗较多资源，特别是在高分辨率设备上
5. **兼容性**：不同 Android 版本和设备厂商可能会有不同的行为表现

## 7. 故障排除

### 7.1 截图失败

- **原因**：设备未授权、ADB 连接不稳定、设备存储空间不足
- **解决**：重新连接设备、检查设备权限、清理设备存储空间

### 7.2 命令执行失败

- **原因**：命令语法错误、设备不支持该命令、权限不足
- **解决**：检查命令语法、确认设备支持该命令、获取相应权限

### 7.3 任务清理无效

- **原因**：设备系统限制、命令执行失败
- **解决**：尝试重启 ADB 服务、检查设备系统版本

## 8. 版本历史

| 版本 | 日期 | 描述 |
|------|------|------|
| 1.0.0 | 2026-02-09 | 初始版本，实现基本功能 |

## 9. 贡献指南

欢迎提交 Issue 和 Pull Request 来改进此混合组件。在贡献代码时，请确保：

1. 遵循现有的代码风格和注释规范
2. 添加适当的测试用例
3. 更新文档以反映更改
4. 确保所有功能正常工作

## 10. 许可证

本组件采用 MIT 许可证。

---

**维护者**：WebADB Team
**联系方式**：webadb@example.com
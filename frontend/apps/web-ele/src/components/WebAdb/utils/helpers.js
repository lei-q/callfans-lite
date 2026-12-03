/** WebAdb 通用工具函数 — 与 WebSocket 协议无关的纯函数 */

/**
 * Base64 字符串转 Uint8Array
 * @param {string} base64 - Base64 编码字符串
 * @returns {Uint8Array} 解码后的字节数组
 */
export function base64ToUint8Array(base64) {
  const binaryString = window.atob(base64);
  const bytes = new Uint8Array(binaryString.length);
  for (let i = 0; i < binaryString.length; i++) {
    bytes[i] = binaryString.charCodeAt(i);
  }
  return bytes;
}

/**
 * 大端序写入 32 位无符号整数到 Uint8Array
 * @param {Uint8Array} buffer - 目标缓冲区
 * @param {number} offset - 写入起始偏移量（字节）
 * @param {number} value - 要写入的 uint32 值
 */
export function writeUInt32BE(buffer, offset, value) {
  buffer[offset] = (value >>> 24) & 0xff;
  buffer[offset + 1] = (value >>> 16) & 0xff;
  buffer[offset + 2] = (value >>> 8) & 0xff;
  buffer[offset + 3] = value & 0xff;
}

/**
 * 检查数据是否为 H.264/H.265 配置包（NAL start code 0x00000001）
 * @param {Uint8Array} data - 待检测的字节数组
 * @returns {boolean} 是否匹配配置包的 start code
 */
export function isConfigurationData(data) {
  return (
    data[0] === 0x00 && data[1] === 0x00 && data[2] === 0x00 && data[3] === 0x01
  );
}

/**
 * 阻止默认行为和事件冒泡
 * @param {Event} event - DOM 事件对象
 */
export function preventEventDefaults(event) {
  event.preventDefault();
  event.stopPropagation();
}

/**
 * 安全异步销毁解码器实例（忽略销毁异常）
 * @param {Object|null} decoder - 解码器实例（需有 dispose 方法）
 * @returns {Promise<void>}
 */
export async function safeDisposeDecoderInstance(decoder) {
  if (!decoder) return;
  try {
    if (typeof decoder.dispose === 'function') {
      await decoder.dispose();
    }
  } catch (error) {
    console.warn('[WebAdb] decoder.dispose 已忽略:', error?.message || error);
  }
}

/**
 * 根据设备旋转角度调整触摸/点击坐标
 * @param {number} pointerViewX - 视图坐标系 X（0-1 比例）
 * @param {number} pointerViewY - 视图坐标系 Y（0-1 比例）
 * @param {number} rotation - 旋转角度（0/1/2/3 对应 0°/90°/180°/270°）
 * @returns {{ x: number, y: number }} 调整后的坐标
 */
export function adjustPositionForRotation(pointerViewX, pointerViewY, rotation) {
  let x = pointerViewX;
  let y = pointerViewY;
  const ROTATION_90 = 1;
  const ROTATION_180 = 2;
  const ROTATION_270 = 3;
  switch (rotation) {
    case ROTATION_90: {
      [x, y] = [y, x];
      y = 1 - y;
      break;
    }
    case ROTATION_180: {
      x = 1 - x;
      y = 1 - y;
      break;
    }
    case ROTATION_270: {
      [x, y] = [y, x];
      x = 1 - x;
      break;
    }
  }
  return { x, y };
}

// ============================================================
// 渲染辅助（传参化，不依赖组件状态）
// ============================================================

/**
 * 设置渲染器 canvas 的宽高样式
 * @param {HTMLElement} renderer - canvas 元素
 * @param {number} calcWidth - 计算后的显示宽度
 * @param {number} calcHeight - 计算后的显示高度
 */
export function setRendererStyle(renderer, calcWidth, calcHeight) {
  renderer.style.width = `${calcWidth}px`;
  renderer.style.height = `${calcHeight}px`;
}

/**
 * 根据旋转角度和设备尺寸构建容器 transform 样式
 * @param {number} rotation - 旋转角度（0/1/2/3）
 * @param {number} deviceWidth - 设备原始宽度
 * @param {number} deviceHeight - 设备原始高度
 * @param {number} calcWidth - 计算后的显示宽度
 * @param {number} calcHeight - 计算后的显示高度
 * @returns {{ width: string, height: string, borderRadius: string, overflow: string, transform: string }}
 */
export function buildContainerStyle(rotation, deviceWidth, deviceHeight, calcWidth, calcHeight) {
  const safeRotation = rotation % 4;
  const rotatedWidth = safeRotation & 1 ? deviceHeight : deviceWidth;
  const rotatedHeight = safeRotation & 1 ? deviceWidth : deviceHeight;
  return {
    width: `${calcWidth}px`,
    height: `${calcHeight}px`,
    borderRadius: '0',
    overflow: 'hidden',
    transform: `translate(${(rotatedWidth - deviceWidth) / 2}px, ${(rotatedHeight - deviceHeight) / 2}px) rotate(${safeRotation * 90}deg)`,
  };
}

/**
 * 根据宽高比和最大高度计算显示宽度
 * @param {number} aspectRatio - 设备宽高比 (width/height)
 * @param {number} maxHeight - 可用最大高度
 * @returns {number} 计算后的显示宽度（四舍五入取整）
 */
export function calcDisplayWidth(aspectRatio, maxHeight) {
  return Math.round(maxHeight * aspectRatio);
}

// ============================================================
// WebSocket 消息构造（传参化，不依赖组件状态）
// ============================================================

/**
 * 构造二进制消息并通过 WebSocket 发送
 * @param {WebSocket} socket - WebSocket 连接
 * @param {number} messageType - 消息类型（0x10 触摸、0x11 滚轮、0x12 按键等）
 * @param {Object} params - 消息参数
 * @param {(payload: Object) => void} onSent - 发送后回调（原 emit('messageSent', ...)）
 * @param {string} deviceIp - 设备 IP
 */
export function sendWsMessage(socket, messageType, params, onSent, deviceIp) {
  if (!socket || socket.readyState !== WebSocket.OPEN) {
    return;
  }
  try {
    const safeParams = JSON.parse(
      JSON.stringify(params, (_, v) =>
        typeof v === 'bigint' ? v.toString() : v,
      ),
    );
    const json = JSON.stringify(safeParams);
    const bytes = new TextEncoder().encode(json);
    const buffer = new Uint8Array(5 + bytes.length);
    buffer[0] = messageType;
    writeUInt32BE(buffer, 1, bytes.length);
    buffer.set(bytes, 5);
    socket.send(buffer);
    onSent?.({
      type: messageType,
      buffer,
      deviceIp,
      /** 结构化参数（序列化前），供群控指令互转使用 */
      params: safeParams,
    });
  } catch (error) {
    console.error('发送二进制消息失败:', error);
  }
}

// ============================================================
// WS 数据包解析（纯数据转换，不依赖组件状态）
// ============================================================

/**
 * 解析视频流二进制数据包的头部信息
 * @param {Uint8Array} buffer - 原始 buffer
 * @returns {{ dataLength: number, packetType: number, isKeyframe: boolean, pts: bigint, videoData: Uint8Array }}
 */
export function parseVideoStreamPacket(buffer) {
  if (buffer.length < 15) {
    console.warn('[parseVideoStreamPacket] buffer too short:', buffer.length);
    return null;
  }
  const dataLength =
    (buffer[1] << 24) | (buffer[2] << 16) | (buffer[3] << 8) | buffer[4];
  const packetType = buffer[5];
  const isKeyframe = buffer[6] === 1;
  const ptsHigh =
    (buffer[7] << 24) | (buffer[8] << 16) | (buffer[9] << 8) | buffer[10];
  const ptsLow =
    (buffer[11] << 24) | (buffer[12] << 16) | (buffer[13] << 8) | buffer[14];
  const pts = BigInt(ptsHigh) * BigInt(0x1_00_00_00_00) + BigInt(ptsLow);
  const videoData = buffer.slice(15, 15 + dataLength);
  return { dataLength, packetType, isKeyframe, pts, videoData };
}

/**
 * 解析音频流二进制数据包的头部信息
 * @param {Uint8Array} buffer - 原始 buffer
 * @returns {{ dataLength: number, packetType: number, pts: bigint, audioData: Uint8Array } | null}
 */
export function parseAudioStreamPacket(buffer) {
  const dataLength =
    (buffer[1] << 24) | (buffer[2] << 16) | (buffer[3] << 8) | buffer[4];
  if (dataLength <= 0) return null;
  const packetType = buffer[5];
  const ptsHigh =
    (buffer[6] << 24) | (buffer[7] << 16) | (buffer[8] << 8) | buffer[9];
  const ptsLow =
    (buffer[10] << 24) | (buffer[11] << 16) | (buffer[12] << 8) | buffer[13];
  const pts = BigInt(ptsHigh) * BigInt(0x1_00_00_00_00) + BigInt(ptsLow);
  const audioData = buffer.slice(14, 14 + dataLength);
  return { dataLength, packetType, pts, audioData };
}

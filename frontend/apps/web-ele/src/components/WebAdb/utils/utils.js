import { parseScreenshotFrame } from '../protocol/guards';

// 解析心跳消息
export const wsHeartbeat = function (buffer, socket) {
  const dataStr = new TextDecoder().decode(buffer.slice(1));
  const data = JSON.parse(dataStr);
  // console.log(`[WebSocketStream] 收到心跳:`, data.type);

  // 回复心跳响应
  if (data.type === "ping") {
    const pongResponse = new TextEncoder().encode(JSON.stringify({ type: "pong" }));
    const pongMessage = new Uint8Array(pongResponse.length + 1);
    pongMessage[0] = 0x17; // 心跳类型
    pongMessage.set(pongResponse, 1);
    socket.send(pongMessage);
    // console.log(`[WebSocketStream] 发送心跳响应: pong`);
  }
};

/**
 * 把 canvas 内容保存为 PNG 并触发下载。
 */
const saveCanvasAsPng = function (canvas) {
  canvas.toBlob(blob => {
    if (!blob) {
      console.error(`[WebSocketStream] 创建Blob失败`);
      return;
    }
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    const timestamp = Date.now();
    const randomNum = Math.floor(Math.random() * 100000);
    a.download = `${timestamp}-${randomNum}.png`;

    document.body.appendChild(a);
    a.click();

    setTimeout(() => {
      document.body.removeChild(a);
      URL.revokeObjectURL(url);
    }, 100);
  }, "image/png");
};

export const wsScreenshot = function (buffer, socket, opts = {}) {
  try {
    // Phase 0.5：优先尝试 v2 二进制帧 [0x15][u32 width][u32 height][RGBA]
    const binaryFrame = parseScreenshotFrame(buffer);
    if (binaryFrame) {
      try {
        const canvas = document.createElement("canvas");
        canvas.width = binaryFrame.width;
        canvas.height = binaryFrame.height;
        const context = canvas.getContext("2d");
        if (!context) {
          console.error(`[WebSocketStream] Canvas 上下文创建失败`);
          return;
        }
        const imageData = new ImageData(
          new Uint8ClampedArray(
            binaryFrame.data.buffer,
            binaryFrame.data.byteOffset,
            binaryFrame.data.byteLength,
          ),
          binaryFrame.width,
          binaryFrame.height,
        );
        context.putImageData(imageData, 0, 0);
        saveCanvasAsPng(canvas);
      } catch (canvasError) {
        console.error(`[WebSocketStream] 二进制截图处理失败:`, canvasError);
      }
      return;
    }

    // 检查是否是错误消息（JSON格式）
    const data = buffer.slice(1);

    // 尝试解析为JSON
    try {
      const dataStr = new TextDecoder().decode(data);
      const screenshotData = JSON.parse(dataStr);

      // 检查是否是错误消息
      if (screenshotData.error) {
        console.error(`[WebSocketStream] 截图失败:`, screenshotData.error);
        return;
      }

      // 检查是否是截图数据（包含width、height和data字段）
      if (screenshotData.width && screenshotData.height && screenshotData.data) {
        // console.log(`[WebSocketStream] 收到JSON格式截图数据:`, {
        //   width: screenshotData.width,
        //   height: screenshotData.height,
        //   dataLength: screenshotData.data.length,
        // });

        // 使用用户提供的代码处理截图
        try {
          // 创建 Canvas 并绘制截图
          const canvas = document.createElement("canvas");
          canvas.width = screenshotData.width;
          canvas.height = screenshotData.height;

          const context = canvas.getContext("2d");
          const imageData = new ImageData(
            new Uint8ClampedArray(screenshotData.data),
            screenshotData.width,
            screenshotData.height
          );
          context.putImageData(imageData, 0, 0);

          // 生成下载链接并触发下载
          saveCanvasAsPng(canvas);
        } catch (canvasError) {
          console.error(`[WebSocketStream] Canvas处理失败:`, canvasError);
        }

        return;
      }
    } catch (e) {
      // 不是JSON，可能是二进制截图数据
      // console.log(`[WebSocketStream] 解析JSON失败，可能是二进制数据:`, e.message);
    }

    // 如果不是JSON格式的截图数据，使用原来的处理逻辑
    // console.log(`[WebSocketStream] 截图数据信息:`, {
    //   dataLength: data.length,
    //   deviceInfo: opts.deviceInfo,
    //   deviceRealWidth: opts.deviceRealWidth,
    //   deviceRealHeight: opts.deviceRealHeight,
    //   width: opts.width,
    //   height: opts.height,
    // });

    // 使用deviceInfo中的width和height，如果不存在则使用 opts.width / opts.height
    let validWidth = opts.deviceInfo?.width || opts.width;
    let validHeight = opts.deviceInfo?.height || opts.height;

    // 如果还是无效值，尝试从数据长度推断
    if (validWidth <= 0 || validHeight <= 0) {
      // console.log(`[WebSocketStream] 设备信息中的宽高无效，尝试从数据长度推断`);

      // 尝试不同的宽度和高度组合
      const possibleSizes = [
        { width: 1920, height: 1080 }, // 1080p
        { width: 1080, height: 1920 }, // 旋转的1080p
        { width: 1080, height: 2340 }, // 1080x2340
        { width: 2340, height: 1080 }, // 2340x1080
        { width: 720, height: 1280 }, // 720p
        { width: 1280, height: 720 }, // 旋转的720p
      ];

      for (const size of possibleSizes) {
        const expectedSize = size.width * size.height * 4; // RGBA格式
        if (Math.abs(data.length - expectedSize) < 1000) {
          // 允许一定的误差
          validWidth = size.width;
          validHeight = size.height;
          // console.log(`[WebSocketStream] 推断的分辨率: ${validWidth}x${validHeight}`);
          break;
        }
      }

      // 如果还是无效，使用默认值
      if (validWidth <= 0 || validHeight <= 0) {
        validWidth = 1920;
        validHeight = 1080;
        // console.log(`[WebSocketStream] 使用默认分辨率: 1920x1080`);
      }
    } else {
      // console.log(`[WebSocketStream] 使用设备信息中的分辨率: ${validWidth}x${validHeight}`);
    }

    // 判断像素格式
    const totalPixels = validWidth * validHeight;
    const expectedRGBASize = totalPixels * 4;
    const expectedRGBSize = totalPixels * 3;
    let bytesPerPixel = 4; // 默认RGBA

    // 根据实际数据长度判断像素格式
    if (Math.abs(data.length - expectedRGBSize) < Math.abs(data.length - expectedRGBASize)) {
      bytesPerPixel = 3; // RGB格式
      // console.log(`[WebSocketStream] 使用RGB格式（3字节）`);
    } else {
      bytesPerPixel = 4; // RGBA格式
      // console.log(`[WebSocketStream] 使用RGBA格式（4字节）`);
    }

    // 尝试使用Canvas API将原始RGB数据转换为图片
    try {
      // 创建Canvas元素
      const canvas = document.createElement("canvas");
      canvas.width = validWidth;
      canvas.height = validHeight;
      const canvasCtx = canvas.getContext("2d");

      // 创建ImageData对象
      const imageData = canvasCtx.createImageData(validWidth, validHeight);
      const pixels = imageData.data;

      // 填充像素数据
      // 尝试不同的颜色通道顺序
      // 1. 首先尝试RGB/RGBA顺序
      // 2. 如果效果不好，尝试BGR/BGRA顺序
      let useBGR = false; // 默认使用RGB顺序

      const maxPixelIndex = Math.min(totalPixels, data.length / bytesPerPixel);

      // console.log(`[WebSocketStream] 像素处理信息:`, {
      //   bytesPerPixel,
      //   totalPixels,
      //   maxPixelIndex,
      //   pixelDataLength: data.length,
      //   useBGR,
      // });

      for (let i = 0; i < maxPixelIndex; i++) {
        const pixelOffset = i * 4; // ImageData总是RGBA格式（4字节）
        const pixelDataOffset = i * bytesPerPixel;

        // 确保像素数据偏移量不超出范围
        if (pixelDataOffset + (bytesPerPixel - 1) < data.length) {
          if (bytesPerPixel === 4) {
            // RGBA/BGRA格式
            if (useBGR) {
              // BGRA格式（Android常用）
              pixels[pixelOffset] = data[pixelDataOffset + 2]; // R = B
              pixels[pixelOffset + 1] = data[pixelDataOffset + 1]; // G = G
              pixels[pixelOffset + 2] = data[pixelDataOffset]; // B = R
              pixels[pixelOffset + 3] = data[pixelDataOffset + 3] || 255; // A = A
            } else {
              // RGBA格式
              pixels[pixelOffset] = data[pixelDataOffset]; // R
              pixels[pixelOffset + 1] = data[pixelDataOffset + 1]; // G
              pixels[pixelOffset + 2] = data[pixelDataOffset + 2]; // B
              pixels[pixelOffset + 3] = data[pixelDataOffset + 3] || 255; // A
            }
          } else {
            // RGB/BGR格式
            if (useBGR) {
              // BGR格式（Android常用）
              pixels[pixelOffset] = data[pixelDataOffset + 2]; // R = B
              pixels[pixelOffset + 1] = data[pixelDataOffset + 1]; // G = G
              pixels[pixelOffset + 2] = data[pixelDataOffset]; // B = R
              pixels[pixelOffset + 3] = 255; // A（不透明）
            } else {
              // RGB格式
              pixels[pixelOffset] = data[pixelDataOffset]; // R
              pixels[pixelOffset + 1] = data[pixelDataOffset + 1]; // G
              pixels[pixelOffset + 2] = data[pixelDataOffset + 2]; // B
              pixels[pixelOffset + 3] = 255; // A（不透明）
            }
          }
        }
      }

      // 将像素数据绘制到Canvas上
      canvasCtx.putImageData(imageData, 0, 0);

      // 将Canvas内容转换为PNG图片
      canvas.toBlob(blob => {
        if (blob) {
          const url = URL.createObjectURL(blob);

          // 创建下载链接
          const a = document.createElement("a");
          a.href = url;
          a.download = `screenshot_${new Date().getTime()}.png`;
          document.body.appendChild(a);
          a.click();
          document.body.removeChild(a);

          // 释放URL对象
          URL.revokeObjectURL(url);

          // console.log(`[WebSocketStream] 截图下载成功`);
        } else {
          console.error(`[WebSocketStream] 创建Blob失败`);
        }
      }, "image/png");
    } catch (canvasError) {
      console.error(`[WebSocketStream] Canvas处理失败:`, canvasError);

      // 如果Canvas处理失败，保存原始数据以便分析
      const testBlob = new Blob([data], {
        type: "application/octet-stream",
      });
      const testUrl = URL.createObjectURL(testBlob);
      const testLink = document.createElement("a");
      testLink.href = testUrl;
      testLink.download = `screenshot_raw_${new Date().getTime()}.bin`;
      document.body.appendChild(testLink);
      testLink.click();
      document.body.removeChild(testLink);
      URL.revokeObjectURL(testUrl);
    }
  } catch (error) {
    console.error(`[WebSocketStream] 处理截图失败:`, error);
  }
};

export const wsSetClipboard = (buffer, socket) => {
  // 解析剪切板数据（从第二个字节开始）
  const dataStr = new TextDecoder().decode(buffer.slice(1));
  const data = JSON.parse(dataStr);
  // 从后端返回的数据格式中获取剪切板内容：{ type: "clipboard", data: "内容" }
  const clipboardText = data.data || "";

  // 将内容设置到浏览器剪切板
  if (clipboardText) {
    if (navigator.clipboard) {
      // 尝试使用现代 Clipboard API
      try {
        navigator.clipboard
          .writeText(clipboardText)
          .then(() => {
            // console.log(`[WebSocketStream] 剪切板设置成功:`, clipboardText);
          })
          .catch(err => {
            // console.error(`[WebSocketStream] 剪切板设置失败 (Clipboard API):`, err);
            // 如果失败，尝试使用传统方法
            setClipboardFallback(clipboardText);
          });
      } catch (err) {
        // console.error(`[WebSocketStream] 剪切板操作失败:`, err);
        // 如果失败，尝试使用传统方法
        setClipboardFallback(clipboardText);
      }
    } else {
      // 浏览器不支持 Clipboard API，使用传统方法
      setClipboardFallback(clipboardText);
    }
  }
};

export const setClipboardFallback = function (text) {
  try {
    // 创建一个临时的 textarea 元素
    const textarea = document.createElement("textarea");
    textarea.value = text;
    textarea.style.position = "fixed";
    textarea.style.left = "-999999px";
    textarea.style.top = "-999999px";
    document.body.appendChild(textarea);

    // 选择并复制内容
    textarea.focus();
    textarea.select();

    const success = document.execCommand("copy");

    // 清理临时元素
    document.body.removeChild(textarea);

    if (success) {
      // console.log(`[WebSocketStream] 剪切板设置成功 (传统方法):`, text);
    } else {
      console.error(`[WebSocketStream] 剪切板设置失败 (传统方法)`);
    }
  } catch (err) {
    console.error(`[WebSocketStream] 传统剪切板方法失败:`, err);
  }
};

/**
 * 从原始 H.264 帧数据中提取 SPS/PPS 并构造 AVCDecoderConfigurationRecord。
 * 用于 0x31 scrcpy 单帧截图场景：后端不发送 configuration 包，需从首帧数据中提取。
 *
 * 支持两种 NAL 封装格式：
 *   - AVCC（4 字节长度前缀，scrcpy 默认格式）
 *   - Annex B（0x00 0x00 0x00 0x01 start code）
 *
 * 扫描 NAL 单元，定位 SPS (type 7) 和 PPS (type 8)，读取 profile/level，
 * 按 ISO 14496-15 格式构建 AVCDecoderConfigurationRecord。
 *
 * @param {Uint8Array} frameData - 原始 H.264 帧数据
 * @returns {Uint8Array} AVCDecoderConfigurationRecord 字节序列
 * @throws {Error} 未找到 SPS 时抛出
 */
export function extractAvcDecoderConfigFromFrame(frameData) {
  const spsList = [];
  const ppsList = [];

  /**
   * 解析 AVCC 格式（4 字节 NAL 长度前缀，scrcpy 默认格式）
   */
  function parseAvcc(data) {
    let offset = 0;
    const len = data.length;
    while (offset + 4 <= len) {
      const nalLength =
        ((data[offset] << 24) |
         (data[offset + 1] << 16) |
         (data[offset + 2] << 8) |
         data[offset + 3]) >>> 0;
      offset += 4;
      if (nalLength === 0 || offset + nalLength > len) break;

      const nalHeader = data[offset];
      const nalType = nalHeader & 0x1f;
      const nalData = data.slice(offset, offset + nalLength); // 包含 NAL header

      if (nalType === 7) spsList.push(nalData);
      else if (nalType === 8) ppsList.push(nalData);

      offset += nalLength;
    }
  }

  /**
   * 解析 Annex B 格式（start code 分隔）
   */
  function parseAnnexB(data) {
    let i = 0;
    const len = data.length;
    while (i < len - 3) {
      let startCodeLen = 0;
      if (data[i] === 0 && data[i + 1] === 0) {
        if (data[i + 2] === 1) {
          startCodeLen = 3;
        } else if (i + 3 < len && data[i + 2] === 0 && data[i + 3] === 1) {
          startCodeLen = 4;
        }
      }

      if (startCodeLen > 0) {
        i += startCodeLen;
        if (i >= len) break;

        const nalHeader = data[i];
        const nalType = nalHeader & 0x1f;

        let end = i;
        while (end < len - 3) {
          if (data[end] === 0 && data[end + 1] === 0) {
            if (data[end + 2] === 1) break;
            if (end + 3 < len && data[end + 2] === 0 && data[end + 3] === 1) break;
          }
          end++;
        }
        if (end >= len - 3) end = len;

        const nalData = data.slice(i, end);

        if (nalType === 7) spsList.push(nalData);
        else if (nalType === 8) ppsList.push(nalData);

        i = end;
      } else {
        i++;
      }
    }
  }

  // 优先尝试 AVCC 格式（scrcpy 默认），失败则回退到 Annex B
  parseAvcc(frameData);
  if (spsList.length === 0) {
    parseAnnexB(frameData);
  }

  if (spsList.length === 0) {
    throw new Error('No SPS found in H.264 frame data (tried AVCC and Annex B)');
  }

  const sps = spsList[0];
  const pps = ppsList[0] || new Uint8Array(0);

  // SPS 结构：byte[0]=NAL header, byte[1]=profile_idc, byte[2]=constraints, byte[3]=level_idc
  const profileIdc = sps.length > 1 ? sps[1] : 0x64;
  const profileCompat = sps.length > 2 ? sps[2] : 0x00;
  const levelIdc = sps.length > 3 ? sps[3] : 0x1e;

  const parts = [];

  // configurationVersion = 1
  parts.push(0x01);
  // AVCProfileIndication
  parts.push(profileIdc);
  // profile_compatibility
  parts.push(profileCompat);
  // AVCLevelIndication
  parts.push(levelIdc);
  // reserved(0b111111) | lengthSizeMinusOne(0b11) = 0xFF  (使用 4 字节 NAL 长度)
  parts.push(0xff);
  // reserved(0b111) | numOfSequenceParameterSets(1) = 0xE1
  parts.push(0xe1);
  // SPS length (2 bytes, big-endian)
  parts.push((sps.length >> 8) & 0xff);
  parts.push(sps.length & 0xff);
  // SPS data (包含 NAL header)
  for (let k = 0; k < sps.length; k++) parts.push(sps[k]);

  // numOfPictureParameterSets
  if (pps.length > 0) {
    parts.push(0x01);
    parts.push((pps.length >> 8) & 0xff);
    parts.push(pps.length & 0xff);
    for (let k = 0; k < pps.length; k++) parts.push(pps[k]);
  } else {
    parts.push(0x00);
  }

  return new Uint8Array(parts);
}

/**
 * 群控从控截图预览工具
 *
 * 官方群控的从控画面不是 WebRTC 视频，而是用 screenshot-token 返回的
 * previewUrl 轮询图片。这里提供响应解析与全局并发限制（最多 4 个下载）。
 */

import type { CloudScreenshotPreview } from '#/api/core/cloud';

const MAX_CONCURRENT = 4;
let running = 0;
const waiting: Array<{ resume: () => void }> = [];

/** 解析后端截图凭证响应：兼容 { data:{ previews } } 与 { previews } */
export function extractCloudPreviews(raw: unknown): CloudScreenshotPreview[] {
  if (!raw || typeof raw !== 'object') return [];
  const resp = raw as Record<string, any>;
  const data = resp.data && typeof resp.data === 'object' ? resp.data : resp;
  const list: unknown[] = [];
  if (Array.isArray(data.previews)) {
    list.push(...data.previews);
  } else if (Array.isArray(resp.previews)) {
    list.push(...resp.previews);
  }

  const result: CloudScreenshotPreview[] = [];
  for (const item of list) {
    if (!item || typeof item !== 'object') continue;
    const record = item as Record<string, any>;
    const previewUrl =
      typeof record.previewUrl === 'string' ? record.previewUrl.trim() : '';
    if (!previewUrl) continue;
    result.push({
      deviceId:
        typeof record.deviceId === 'string' ? record.deviceId : undefined,
      phoneCode:
        typeof record.phoneCode === 'string' ? record.phoneCode : undefined,
      previewUrl,
    });
  }
  return result;
}

/** 获取一个下载并发槽位；signal 取消时会自动退出排队 */
export async function acquirePreviewSlot(signal: AbortSignal): Promise<void> {
  if (signal.aborted) throw signal.reason;
  if (running < MAX_CONCURRENT) {
    running += 1;
    return;
  }
  await new Promise<void>((resolve, reject) => {
    const entry = {
      resume: () => {
        signal.removeEventListener('abort', cancel);
        resolve();
      },
    };
    function cancel() {
      const index = waiting.indexOf(entry);
      if (index !== -1) waiting.splice(index, 1);
      reject(signal.reason);
    }
    waiting.push(entry);
    signal.addEventListener('abort', cancel, { once: true });
  });
}

/** 释放下载并发槽位 */
export function releasePreviewSlot() {
  const next = waiting.shift();
  if (next) {
    next.resume();
  } else {
    running -= 1;
  }
}

/** 带超时的 AbortSignal，避免单张截图请求悬挂 */
export function withTimeout(signal: AbortSignal, timeoutMs: number) {
  const controller = new AbortController();
  const onAbort = () => controller.abort(signal.reason);
  signal.addEventListener('abort', onAbort, { once: true });
  const timer = setTimeout(() => {
    controller.abort(new Error('截图请求超时'));
  }, timeoutMs);

  return {
    dispose() {
      clearTimeout(timer);
      signal.removeEventListener('abort', onAbort);
    },
    signal: controller.signal,
  };
}

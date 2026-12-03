/**
 * 投屏截图（截图到电脑）的纯前端导出工具。
 *
 * - 单台设备：直接下载该设备的 PNG
 * - 多台设备（群控）：全部截图后打包为一个 ZIP 下载
 *
 * ZIP 使用 store（不压缩）方式实现：PNG 本身已压缩，再压收益很低，
 * 这样可以避免额外引入第三方依赖。
 */

import { $t } from '@vben/locales';

export interface ScreenshotFile {
  /** 文件名（不含扩展名亦可） */
  name: string;
  blob: Blob;
}

export interface ScreenshotTarget {
  deviceId: number | string;
  /** 展示名，用于生成文件名 */
  name?: string;
}

/** 具备截图能力的设备投屏实例（ScrcpyAll / WebAdb / Vmaos / 从控预览） */
export interface ScreenshotCapableRef {
  captureScreenshot?: () => Promise<Blob | null>;
  /** 返回该设备的截图文件名（不含扩展名），优先于调用方传入的 name */
  getScreenshotName?: () => string;
}

export interface GroupScreenshotResult {
  /** 成功截到的设备数 */
  captured: number;
  /** 截图失败或实例不存在的设备名 */
  failed: string[];
  /** 是否触发了下载（无截图时为 false） */
  downloaded: boolean;
}

const CRC32_TABLE = (() => {
  const table = new Uint32Array(256);
  for (let i = 0; i < 256; i += 1) {
    let value = i;
    for (let bit = 0; bit < 8; bit += 1) {
      // 0xEDB88320 多项式
      value = value & 1 ? 3_988_292_384 ^ (value >>> 1) : value >>> 1;
    }
    table[i] = value >>> 0;
  }
  return table;
})();

function crc32(data: Uint8Array): number {
  let crc = 4_294_967_295;
  for (const datum of data) {
    crc = ((CRC32_TABLE[(crc ^ datum) & 255] ?? 0) ^ (crc >>> 8)) >>> 0;
  }
  return (crc ^ 4_294_967_295) >>> 0;
}

function toDosDateTime(date: Date): { date: number; time: number } {
  const time =
    ((date.getHours() & 31) << 11) |
    ((date.getMinutes() & 63) << 5) |
    (Math.floor(date.getSeconds() / 2) & 31);
  const dosDate =
    (((date.getFullYear() - 1980) & 127) << 9) |
    (((date.getMonth() + 1) & 15) << 5) |
    (date.getDate() & 31);
  return { time, date: dosDate };
}

function formatStamp(date: Date): string {
  const pad = (value: number) => String(value).padStart(2, '0');
  return [
    date.getFullYear(),
    pad(date.getMonth() + 1),
    pad(date.getDate()),
    '_',
    pad(date.getHours()),
    pad(date.getMinutes()),
    pad(date.getSeconds()),
  ].join('');
}

/** 是否“截图到电脑”操作 */
export function isScreenshotToComputerOp(operation: unknown): boolean {
  const value = String(operation ?? '')
    .replaceAll(/[\s_-]/g, '')
    .toUpperCase();
  return value === 'SCREENSHOTTOCOMPUTER';
}

/** 过滤文件名中的非法字符 */
export function sanitizeFileName(name: unknown, fallback = 'device'): string {
  const cleaned = String(name ?? '')
    .replaceAll(/[\\/:*?"<>|]/g, '_')
    .replaceAll(/\p{Cc}/gu, '_')
    .trim();
  return cleaned || fallback;
}

function ensurePngName(name: string): string {
  const base = sanitizeFileName(name);
  return /\.(?:png|jpe?g|webp)$/i.test(base) ? base : `${base}.png`;
}

/** 触发浏览器下载 */
export function downloadBlob(blob: Blob, filename: string) {
  const url = URL.createObjectURL(blob);
  const anchor = document.createElement('a');
  anchor.href = url;
  anchor.download = filename;
  anchor.style.display = 'none';
  document.body.append(anchor);
  anchor.click();
  anchor.remove();
  // 立即 revoke 会让部分浏览器取消下载，延迟释放
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

/** 把多个文件打包为 ZIP（store 模式，无压缩） */
export async function createZipBlob(files: ScreenshotFile[]): Promise<Blob> {
  const encoder = new TextEncoder();
  const { time, date } = toDosDateTime(new Date());
  const localParts: Uint8Array[] = [];
  const centralParts: Uint8Array[] = [];
  const usedNames = new Set<string>();
  let offset = 0;

  for (const file of files) {
    const data = new Uint8Array(await file.blob.arrayBuffer());
    const crc = crc32(data);

    const baseName =
      ensurePngName(file.name).replace(/\.png$/i, '') || 'screenshot';
    let entryName = `${baseName}.png`;
    let index = 2;
    while (usedNames.has(entryName)) {
      entryName = `${baseName}(${index}).png`;
      index += 1;
    }
    usedNames.add(entryName);
    const nameBytes = encoder.encode(entryName);

    // 本地文件头
    const local = new Uint8Array(30 + nameBytes.length);
    const localView = new DataView(local.buffer);
    localView.setUint32(0, 67_324_752, true); // 0x04034b50 本地文件头签名
    localView.setUint16(4, 20, true);
    localView.setUint16(6, 0x08_00, true); // UTF-8 文件名
    localView.setUint16(8, 0, true); // store
    localView.setUint16(10, time, true);
    localView.setUint16(12, date, true);
    localView.setUint32(14, crc, true);
    localView.setUint32(18, data.length, true);
    localView.setUint32(22, data.length, true);
    localView.setUint16(26, nameBytes.length, true);
    localView.setUint16(28, 0, true);
    local.set(nameBytes, 30);

    localParts.push(local, data);

    // 中央目录
    const central = new Uint8Array(46 + nameBytes.length);
    const centralView = new DataView(central.buffer);
    centralView.setUint32(0, 33_639_248, true); // 0x02014b50 中央目录签名
    centralView.setUint16(4, 20, true);
    centralView.setUint16(6, 20, true);
    centralView.setUint16(8, 0x08_00, true);
    centralView.setUint16(10, 0, true);
    centralView.setUint16(12, time, true);
    centralView.setUint16(14, date, true);
    centralView.setUint32(16, crc, true);
    centralView.setUint32(20, data.length, true);
    centralView.setUint32(24, data.length, true);
    centralView.setUint16(28, nameBytes.length, true);
    centralView.setUint16(30, 0, true);
    centralView.setUint16(32, 0, true);
    centralView.setUint16(34, 0, true);
    centralView.setUint16(36, 0, true);
    centralView.setUint32(38, 0, true);
    centralView.setUint32(42, offset, true);
    central.set(nameBytes, 46);
    centralParts.push(central);

    offset += local.length + data.length;
  }

  const centralSize = centralParts.reduce(
    (total, part) => total + part.length,
    0,
  );
  const end = new Uint8Array(22);
  const endView = new DataView(end.buffer);
  endView.setUint32(0, 101_010_256, true); // 0x06054b50 中央目录结束签名
  endView.setUint16(4, 0, true);
  endView.setUint16(6, 0, true);
  endView.setUint16(8, files.length, true);
  endView.setUint16(10, files.length, true);
  endView.setUint32(12, centralSize, true);
  endView.setUint32(16, offset, true);
  endView.setUint16(20, 0, true);

  const output = new Uint8Array(offset + centralSize + end.length);
  let position = 0;
  for (const part of localParts) {
    output.set(part, position);
    position += part.length;
  }
  for (const part of centralParts) {
    output.set(part, position);
    position += part.length;
  }
  output.set(end, position);

  return new Blob([output.buffer], { type: 'application/zip' });
}

/**
 * 下载截图：单张直接下载 PNG，多张打包 ZIP。
 *
 * @returns 是否已触发下载
 */
export async function downloadScreenshotBundle(
  files: ScreenshotFile[],
  options?: { zipName?: string },
): Promise<boolean> {
  if (files.length === 0) return false;
  if (files.length === 1) {
    const file = files[0];
    if (!file) return false;
    downloadBlob(file.blob, ensurePngName(file.name));
    return true;
  }
  const zipBlob = await createZipBlob(files);
  downloadBlob(
    zipBlob,
    options?.zipName ||
      $t('scrcpy.screenshotZipName', { time: formatStamp(new Date()) }),
  );
  return true;
}

/**
 * 群控截图：并行截取所有设备画面，成功 1 张直接下载，多张打包 ZIP。
 */
export async function captureGroupScreenshots(
  targets: ScreenshotTarget[],
  getRef: (
    deviceId: number | string,
  ) => null | ScreenshotCapableRef | undefined,
  options?: { zipName?: string },
): Promise<GroupScreenshotResult> {
  if (targets.length === 0) {
    return { captured: 0, failed: [], downloaded: false };
  }

  const results = await Promise.all(
    targets.map(async (target) => {
      const ref = getRef(target.deviceId);
      // 文件名优先取设备卡片自己的命名规则（芯片名-序号-IP），
      // 列表层传入的展示名仅作为实例未挂载时的兜底。
      const label = sanitizeFileName(
        ref?.getScreenshotName?.() || target.name,
        `device-${String(target.deviceId)}`,
      );
      try {
        const blob = await ref?.captureScreenshot?.();
        return { name: label, blob: blob ?? null };
      } catch (error) {
        console.warn('[截图到电脑] 截图失败:', target.deviceId, error);
        return { name: label, blob: null };
      }
    }),
  );

  const files = results
    .filter((item) => item.blob)
    .map((item) => ({ name: item.name, blob: item.blob as Blob }));
  const failed = results.filter((item) => !item.blob).map((item) => item.name);
  const downloaded = await downloadScreenshotBundle(files, options);

  return { captured: files.length, failed, downloaded };
}

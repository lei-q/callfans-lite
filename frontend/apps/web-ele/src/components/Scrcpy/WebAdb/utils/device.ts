/**
 * Scrcpy WebAdb — 设备数据工具函数
 *
 * 职责：设备信息合并、二维码 URL 构建、应用列表格式化等纯数据转换。
 * 不依赖 Vue 响应式系统，所有状态通过参数传入。
 */

import type { AppShortcutRow, DeviceRow } from '../constants';

/**
 * 合并 scrcpy 基础信息与接口详情，构建 WebAdb 子组件所需的 device 对象。
 *
 * @param detail - 接口返回的设备详情
 * @param scrcpyInfo - 父组件传入的列表行设备数据（含 deviceIp/connIp）
 * @returns 合并后的设备信息对象，serial 优先取 deviceIp，缺省取 connIp
 */
export function mergeDeviceDetail(
  detail: DeviceRow,
  scrcpyInfo: DeviceRow,
): DeviceRow {
  return {
    ...scrcpyInfo,
    ...detail,
    deviceId: detail.deviceId || scrcpyInfo.deviceId,
    // 详情接口可能不带 deviceType / chipCode（或返回空串），不能让它覆盖列表行的云机标记，
    // 否则 Scrcpy/WebAdb 的通道判定会被打回真机。用 || 同时兜住 undefined/null/''。
    chipCode: detail.chipCode || scrcpyInfo.chipCode,
    deviceType: detail.deviceType || scrcpyInfo.deviceType,
    serial:
      detail.deviceIp ||
      scrcpyInfo.deviceIp ||
      detail.connIp ||
      scrcpyInfo.connIp,
  };
}

/**
 * 将接口详情中的字段回写到父组件传入的设备行对象上（副作用）。
 * 用于保持列表行与详情数据一致。
 *
 * @param detail - 接口返回的设备详情
 * @param target - 父组件列表行设备对象（会被原地修改）
 */
export function syncDetailToDeviceRow(
  detail: DeviceRow,
  target: DeviceRow,
): void {
  if (detail.deviceStatus !== undefined)
    target.deviceStatus = detail.deviceStatus;
  // 详情若携带权威的 chipCode / deviceType，回写到列表行，避免通道判定依据与列表数据不一致
  if (detail.chipCode) target.chipCode = detail.chipCode;
  if (detail.deviceType) target.deviceType = detail.deviceType;
  if (detail.connIp !== undefined) target.connIp = detail.connIp;
  if (detail.deviceIdx !== undefined) target.deviceIdx = detail.deviceIdx;
  if (detail.deviceAliases !== undefined)
    target.deviceAliases = detail.deviceAliases;
}
const TOKEN_PREFIX = 'callfans';

/** cameraToken 有效期：1 小时 */
export const CAMERA_TOKEN_TTL_MS = 60 * 60 * 1000;

/**
 * 生成cameraToken：前缀|过期时间戳 → base64url编码
 */
function generateCameraToken(): string {
  const expireTs = Date.now() + CAMERA_TOKEN_TTL_MS;
  const raw = `${TOKEN_PREFIX}|${expireTs}`;
  return btoa(raw)
    .replaceAll('+', '-')
    .replaceAll('/', '_')
    .replaceAll('=', '');
}

/**
 * 解析 cameraToken 中的过期时间戳。
 *
 * @param token base64url 编码的 token
 * @returns 过期时间戳（ms）；格式非法时返回 0
 */
function parseCameraToken(token: string): number {
  try {
    const base64 = token.replaceAll('-', '+').replaceAll('_', '/');
    const padded = base64.padEnd(
      base64.length + ((4 - (base64.length % 4)) % 4),
      '=',
    );
    const expireTs = Number(atob(padded).split('|')[1]);
    return Number.isFinite(expireTs) ? expireTs : 0;
  } catch {
    return 0;
  }
}

/**
 * 从相机页面完整 URL 中取出 cameraToken 的过期时间戳，用于有效期倒计时。
 *
 * @param url buildCameraQrPageUrl 生成的完整 URL
 * @returns 过期时间戳（ms）；URL 或 token 非法时返回 0
 */
export function parseCameraTokenExpireTs(url: string): number {
  if (!url) return 0;
  try {
    const token = new URL(url).searchParams.get('cameraToken');
    return token ? parseCameraToken(token) : 0;
  } catch {
    return 0;
  }
}

/**
 * 构建相机二维码页面的完整 URL。
 *
 * @param device - 合并了详情与列表数据的设备对象
 * @returns 相机二维码页面 URL；参数不完整时返回空字符串
 */
// buildCameraQrPageUrl.ts
export function buildCameraQrPageUrl(device: DeviceRow): string {
  const { deviceCode: code, connIp, wsPort } = device;
  if (!code || !connIp || wsPort == null) return '';
  const isDev = import.meta.env.DEV;

  let locationOrigin = isDev
    ? 'https://test.callfansai.cn'
    : window.location.origin;
  let locationHost = isDev ? 'test.callfansai.cn' : window.location.hostname;

  if (window.location.hostname === 'vifans.ampm.top') {
    locationOrigin = 'https://vcam.vifans.ampm.top:6001';
    locationHost = 'vcam.vifans.ampm.top';
  }

  const cameraToken = generateCameraToken();
  // value部分单独编码
  const p = encodeURIComponent(`VM${code}`);
  const h = encodeURIComponent(locationHost);
  const r = encodeURIComponent(`${connIp},${wsPort}`);
  const t = encodeURIComponent(cameraToken);
  // 使用 * 作为参数分隔符，*不会被encodeURIComponent编码
  const hashStr = `p=${p}*h=${h}*r=${r}*t=${t}`;

  const url = new URL(`${locationOrigin}/camera_web/index.html`);
  url.hash = hashStr;
  return url.toString();
}

/**
 * 格式化应用列表项：为 base64 logo 补充 data URI 前缀。
 *
 * @param el - 接口返回的原始应用项
 * @returns 格式化后的应用快捷方式行数据
 */
export function formatAppListItem(el: Record<string, any>): AppShortcutRow {
  return {
    ...(el as unknown as AppShortcutRow),
    logo:
      el.logo && !el.logo.startsWith('data:')
        ? `data:image/png;base64,${el.logo}`
        : (el.logo ?? ''),
  };
}

/**
 * 判断设备是否支持相机二维码功能（仅 AIBOX_L02 型号）。
 *
 * @param device - 设备行数据
 * @returns 是否支持
 */
export function isCameraQrDevice(device: DeviceRow): boolean {
  return device.chipCode === 'AIBOX_L02';
}

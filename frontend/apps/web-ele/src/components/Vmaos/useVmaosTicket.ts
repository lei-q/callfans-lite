/**
 * VMAOS 票据获取 — 组合式纯函数
 *
 * 职责：把「设备 ID / 手动票据」解析为 SDK 可用的 connectConfig。
 * 不初始化 SDK、不操作 DOM、不弹提示；错误一律抛出，由调用方决定如何呈现。
 *
 * 票据为一次性凭证且有效期很短，因此这里不做任何缓存，每次调用都取新票。
 */

import type { ConnectConfig, RawVmaosTicket } from '#/api/core/vmaos-ticket';

import { postDeviceCloudConnectionTicketApi } from '#/api/core/cloud';
import {
  extractTicketFromSocialResponse,
  toConnectConfig,
} from '#/api/core/vmaos-ticket';

/**
 * 把外部传入的设备 ID 规范化为 string。
 *
 * 设备 ID 是 19 位雪花 ID，超出 Number.MAX_SAFE_INTEGER；若调用方以 number 传入，
 * 精度在进入组件前就已丢失，toString() 无法恢复，因此直接报错而不是静默截断。
 *
 * @param value 外部传入的设备 ID（string 或 number）
 * @returns 去掉首尾空白后的设备 ID 字符串
 * @throws 空值、非安全整数、非法类型时抛出
 */
export function normalizeDeviceId(value: unknown): string {
  if (value === undefined || value === null) {
    throw new Error('云机设备 ID 不能为空');
  }
  if (typeof value === 'number') {
    if (!Number.isSafeInteger(value)) {
      throw new TypeError(
        '云机设备 ID 以 number 传入且超出安全整数范围，精度已丢失，请改用 string 传入',
      );
    }
    const normalized = String(value).trim();
    if (!normalized) {
      throw new Error('云机设备 ID 不能为空');
    }
    return normalized;
  }
  if (typeof value === 'string') {
    const normalized = value.trim();
    if (!normalized) {
      throw new Error('云机设备 ID 不能为空');
    }
    return normalized;
  }
  throw new Error('云机设备 ID 类型不合法，只接受 string 或 number');
}

/**
 * 解析出 SDK 需要的 connectConfig。
 *
 * 优先级：手动票据（调试用） > 后端 connection-ticket 接口。
 *
 * @param deviceId 目标云机设备 ID
 * @param manualTicket 手动票据，传入时跳过后端请求
 * @returns SDK connectConfig
 */
export async function resolveVmaosConnectConfig(
  deviceId?: number | string,
  manualTicket?: RawVmaosTicket,
): Promise<ConnectConfig> {
  if (manualTicket) {
    return toConnectConfig(manualTicket);
  }

  const normalizedId = normalizeDeviceId(deviceId);
  const response = await postDeviceCloudConnectionTicketApi([normalizedId]);
  const ticket = extractTicketFromSocialResponse(response);
  return toConnectConfig(ticket);
}

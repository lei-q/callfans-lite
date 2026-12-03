/**
 * 群控票据解析
 *
 * 支持两种来源：
 * 1. 后端 social 接口（postDeviceCloudConnectionTicketApi）：
 *    { code:200, data:{ main:{ deviceId, phoneCode, ticket }, followerGroups:[{ signalServerUrl, members }] } }
 * 2. OpenAPI 原始响应（手动粘贴调试）：
 *    { code:200000000, data:{ main:{ phoneCode, ticket }, followerGroups:[...] } }
 *
 * 主控票据复用单控的 toConnectConfig 校验；从控只需 signalServerUrl/roomId/token。
 */

import type { ConnectConfig, RawVmaosTicket } from '#/api/core/vmaos-ticket';

import { toConnectConfig } from '#/api/core/vmaos-ticket';

export interface GroupFollowerTicket {
  /** 从控设备 ID，用于申请 screenshot-token */
  deviceId?: string;
  expiresAt: string;
  phoneCode: string;
  /** 后端如返回从控截图地址则展示，否则留空 */
  previewUrl?: string;
  roomId: string;
  signalServerUrl: string;
  token: string;
}

export interface GroupBundle {
  followers: GroupFollowerTicket[];
  main: {
    deviceId?: string;
    phoneCode: string;
    ticket: RawVmaosTicket;
  };
  /** 已校验的主控 connectConfig */
  mainConnectConfig: ConnectConfig;
}

export interface NormalizeOptions {
  /** 时间基准，默认 Date.now() */
  now?: number;
  /** 仅警告过期票据而不抛错（调试用） */
  skipExpiry?: boolean;
}

function isRecord(value: unknown): value is Record<string, any> {
  return !!value && typeof value === 'object';
}

function str(value: unknown): string {
  return typeof value === 'string' ? value.trim() : '';
}

/** 兼容 { data:{...} } / { main, followerGroups } / 直接 data 层 */
function unwrapPayload(raw: unknown): Record<string, any> {
  if (!isRecord(raw)) {
    throw new Error('群控票据 JSON 必须是对象');
  }
  const data = isRecord(raw.data) ? raw.data : raw;
  if (isRecord(data.main) || Array.isArray(data.followerGroups)) {
    return data;
  }
  if (isRecord(raw.main) || Array.isArray(raw.followerGroups)) {
    return raw;
  }
  throw new Error('无法识别的群控票据结构，需包含 main 与 followerGroups');
}

function assertSignalServerUrl(value: string, label: string) {
  let signal: URL;
  try {
    signal = new URL(value);
  } catch {
    throw new Error(`${label} 的 signalServerUrl 不是有效地址`);
  }
  if (!['ws:', 'wss:'].includes(signal.protocol) || !signal.hostname) {
    throw new Error(`${label} 的 signalServerUrl 必须是 ws:// 或 wss:// 地址`);
  }
}

function normalizeMain(data: Record<string, any>): {
  main: GroupBundle['main'];
  mainConnectConfig: ConnectConfig;
} {
  const rawMain = data.main;
  if (!isRecord(rawMain)) {
    throw new Error('群控票据缺少 data.main');
  }

  // data.main 可能是 { phoneCode, ticket }，也可能直接是 ticket 本身
  const rawTicket = isRecord(rawMain.ticket) ? rawMain.ticket : rawMain;
  if (!isRecord(rawTicket)) {
    throw new Error('群控票据缺少 data.main.ticket');
  }

  const ticket = rawTicket as RawVmaosTicket;
  // 复用单控校验：字段完整性、ws/wss、TURN、过期时间
  const mainConnectConfig = toConnectConfig(ticket);

  return {
    main: {
      deviceId: str(rawMain.deviceId) || str(rawTicket.deviceId) || undefined,
      phoneCode:
        str(rawMain.phoneCode) || str(rawTicket.phoneCode) || ticket.roomId,
      ticket,
    },
    mainConnectConfig,
  };
}

function normalizeFollowers(
  data: Record<string, any>,
  options: NormalizeOptions,
): GroupFollowerTicket[] {
  const { now = Date.now(), skipExpiry = false } = options;
  const groups = Array.isArray(data.followerGroups) ? data.followerGroups : [];
  const deduped = new Map<string, GroupFollowerTicket>();

  for (const group of groups) {
    if (!isRecord(group)) continue;
    const groupSignal = str(group.signalServerUrl);
    let members: unknown[] = [];
    if (Array.isArray(group.members)) {
      members = group.members;
    } else if (Array.isArray(group.tickets)) {
      members = group.tickets;
    }

    for (const member of members) {
      if (!isRecord(member)) continue;
      const rawTicket = isRecord(member.ticket) ? member.ticket : member;
      if (!isRecord(rawTicket)) continue;

      const roomId = str(rawTicket.roomId);
      const label =
        str(member.phoneCode) ||
        str(rawTicket.phoneCode) ||
        roomId ||
        '未知从控';
      const signalServerUrl = str(rawTicket.signalServerUrl) || groupSignal;
      const token = str(rawTicket.token);
      const expiresAt = str(rawTicket.expiresAt);

      if (!signalServerUrl || !roomId || !token) {
        throw new Error(`从控 ${label} 票据缺少 signalServerUrl/roomId/token`);
      }
      assertSignalServerUrl(signalServerUrl, `从控 ${label}`);

      const expiry = Date.parse(expiresAt);
      if (!Number.isFinite(expiry)) {
        throw new TypeError(`从控 ${label} 的 expiresAt 无效`);
      }
      if (expiry <= now) {
        if (!skipExpiry) {
          throw new Error(`从控 ${label} 票据已过期，请重新获取群控票据`);
        }
        console.warn(
          `[GroupControl] 从控 ${label} 票据已过期（skipExpiry=true）`,
        );
      }

      deduped.set(roomId, {
        deviceId: str(member.deviceId) || str(rawTicket.deviceId) || undefined,
        expiresAt,
        phoneCode: label,
        previewUrl:
          str(member.previewUrl) || str(rawTicket.previewUrl) || undefined,
        roomId,
        signalServerUrl,
        token,
      });
    }
  }

  return [...deduped.values()];
}

/**
 * 把后端/手动粘贴的群控票据归一化为页面可直接使用的结构。
 * 主控票据不合法时直接抛错，从控票据不合法时同样抛错（避免静默漏控）。
 */
export function normalizeGroupBundle(
  raw: unknown,
  options: NormalizeOptions = {},
): GroupBundle {
  const data = unwrapPayload(raw);
  const { main, mainConnectConfig } = normalizeMain(data);
  const followers = normalizeFollowers(data, options);
  return { followers, main, mainConnectConfig };
}

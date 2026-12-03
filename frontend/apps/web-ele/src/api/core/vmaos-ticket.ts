/**
 * VMAOS WebRTC 票据 → SDK connectConfig 转换
 *
 * 后端 social 接口 (postDeviceCloudConnectionTicketApi) 返回：
 *   { code:200, msg, data:{ main:{ deviceId, phoneCode, ticket:{ signalServerUrl, roomId, token, turnServerUris, expiresAt } }, followerGroups[] } }
 * SDK 只需要 data.main.ticket 这层，再做字段映射：
 *   - turnServerUris → hostTurn
 *   - signAgain: false （禁用旧 token 重签）
 *   - enableLogger: false
 */

export interface RawVmaosTicket {
  signalServerUrl: string;
  roomId: string;
  token: string;
  turnServerUris: string[];
  expiresAt: string;
}

export interface ConnectConfig {
  signalServerUrl: string;
  roomId: string;
  token: string;
  hostTurn: string[];
  spareTurn: string[];
  signAgain: boolean;
  enableLogger: boolean;
}

/**
 * 从后端 social 接口响应体中提取 ticket。
 * socialClient 已拦截 code 成功码并返回 responseData 本身，即：
 *   responseData = { code:200, msg, data:{ main:{ ticket: {...} } } }
 */
export function extractTicketFromSocialResponse(
  responseData: unknown,
): RawVmaosTicket {
  if (!responseData || typeof responseData !== 'object') {
    throw new Error('connection-ticket 响应体为空');
  }
  const resp = responseData as Record<string, any>;
  if (resp.code !== 200) {
    throw new Error(`connection-ticket 业务失败 (code=${resp.code}, msg=${resp.msg ?? resp.message})`);
  }
  const ticket: RawVmaosTicket | undefined =
    resp?.data?.main?.ticket ?? resp?.data?.ticket ?? resp?.data;
  if (!ticket || typeof ticket !== 'object') {
    throw new Error('connection-ticket 响应缺少 data.main.ticket 字段');
  }
  return ticket;
}

/**
 * 校验 ticket 有效性（参考 vanilla/ticket.js），返回 SDK connectConfig。
 * @param ticket 原始票据（可以是 social 响应的 data.main.ticket，或官方 data 层）
 * @param options.now 时间基准（默认 Date.now()）；skipExpiry=true 时只警告不抛错（调试用）
 */
export function toConnectConfig(
  ticket: RawVmaosTicket,
  options: { now?: number; skipExpiry?: boolean } = {},
): ConnectConfig {
  const { now = Date.now(), skipExpiry = false } = options;

  for (const key of ['signalServerUrl', 'roomId', 'token', 'expiresAt'] as const) {
    if (typeof ticket[key] !== 'string' || !ticket[key].trim()) {
      throw new Error(`ticket 缺少或无效的字段：${key}`);
    }
  }

  let signal: URL;
  try {
    signal = new URL(ticket.signalServerUrl);
  } catch {
    throw new Error('signalServerUrl 不是有效的 ws/wss 地址');
  }
  if (!['ws:', 'wss:'].includes(signal.protocol) || !signal.hostname) {
    throw new Error('signalServerUrl 必须是有效的 ws:// 或 wss:// 地址');
  }

  if (
    !Array.isArray(ticket.turnServerUris) ||
    ticket.turnServerUris.length === 0 ||
    ticket.turnServerUris.some(
      (v) => typeof v !== 'string' || !v.trim(),
    )
  ) {
    throw new Error('turnServerUris 必须是非空字符串数组');
  }

  const expiry = Date.parse(ticket.expiresAt);
  if (!Number.isFinite(expiry)) {
    throw new Error('expiresAt 格式无效，无法解析为时间');
  }
  if (expiry <= now) {
    if (skipExpiry) {
      console.warn(
        '[toConnectConfig] 票据已过期（expiresAt=',
        ticket.expiresAt,
        '），skipExpiry=true 跳过校验',
      );
    } else {
      throw new Error('票据已过期，请重新获取 connection-ticket');
    }
  }

  return {
    signalServerUrl: ticket.signalServerUrl,
    roomId: ticket.roomId,
    token: ticket.token,
    hostTurn: [...ticket.turnServerUris],
    spareTurn: [],
    signAgain: false,
    enableLogger: false,
  };
}

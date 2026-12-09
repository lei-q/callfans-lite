/**
 * 同源 WebSocket 地址前缀。
 *
 * 线上是 https，走 wss；Lite 桌面端后端是同源明文 http，必须走 ws。
 * 协议固定写死 wss 会让 Lite 里所有 WebSocket 握手直接失败（ERR_SSL_PROTOCOL_ERROR）。
 */
export function wsOrigin(): string {
  const scheme = window.location.protocol === 'https:' ? 'wss' : 'ws';
  return `${scheme}://${window.location.host}`;
}
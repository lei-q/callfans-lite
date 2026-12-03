/**
 * 网络配置「启用代理」后给设备打标记：下次打开该设备时，设备浏览器自动访问网络检测地址。
 * 标记存 localStorage：同源多标签页共享；每个标记只生效一次。
 */
export const PENDING_AUTO_URL_STORAGE_KEY = 'dsh:pending-auto-url-ips';

/** 同一标签页内广播（同页切换应用内 tab 时，storage 事件不会触发） */
export const PENDING_AUTO_URL_EVENT = 'dsh:pending-auto-url';

function readPending(): Set<string> {
  try {
    const list = JSON.parse(
      localStorage.getItem(PENDING_AUTO_URL_STORAGE_KEY) ?? '[]',
    );
    return new Set<string>(Array.isArray(list) ? list : []);
  } catch {
    return new Set<string>();
  }
}

function writePending(pending: Set<string>) {
  try {
    localStorage.setItem(
      PENDING_AUTO_URL_STORAGE_KEY,
      JSON.stringify([...pending]),
    );
  } catch {
    /* 存储不可用时忽略 */
  }
}

/** 标记设备（按设备 IP）下次打开时自动访问地址 */
export function markDeviceAutoUrl(deviceIp?: string) {
  const ip = (deviceIp ?? '').trim();
  if (!ip) return;
  const pending = readPending();
  pending.add(ip);
  writePending(pending);
  // 同一标签页内同步通知（跨标签页靠 storage 事件）
  window.dispatchEvent(new CustomEvent(PENDING_AUTO_URL_EVENT));
}

/** 消费标记：命中返回 true 并移除（只自动打开一次） */
export function consumeDeviceAutoUrl(deviceIp?: string): boolean {
  const ip = (deviceIp ?? '').trim();
  if (!ip) return false;
  const pending = readPending();
  if (!pending.delete(ip)) return false;
  writePending(pending);
  return true;
}

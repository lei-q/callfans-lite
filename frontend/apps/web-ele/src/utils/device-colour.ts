/**
 * 设备配色：一台设备一个颜色，跨页面（日历、日程设置的账号列表）保持一致。
 * 按设备首次出现的顺序依次取色（先到先得）；前 18 台用精调好的调色板，
 * 再多就按黄金角生成（数量不设上限，色相均匀散开，相邻设备颜色差别大）。
 * 已分配的颜色在本次会话内保持不变。
 */
export const DEVICE_PALETTE = [
  '#4C7DF0',
  '#F2994A',
  '#27AE60',
  '#EB5757',
  '#9B51E0',
  '#2D9CDB',
  '#C9A227',
  '#56CCF2',
  '#BB6BD9',
  '#219653',
  '#E07A5F',
  '#6FCF97',
  '#E8567E',
  '#7B61FF',
  '#12A594',
  '#D97706',
  '#0EA5E9',
  '#DB2777',
];

const deviceColourAssignments = new Map<string, string>();

/** HSL → #RRGGBB（日历里的循环子块要按 hex 算 30% 透明，必须是 hex） */
function hslToHex(hue: number, saturation: number, lightness: number) {
  const h = ((hue % 360) + 360) % 360;
  const s = saturation / 100;
  const l = lightness / 100;
  const k = (n: number) => (n + h / 30) % 12;
  const a = s * Math.min(l, 1 - l);
  const f = (n: number) =>
    l - a * Math.max(-1, Math.min(k(n) - 3, Math.min(9 - k(n), 1)));
  const toHex = (value: number) =>
    Math.round(value * 255)
      .toString(16)
      .padStart(2, '0');
  return `#${toHex(f(0))}${toHex(f(8))}${toHex(f(4))}`.toUpperCase();
}

/** 第 n 台设备（从 0 开始）的颜色：先调色板，超出后按黄金角生成 */
export function deviceColourAt(index: number) {
  if (index < DEVICE_PALETTE.length) return DEVICE_PALETTE[index]!;
  const extra = index - DEVICE_PALETTE.length;
  const hue = (extra * 137.508) % 360;
  const saturation = extra % 2 === 0 ? 62 : 74;
  const lightness = extra % 3 === 0 ? 46 : 52;
  return hslToHex(hue, saturation, lightness);
}

/** 设备唯一键：优先 deviceIp，其次 deviceId / accountId */
export function deviceKeyOf(source: Record<string, any> | null | undefined) {
  const key = String(
    source?.deviceIp || source?.deviceId || source?.accountId || '',
  ).trim();
  return !key || key === '0' ? '' : key;
}

/** 取设备颜色；首次出现时按顺序分配并记住 */
export function deviceColourOf(source: Record<string, any> | null | undefined) {
  const key = deviceKeyOf(source);
  if (!key) return '';
  const assigned = deviceColourAssignments.get(key);
  if (assigned) return assigned;
  const colour = deviceColourAt(deviceColourAssignments.size);
  deviceColourAssignments.set(key, colour);
  return colour;
}

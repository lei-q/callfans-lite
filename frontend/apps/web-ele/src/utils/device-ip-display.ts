/** 只格式化 AIBOX 地址。真机的 deviceIp 可能是设备序列号。 */
export function deviceIpDisplay(value?: null | string, chip?: string) {
  const ip = String(value ?? '').trim();
  if (chip !== 'AIBOX_L02') return ip || '-';
  if (ip.includes(':')) {
    try {
      return new URL(`http://[${ip}]/`).hostname ? ip : '-';
    } catch {
      return '-';
    }
  }
  const parts = ip.split('.');
  return parts.length === 4 &&
    parts.every(
      (part) => /^(?:0|[1-9]\d{0,2})$/.test(part) && Number(part) <= 255,
    )
    ? ip
    : '-';
}

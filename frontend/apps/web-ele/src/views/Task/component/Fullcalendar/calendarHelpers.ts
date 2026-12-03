export function formatTimeDivision(durationMinutes: number, unit: 's' | 'm' = 'm') {
  const hours = Math.floor(durationMinutes / 60);
  let minutes = Math.round(durationMinutes % 60);
  let hh = hours;
  if (minutes === 60) {
    hh += 1;
    minutes = 0;
  }
  const pad = (n: number) => `${n >= 10 ? '' : '0'}${n}`;
  return `${pad(hh)}:${pad(minutes).padStart(2, '0')}${unit === 's' ? ':00' : ''}`;
}

export function adjustToNearestMinutesDate(date: Date, interval = 5): Date {
  const ms = date.getTime();
  const bucket = interval * 60 * 1000;
  const rounded = Math.round(ms / bucket) * bucket;
  return new Date(rounded);
}

export function createRandomScheduleId() {
  return `${Date.now()}-${Math.floor(Math.random() * 1_000_000)}`;
}

export function randomTaskColour() {
  const hex = Math.floor(Math.random() * 0xffffff).toString(16).padStart(6, '0');
  return `#${hex}`;
}

/** 与旧项目 dateUtils.generateRecurringEvents 一致：循环子日程用主色 30% 透明 */
export function toRepeatEventRgbaColor(hexColor?: string, alpha = 0.3) {
  const raw = String(hexColor || '#409eff').trim();
  if (raw.startsWith('rgba')) return raw;
  const hex = raw.replace('#', '');
  if (!/^[\dA-F]{6}$/i.test(hex)) return `rgba(64, 158, 255, ${alpha})`;
  const r = Number.parseInt(hex.slice(0, 2), 16);
  const g = Number.parseInt(hex.slice(2, 4), 16);
  const b = Number.parseInt(hex.slice(4, 6), 16);
  return `rgba(${r}, ${g}, ${b}, ${alpha})`;
}

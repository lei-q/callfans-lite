/** 与旧社媒 `utils/index.js` 的 formatNumber 保持一致 */
export function formatNumber(input: unknown, unit = false) {
  const num = Number(input);
  if (Number.isNaN(num)) {
    return input;
  }

  const formatWithCommas = (value: number) => value.toLocaleString('en-US');

  if (unit) {
    if (num >= 10000) {
      const wValue = Math.floor(num / 10000);
      return `${formatWithCommas(wValue)}${unit ? 'W' : ''}`;
    }
    if (num >= 1000) {
      const kValue = Math.floor(num / 1000);
      return `${formatWithCommas(kValue)}${unit ? 'K' : ''}`;
    }
  }

  return formatWithCommas(num);
}

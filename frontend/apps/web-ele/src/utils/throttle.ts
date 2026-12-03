/** Trailing throttle：在无输入后再过 `limit` ms 执行一次 */
export function trailingThrottle<T extends (...args: any[]) => any>(
  func: T,
  limit: number,
): (...args: Parameters<T>) => void {
  let lastTimer: ReturnType<typeof setTimeout> | undefined;
  return function (this: unknown, ...args: Parameters<T>) {
    const ctx = this;
    if (lastTimer) clearTimeout(lastTimer);
    lastTimer = setTimeout(() => {
      func.apply(ctx, args as Parameters<T>);
    }, limit);
  };
}

type VxeLocale = {
  vxe: Record<string, any>;
};

export function mergeVxeLocale(
  base: VxeLocale,
  overrides: Record<string, any>,
): VxeLocale {
  const merged: Record<string, any> = { ...base.vxe };

  for (const [key, value] of Object.entries(overrides)) {
    merged[key] =
      value && typeof value === 'object' && !Array.isArray(value)
        ? { ...(merged[key] || {}), ...value }
        : value;
  }

  return { vxe: merged };
}

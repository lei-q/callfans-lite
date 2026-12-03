/** 浏览器本地时区（IANA 标识，如 "Asia/Shanghai"、"America/New_York" 等） */
export const LOCAL_TIMEZONE: string = (() => {
  try {
    const tz = Intl.DateTimeFormat().resolvedOptions().timeZone;
    return tz || 'UTC';
  } catch {
    return 'UTC';
  }
})();
